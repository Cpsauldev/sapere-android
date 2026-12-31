package com.cpsauldev.sapere.books

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cpsauldev.sapere.Settings
import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Turns text into sound with one model. */
interface Synthesizer : Closeable {
    /** Samples in a second. */
    val sampleRate: Int

    /** Gives the sound in parts, as soon as they're ready and not on the main thread. */
    suspend fun speak(text: String, language: String, voice: Voice, onSound: (ShortArray) -> Unit)
}

/** Where [BookSpeaker] gets its voices from. */
interface VoiceSource {
    /** The ones that can be read aloud now. */
    val languages: Set<String>

    /** The one to read a language with, or null if there isn't any yet. */
    fun voiceOf(language: String): Pair<VoiceModel, Voice>?

    /** Throws an IOException if the model can't be used. */
    suspend fun open(model: VoiceModel): Synthesizer
}

/** The files of a model on the device, which its voices share. */
internal class ModelFolder(val model: VoiceModel, val folder: File, val http: OkHttpClient, val openIncluded: (String) -> InputStream) {
    /** One change at a time, because the voices may need the same files. */
    val order = Mutex()
    var voices = emptyList<VoiceDownload>()

    fun has(file: VoiceFile) = File(folder, file.name).length() == file.size

    /** A voice without a file of its own can have been left out. */
    fun leftOut(voice: Voice) = File(folder, "${voice.key}.out")
}

/** A voice that may be on the device, with what it needs. Everything is on the main thread. */
class VoiceDownload internal constructor(
    private val shared: ModelFolder,
    val voice: Voice,
    private val onInstalled: (VoiceDownload) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var download: Job? = null
    val model get() = shared.model

    var isInstalled by mutableStateOf(
        model.files.all(shared::has) && (voice.file?.let(shared::has) ?: !shared.leftOut(voice).exists()),
    )
        private set

    /** From 0 to 1, or null if it isn't downloading. */
    var progress by mutableStateOf<Float?>(null)
        private set
    var hasFailed by mutableStateOf(false)
        private set

    /** What is needed to have it, without what other voices have already brought. */
    val missingSize: Long
        get() {
            val isShared = shared.voices.any { it.isInstalled }
            val own = voice.file?.takeIf { !it.isIncluded }?.size ?: 0
            return own + if (isShared) 0 else model.files.sumOf { it.size }
        }

    /** Goes on after leaving the screen. What was downloaded before isn't downloaded again. */
    fun install() {
        if (progress != null || isInstalled) return
        hasFailed = false
        progress = 0f
        val previous = download
        download = scope.launch {
            try {
                previous?.join()
                shared.order.withLock {
                    // They would seem to be installed with the same files
                    val others = shared.voices.filter { it != this@VoiceDownload && !it.isInstalled && it.voice.file == null }
                    withContext(Dispatchers.IO) {
                        val folder = shared.folder
                        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Couldn't create $folder")
                        for (other in others) shared.leftOut(other.voice).createNewFile()
                        val missing = (model.files + listOfNotNull(voice.file)).filterNot(shared::has)
                        val total = missing.sumOf { it.size }
                        var before = 0L
                        for (file in missing) {
                            if (file.isIncluded) copy(file) else download(file, before, total)
                            before += file.size
                        }
                        shared.leftOut(voice).delete()
                    }
                    isInstalled = true
                }
                onInstalled(this@VoiceDownload)
            } catch (error: IOException) {
                Log.w("Voices", "Couldn't download ${voice.id}", error)
                hasFailed = true
            } finally {
                progress = null
            }
        }
    }

    private fun copy(file: VoiceFile) {
        val part = File(shared.folder, "${file.name}.part")
        shared.openIncluded(file.path).use { input -> part.outputStream().use(input::copyTo) }
        if (!part.renameTo(File(shared.folder, file.name))) throw IOException("Couldn't move ${file.name}")
    }

    private suspend fun download(file: VoiceFile, before: Long, total: Long) = withContext(Dispatchers.IO) {
        val part = File(shared.folder, "${file.name}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        // They're long, so a connection that is lost doesn't start again from the beginning
        val start = part.length().takeIf { it < file.size } ?: 0L
        val request = Request.Builder().url(model.address + file.path)
        if (start > 0) request.header("Range", "bytes=$start-")
        shared.http.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The server answered ${response.code}")
            var count = if (response.code == 206) start else 0L
            if (count > 0) {
                part.inputStream().use { input ->
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        digest.update(buffer, 0, read)
                    }
                }
            }
            FileOutputStream(part, count > 0).use { output ->
                val input = response.body.byteStream()
                var shown = 0f
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                    count += read
                    // Each change is drawn
                    val now = (before + count).toFloat() / total
                    if (now - shown >= 0.01f) {
                        shown = now
                        scope.launch { if (progress != null) progress = now.coerceAtMost(1f) }
                    }
                }
            }
        }
        val checksum = digest.digest().joinToString("") { "%02x".format(it) }
        if (checksum != file.checksum) {
            part.delete()
            throw IOException("The download of ${file.name} is damaged")
        }
        if (!part.renameTo(File(shared.folder, file.name))) throw IOException("Couldn't move ${file.name}")
    }

    fun cancel() {
        val running = download ?: return
        running.cancel()
        remove(running)
    }

    /** The voice can't be in use. */
    fun delete() {
        isInstalled = false
        remove(null)
    }

    /** The files that other voices need stay. */
    private fun remove(running: Job?) {
        download = scope.launch {
            running?.join()
            shared.order.withLock {
                val isShared = shared.voices.any { it != this@VoiceDownload && (it.isInstalled || it.progress != null) }
                withContext(Dispatchers.IO) {
                    val file = voice.file
                    if (!isShared) {
                        shared.folder.deleteRecursively()
                    } else if (file == null) {
                        shared.leftOut(voice).createNewFile()
                    } else {
                        for (name in listOf(file.name, "${file.name}.part")) File(shared.folder, name).delete()
                    }
                }
            }
        }
    }
}

