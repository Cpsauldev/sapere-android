package com.cpsauldev.sapere.books

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.tukaani.xz.XZInputStream

private const val EXTENSION = "sapdict"

/** Every dictionary of the FreeDict project, with where to download it. */
private const val FREEDICT_LIST = "https://freedict.org/freedict-database.json"

/** The definitions in Spanish of Wiktionary, in the version that the app was tried with. */
private const val SPANISH_DEFINITIONS =
    "https://huggingface.co/datasets/carloscapote/es.wiktionary.org/resolve/492b908dcc7ea201b64cb24b2d839db08385fa1c/train.jsonl"
private const val SPANISH_ENGLISH =
    "https://raw.githubusercontent.com/Vuizur/Wiktionary-Dictionaries/master/Spanish-English%20Wiktionary%20dictionary%20stardict.tar.gz"

private const val WIKTIONARY = "Wiktionary · CC BY-SA"
private const val FREEDICT = "FreeDict"

/** The memory that opening an .xz file can take, in KiB. */
private const val XZ_MEMORY = 128 * 1024

/** A dictionary on this device. The languages are codes such as `es`, or empty if they aren't known. */
data class Dictionary(
    val id: String, val name: String, val from: String, val to: String, val source: String, val wordCount: Int, val size: Long,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("from", from).put("to", to).put("source", source).put("words", wordCount)
}

/** One that can be downloaded. The [checksum] is a SHA-512, or empty if it isn't known. */
data class DictionaryOffer(
    val url: String, val from: String, val to: String, val source: String, val size: Long, val checksum: String = "",
) {
    val isList get() = url.endsWith(".jsonl")
}

/** [kind] is `plain`, `html`, or `form`, if it only tells which form of another word it is. */
data class Meaning(val word: String, val kind: String, val text: String)

/** What a dictionary says about a word. */
class Definition(val dictionary: Dictionary, val meanings: List<Meaning>)