/** The voices to read books, which aren't in the app. */
class Voices(
    private val folder: File,
    private val settings: Settings,
    models: List<VoiceModel> = VOICE_MODELS,
    http: OkHttpClient = OkHttpClient(),
    openIncluded: (String) -> InputStream = { throw FileNotFoundException(it) },
) : VoiceSource {
    /** One that is downloaded is also chosen, because it's what the person wanted it for. */
    val downloads = models.flatMap { model ->
        val shared = ModelFolder(model, File(folder, model.id), http, openIncluded)
        shared.voices = model.voices.map { VoiceDownload(shared, it, ::choose) }
        shared.also(::deleteEarlier).voices
    }

    init {
        // Earlier versions had other voices
        val known = models.map { it.id }
        CoroutineScope(Dispatchers.IO).launch { folder.listFiles()?.filter { it.name !in known }?.forEach(File::deleteRecursively) }
    }

    /** The voices that aren't in the app any more, and what only they needed. */
    private fun deleteEarlier(shared: ModelFolder) {
        val known = (shared.model.files + shared.voices.mapNotNull { it.voice.file }).map { it.name }
        CoroutineScope(Dispatchers.Main.immediate).launch {
            shared.order.withLock {
                val isDeleted = withContext(Dispatchers.IO) {
                    val earlier = shared.folder.listFiles()?.filter { it.extension == "safetensors" && it.name !in known }.orEmpty()
                    earlier.forEach(File::delete)
                    earlier.isNotEmpty()
                }
                if (isDeleted && shared.voices.none { it.isInstalled || it.progress != null }) {
                    withContext(Dispatchers.IO) { shared.folder.deleteRecursively() }
                }
            }
        }
    }

    override val languages get() = downloads.filter { it.isInstalled }.map { it.model.language }.toSet()

    override fun voiceOf(language: String): Pair<VoiceModel, Voice>? {
        val installed = downloads.filter { it.isInstalled && it.model.language == language }
        val chosen = settings.bookVoices.split(',')
        return (installed.find { it.voice.id in chosen } ?: installed.firstOrNull())?.let { it.model to it.voice }
    }

    fun choose(download: VoiceDownload) {
        val others = downloads.filter { it.model.language == download.model.language }.map { it.voice.id }
        val kept = settings.bookVoices.split(',').filter { it.isNotEmpty() && it !in others }
        settings.bookVoices = (kept + download.voice.id).joinToString(",")
        BookSpeaker.current?.voiceChanged()
    }

    override suspend fun open(model: VoiceModel): Synthesizer = withContext(Dispatchers.Default) {
        val folder = File(folder, model.id)
        NativeSynthesizer(NativeSpeech.open(File(folder, model.files.first().name).path), folder)
    }

    companion object {
        private var instance: Voices? = null

        fun of(context: Context): Voices {
            val folder = File(context.applicationContext.noBackupFilesDir, "voice")
            return instance?.takeIf { it.folder == folder } ?: Voices(folder, Settings.of(context), openIncluded = context.applicationContext.assets::open).also { instance = it }
        }
    }
}

private class NativeSynthesizer(private val handle: Long, private val folder: File) : Synthesizer {
    private val order = Mutex()
    private var isClosed = false
    override val sampleRate = NativeSpeech.sampleRate(handle)

    override suspend fun speak(text: String, language: String, voice: Voice, onSound: (ShortArray) -> Unit) =
        withContext(Dispatchers.Default) {
            order.withLock {
                if (isClosed) throw IOException("It's closed")
                val key = if (voice.key.toIntOrNull() == null) File(folder, voice.key).path else voice.key
                NativeSpeech.speak(handle, text, language, key, voice.volume) { sound ->
                    onSound(sound)
                    isActive
                }
            }
        }

    override fun close() {
        CoroutineScope(Dispatchers.Default + NonCancellable).launch {
            // It may be in the middle of a sentence
            order.withLock {
                if (!isClosed) NativeSpeech.close(handle)
                isClosed = true
            }
        }
    }
}