/** The dictionaries on this device, which work without a connection. */
class Dictionaries(private val context: Context, val root: File, private val http: OkHttpClient = OkHttpClient()) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val order = Mutex()

    /** Null until they've been read. */
    var installed by mutableStateOf<List<Dictionary>?>(null)
        private set

    /** Null until they've been downloaded. */
    var offers by mutableStateOf<List<DictionaryOffer>?>(null)
        private set

    /** The ones that are being added, by their address, and how much of each one there is, from 0 to 1. */
    val progress = mutableStateMapOf<String, Float>()

    /** Something couldn't be added or downloaded. */
    var hasFailed by mutableStateOf(false)

    private fun file(id: String) = File(root, "$id.$EXTENSION")
    private fun details(id: String) = File(root, "$id.json")

    suspend fun load() {
        if (installed != null) return
        val found = withContext(Dispatchers.IO) {
            root.listFiles { file -> file.extension == "json" }.orEmpty().mapNotNull { details ->
                val id = details.nameWithoutExtension
                try {
                    val json = JSONObject(details.readText())
                    Dictionary(
                        id, json.getString("name"), json.optString("from"), json.optString("to"),
                        json.optString("source"), json.optInt("words"), file(id).length(),
                    ).takeIf { it.size > 0 }
                } catch (error: JSONException) {
                    Log.w("Dictionaries", "Couldn't read $id", error)
                    null
                }
            }
        }
        if (installed == null) installed = found.sortedBy { it.name }
    }

    /** What every dictionary says about a word. The ones for [language] go first. */
    suspend fun lookUp(word: String, language: String?): List<Definition> {
        load()
        val sorted = installed.orEmpty().sortedBy { if (it.from == language) 0 else 1 }
        val found = withContext(Dispatchers.IO) {
            sorted.mapNotNull { dictionary ->
                try {
                    val texts = NativeDictionary.lookUp(file(dictionary.id).path, word)
                    Definition(dictionary, texts.toList().chunked(3) { (word, kind, text) -> Meaning(word, kind, text) })
                        .takeIf { it.meanings.isNotEmpty() }
                } catch (error: IOException) {
                    Log.w("Dictionaries", "Couldn't look up in ${dictionary.name}", error)
                    null
                }
            }
        }
        // The word can exist in other languages with another meaning
        val inLanguage = found.filter { it.dictionary.from == language || it.dictionary.from.isEmpty() }
        return inLanguage.ifEmpty { found }
    }

    suspend fun loadOffers() {
        if (offers != null) return
        val known = listOf(
            DictionaryOffer(SPANISH_DEFINITIONS, "es", "es", WIKTIONARY, 139_969_429),
            DictionaryOffer(SPANISH_ENGLISH, "es", "en", WIKTIONARY, 4_860_349),
        )
        try {
            val list = withContext(Dispatchers.IO) { readFreeDict(download(FREEDICT_LIST) { it.readBytes().decodeToString() }) }
            // The one of Wiktionary has many more words
            offers = known + list.filter { offer -> known.none { it.from == offer.from && it.to == offer.to } }
        } catch (_: IOException) {
            hasFailed = true
            offers = known
        } catch (error: JSONException) {
            Log.w("Dictionaries", "The list has changed", error)
            hasFailed = true
            offers = known
        }
    }

    private fun <T> download(url: String, read: (InputStream) -> T): T =
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The server answered ${response.code}")
            response.body.byteStream().use(read)
        }

    fun isInstalled(offer: DictionaryOffer) =
        installed.orEmpty().any { it.from == offer.from && it.to == offer.to && it.source == offer.source }

    /** Goes on after leaving the screen. */
    fun install(offer: DictionaryOffer) = add(offer.url) { folder, onProgress ->
        val copy = File(folder, "download")
        val digest = MessageDigest.getInstance("SHA-512")
        download(offer.url) { input ->
            DigestInputStream(CountedInput(input) { onProgress(it.toFloat() / offer.size) }, digest).use { stream ->
                copy.outputStream().use(stream::copyTo)
            }
        }
        if (offer.checksum.isNotEmpty() && digest.digest().toHex() != offer.checksum.lowercase()) {
            throw IOException("The download is damaged")
        }
        convert(copy, folder, offer.isList).copy(from = offer.from, to = offer.to, source = offer.source, name = "")
    }

    /** Adds a dictionary in the format of StarDict, inside of a .zip, .tar.gz, or .tar.xz file. */
    fun import(uri: Uri) = add(uri.toString()) { folder, _ ->
        val copy = File(folder, "download")
        (context.contentResolver.openInputStream(uri) ?: throw IOException("Couldn't open it")).use { input ->
            copy.outputStream().use(input::copyTo)
        }
        convert(copy, folder, isList = false)
    }

    /** [create] leaves the dictionary in the file `result` of the folder. */
    private fun add(key: String, create: (folder: File, onProgress: (Float) -> Unit) -> Dictionary) {
        if (key in progress) return
        progress[key] = 0f
        scope.launch {
            load()
            // One at a time, because converting them takes memory
            order.withLock {
                val id = UUID.randomUUID().toString()
                val folder = File(context.cacheDir, "dictionary-$id")
                try {
                    var shown = 0f
                    val added = withContext(Dispatchers.IO) {
                        if (!folder.mkdirs()) throw IOException("Couldn't create $folder")
                        val job = coroutineContext.job
                        val created = create(folder) { part ->
                            job.ensureActive()
                            // Each change is drawn
                            if (part - shown >= 0.02f) {
                                shown = part
                                scope.launch { if (key in progress) progress[key] = part.coerceAtMost(1f) }
                            }
                        }
                        root.mkdirs()
                        val dictionary = created.copy(id = id, size = File(folder, "result").length())
                        if (!File(folder, "result").renameTo(file(id))) throw IOException("Couldn't move it")
                        details(id).writeText(dictionary.toJson().toString())
                        dictionary
                    }
                    installed = (installed.orEmpty() + added).sortedBy { it.name }
                } catch (error: IOException) {
                    Log.w("Dictionaries", "Couldn't add $key", error)
                    hasFailed = true
                } catch (error: SecurityException) {
                    Log.w("Dictionaries", "Couldn't add $key", error)
                    hasFailed = true
                } finally {
                    progress -= key
                    withContext(Dispatchers.IO) { folder.deleteRecursively() }
                }
            }
        }
    }

    fun delete(dictionary: Dictionary) {
        installed = installed.orEmpty() - dictionary
        scope.launch(Dispatchers.IO) {
            details(dictionary.id).delete()
            file(dictionary.id).delete()
        }
    }

    fun close() = scope.cancel()

    companion object {
        private var instance: Dictionaries? = null

        fun of(context: Context): Dictionaries {
            val root = File(context.applicationContext.noBackupFilesDir, "dictionaries")
            return instance?.takeIf { it.root == root }
                ?: Dictionaries(context.applicationContext, root).also { instance = it }
        }
    }
}

/** Calls [onRead] with how many bytes there have been. */
private class CountedInput(input: InputStream, private val onRead: (Long) -> Unit) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int = super.read().also { if (it >= 0) onRead(++count) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = super.read(buffer, offset, length).also {
        if (it > 0) {
            count += it
            onRead(count)
        }
    }
}

private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

/** The two-letter code of a language, from the three-letter one of FreeDict. */
private val SHORT_CODES by lazy {
    Locale.getISOLanguages().associateBy { Locale.forLanguageTag(it).isO3Language } +
        // The codes for books are others
        mapOf("fre" to "fr", "ger" to "de", "dut" to "nl", "gre" to "el", "cze" to "cs", "baq" to "eu", "wel" to "cy", "rum" to "ro")
}

/** The dictionaries of the list of FreeDict that can be opened. */
internal fun readFreeDict(text: String): List<DictionaryOffer> {
    val list = JSONArray(text)
    return List(list.length()) { list.getJSONObject(it) }.mapNotNull { item ->
        // The last one is about the programs
        val (from, to) = item.optString("name").split('-').takeIf { it.size == 2 } ?: return@mapNotNull null
        val releases = item.optJSONArray("releases") ?: return@mapNotNull null
        val release = List(releases.length()) { releases.getJSONObject(it) }.find {
            it.optString("platform") == "stardict" && it.optString("URL").startsWith("https://")
        } ?: return@mapNotNull null
        DictionaryOffer(
            release.getString("URL"), SHORT_CODES[from] ?: from, SHORT_CODES[to] ?: to, FREEDICT,
            release.optString("size").toLongOrNull() ?: 0, release.optString("checksum"),
        )
    }
}

/** Leaves the dictionary of a downloaded file in the file `result` of the [folder]. */
internal fun convert(download: File, folder: File, isList: Boolean): Dictionary {
    val result = File(folder, "result")
    if (isList) {
        val count = NativeDictionary.convertList(download.path, result.path)
        return Dictionary("", "", "", "", "", count, 0)
    }
    val parts = HashMap<String, File>()
    BufferedInputStream(download.inputStream()).use { input ->
        forEachFile(input) { name, contents ->
            val isCompressed = name.endsWith(".dz") || name.endsWith(".gz")
            val extension = name.removeSuffix(".dz").removeSuffix(".gz").substringAfterLast('.')
            if (extension in setOf("ifo", "idx", "syn", "dict") && extension !in parts) {
                val file = File(folder, "part.$extension")
                file.outputStream().use { (if (isCompressed) GZIPInputStream(contents) else contents).copyTo(it) }
                parts[extension] = file
            }
        }
    }
    fun part(extension: String) = parts[extension]?.path ?: throw IOException("There isn't a .$extension file")
    val info = File(part("ifo")).readText()
    val name = info.lineSequence().firstOrNull { it.startsWith("bookname=") }?.substringAfter('=')?.trim()
    val count = NativeDictionary.convertStarDict(info, part("idx"), parts["syn"]?.path, part("dict"), result.path)
    return Dictionary("", name.orEmpty().ifEmpty { "StarDict" }, "", "", "StarDict", count, 0)
}

/** The files inside of a .zip, .tar, .tar.gz, or .tar.xz file. */
private fun forEachFile(input: BufferedInputStream, action: (name: String, contents: InputStream) -> Unit) {
    input.mark(8)
    val start = ByteArray(6).also { input.read(it) }.map { it.toInt() and 0xff }
    input.reset()
    when {
        start[0] == 'P'.code && start[1] == 'K'.code -> ZipInputStream(input).let { zip ->
            generateSequence { zip.nextEntry }.forEach { if (!it.isDirectory) action(it.name, zip) }
        }
        start[0] == 0x1f && start[1] == 0x8b -> forEachInTar(GZIPInputStream(input).buffered(), action)
        start[0] == 0xfd && start[1] == '7'.code -> forEachInTar(XZInputStream(input, XZ_MEMORY).buffered(), action)
        else -> forEachInTar(input, action)
    }
}

private fun forEachInTar(input: InputStream, action: (name: String, contents: InputStream) -> Unit) {
    val header = ByteArray(512)
    /** One that doesn't fit in the header comes before its file. */
    var longName: String? = null
    while (input.readFully(header) == header.size && header[0] != 0.toByte()) {
        fun text(start: Int, length: Int) = header.decodeToString(start, start + length).substringBefore('\u0000')
        val size = text(124, 12).trim().toLongOrNull(8) ?: throw IOException("It isn't a dictionary")
        val contents = PartInput(input, size)
        when (header[156].toInt().toChar()) {
            '0', '\u0000' -> {
                action(longName ?: text(0, 100), contents)
                longName = null
            }
            'L' -> longName = contents.readBytes().decodeToString().trimEnd('\u0000')
            'x' -> longName = contents.readBytes().decodeToString().lineSequence()
                .firstOrNull { " path=" in it }?.substringAfter(" path=")
        }
        contents.finish((512 - size % 512) % 512)
    }
}

private fun InputStream.readFully(buffer: ByteArray): Int {
    var count = 0
    while (count < buffer.size) {
        val read = read(buffer, count, buffer.size - count)
        if (read < 0) break
        count += read
    }
    return count
}

/** Only the next [left] bytes. */
private class PartInput(private val input: InputStream, private var left: Long) : InputStream() {
    override fun read(): Int = if (left <= 0) -1 else input.read().also { left-- }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (left <= 0) return -1
        val read = input.read(buffer, offset, minOf(length.toLong(), left).toInt())
        if (read < 0) throw IOException("The file isn't complete")
        left -= read
        return read
    }

    /** GZIPInputStream needs it to know whether there is more. */
    override fun available() = minOf(left, input.available().toLong()).toInt()

    fun finish(padding: Long) {
        left += padding
        val buffer = ByteArray(8192)
        while (left > 0) read(buffer)
    }
}
