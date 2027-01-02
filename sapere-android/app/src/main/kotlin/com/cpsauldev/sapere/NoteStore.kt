package com.cpsauldev.sapere

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.cpsauldev.sapere.core.DOT_JOURNAL
import com.cpsauldev.sapere.core.Background
import com.cpsauldev.sapere.core.Clipping
import com.cpsauldev.sapere.core.Cover
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.NoteAssets
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.PreparedPage
import com.cpsauldev.sapere.core.addClipping
import com.cpsauldev.sapere.core.measureAudio
import com.cpsauldev.sapere.core.measurePdf
import com.cpsauldev.sapere.vault.Envelope
import com.cpsauldev.sapere.vault.LockedException
import com.cpsauldev.sapere.vault.Vault
import com.cpsauldev.sapere.vault.VaultKey
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

const val NOTE_EXTENSION = "sbn2"

/** The first format of the notes. */
const val OLD_NOTE_EXTENSION = "sbn"

/** Where people draw without making a note. It isn't in the lists. */
private const val WHITEBOARD = "_whiteboard"

/** How long deleted notes can be restored. */
const val TRASH_DAYS = 30L

private val ASSET_SUFFIX = Regex("""\.(\d+|p)""")

private val PART = Regex(""".*\.$NOTE_EXTENSION(\.\d+)?""")

enum class NoteOrder { NameUp, NameDown, Newest, Oldest }

/** What a folder has inside. */
class FolderContents(val folders: List<File>, val notes: List<File>) {
    val isEmpty get() = folders.isEmpty() && notes.isEmpty()
}

/** How long the editor can take to add something to the note that it has open. */
private const val EDITOR_TIME = 10_000L

/** Something for the editor that has this note open. [page] is where it ends up, or null if it can't be added. */
class SentClipping(
    val file: File,
    val clipping: Clipping,
    val fonts: NoteFonts,
    val page: CompletableDeferred<Int?> = CompletableDeferred(),
)

/** A deleted note. [file] is where it's now, and [path] where it was in the notes. */
class Trashed(val file: File, val path: String, val deletedAt: Long)

/**
 * The notes on this device, in the folder and format of the Flutter app.
 *
 * `Name.sbn2` is a note. `Name.sbn2.0`, `Name.sbn2.1`... are its images, PDFs, and recordings.
 */
class NoteStore(val root: File, private val trash: File, val vault: Vault) {
    private val order = Mutex()
    private val collator = Collator.getInstance()
    private val openNotes = ConcurrentHashMap.newKeySet<File>()

    /** Called when a note is saved, moved, or deleted. */
    var onChange: () -> Unit = {}

    /**
     * Changes files in the background, one change after the other, in the order
     * in which they're asked for.
     */
    suspend fun <T> change(action: NoteStore.() -> T): T = order.withLock { withContext(Dispatchers.IO) { action() } }

    /** While a note is open, only the editor can change it. */
    fun setOpen(file: File, isOpen: Boolean) {
        if (isOpen) openNotes.add(file) else openNotes.remove(file)
    }

    fun isOpen(file: File) = file in openNotes

    /** Every note. The most recent first. */
    fun list(): List<File> = root.walkTopDown().filter(::isNote).sortedByDescending { it.lastModified() }.toList()

    private fun isNote(file: File) =
        file.isFile && file.extension == NOTE_EXTENSION && !file.name.startsWith(WHITEBOARD)

    fun contents(folder: File, order: NoteOrder): FolderContents {
        val files = folder.listFiles().orEmpty()
        val byName = compareBy(collator, File::getName)
        val notes = files.filter(::isNote)
        return FolderContents(
            files.filter { it.isDirectory }.sortedWith(if (order == NoteOrder.NameDown) byName.reversed() else byName),
            when (order) {
                NoteOrder.NameUp -> notes.sortedWith(byName)
                NoteOrder.NameDown -> notes.sortedWith(byName.reversed())
                NoteOrder.Newest -> notes.sortedByDescending { it.lastModified() }
                NoteOrder.Oldest -> notes.sortedBy { it.lastModified() }
            },
        )
    }

    /** Every folder, each one before what it has inside. */
    fun folders(folder: File = root): List<File> =
        listOf(folder) + contents(folder, NoteOrder.NameUp).folders.flatMap(::folders)

    /** The folder of [path] in the notes, such as `School/Maths`. Empty for the first one. */
    fun pathOf(file: File): String = file.toRelativeString(root)

    /** Throws a [LockedException] if the note is protected and locked. */
    fun open(file: File): Note = Note.read(read(file))

    /** The contents of a note or an image, also if it's protected. */
    fun read(file: File): ByteArray = vault.decrypt(file.readBytes())

    /** The first pages are the [prepared] ones. */
    fun create(
        name: String,
        paper: Background? = null,
        folder: File = root,
        cover: Cover? = null,
        prepared: List<PreparedPage> = emptyList(),
    ): File = unusedFile(name, folder).also { create(it, paper, cover, prepared) }

    private fun create(
        file: File,
        paper: Background?,
        cover: Cover? = null,
        prepared: List<PreparedPage> = emptyList(),
    ) = Note.create().use {
        // Outside of its prepared pages, a dot journal is made of dots
        if (paper != null) it.background = if (paper.pattern == DOT_JOURNAL) paper.copy(pattern = "dots") else paper
        it.cover = cover
        // There is always an empty page after the last one
        prepared.forEachIndexed { index, page -> page.writeOn(it, index) }
        saveNote(file, it.write(0))
    }

    fun whiteboard(paper: Background): File = whiteboard.also { if (!it.exists()) create(it, paper) }

    fun clearWhiteboard() = delete(whiteboard)

    fun isWhiteboard(file: File) = file == whiteboard

    /** It may not exist yet. */
    val whiteboard get() = File(root, "$WHITEBOARD.$NOTE_EXTENSION")

    /** Throws an IOException if there's something with that name already. */
    fun createFolder(name: String, parent: File): File = File(parent, cleanName(name)).also {
        if (it.exists() || !it.mkdirs()) throw IOException("Couldn't create $it")
    }

    /** Renames a note or a folder, and returns its new place. */
    fun rename(file: File, name: String): File {
        val title = cleanName(name)
        if (title == file.nameWithoutExtension && !file.isDirectory || title == file.name) return file
        val target = if (file.isDirectory) File(file.parentFile, title) else unusedFile(title, file.parentFile!!)
        moveTo(file, target)
        return target
    }

    /** Moves a note or a folder into another folder, and returns its new place. */
    fun move(file: File, folder: File): File {
        if (file.parentFile == folder) return file
        if (folder.startsWith(file)) throw IOException("A folder can't be inside itself")
        val target = if (file.isDirectory) File(folder, file.name) else unusedFile(file.nameWithoutExtension, folder)
        moveTo(file, target)
        return target
    }

    /** Moves a folder, or a note with its images. */
    private fun moveTo(file: File, target: File) {
        // A different case is the same file on some storages
        if (target.exists() && !target.path.equals(file.path, ignoreCase = true)) throw IOException("$target exists")
        target.parentFile?.mkdirs()
        for (part in assets(file) + file) {
            val place = File(target.path + part.path.removePrefix(file.path))
            if (!part.renameTo(place)) throw IOException("Couldn't move $part")
        }
        onChange()
    }

    /** The images of a note, and the preview that the Flutter app saves. */
    private fun assets(file: File): List<File> {
        if (file.isDirectory) return emptyList()
        return file.parentFile?.listFiles { other ->
            other.name.startsWith(file.name) && ASSET_SUFFIX.matches(other.name.removePrefix(file.name))
        }.orEmpty().toList()
    }

    /** The files of the notes, with their images. */
    fun parts(): List<File> = root.walkTopDown().filter { it.isFile && isPart(it) }.toList()

    fun isPart(file: File) = PART.matches(file.name)

    /** Deletes a folder that has nothing left, and the ones that only had that folder. */
    fun deleteEmptyFolders(folder: File) {
        generateSequence(folder) { it.parentFile }.takeWhile { it != root && it.delete() }.count()
    }

    /**
     * Moves a [note] with its images here from another [folder], to the same
     * place that it has there. A different note that is already there stays, and
     * this one gets another name. Returns false if the same note is there.
     */
    fun addFrom(folder: File, note: File): Boolean {
        val place = File(root, note.toRelativeString(folder))
        if (!place.exists()) {
            moveTo(note, place)
            return true
        }
        if (isSameNote(note, place)) return false
        moveTo(note, unusedFile(place.nameWithoutExtension, place.parentFile!!))
        return true
    }

    private fun isSameNote(one: File, other: File): Boolean {
        fun parts(note: File) = (assets(note) + note).filter(::isPart).associateBy { it.name }
        val others = parts(other)
        val parts = parts(one)
        return parts.keys == others.keys && parts.all { (name, part) -> hasSameContents(part, others.getValue(name)) }
    }

    /** Changes the cover of a note that isn't open. A [photo] is saved with the note. */
    fun setCover(file: File, cover: Cover?, photo: ByteArray?) = open(file).use { note ->
        if (note.isReadOnly) throw IOException("A newer app saved the note")
        saveInlineAssets(file, note)
        note.cover = if (photo == null) cover else cover?.copy(photo = addAsset(file, note, photo))
        saveNote(file, note.write(note.initialPage))
        deleteUnusedAssets(file, note.usedAssets())
    }

    // Parts of books

    /** What is sent to the notes that are open. */
    val sent = MutableSharedFlow<SentClipping>()

    /** Adds a part of a book where the person was in a note, and returns its page. Throws an IOException if it can't. */
    suspend fun send(file: File, clipping: Clipping, fonts: NoteFonts): Int {
        if (!isOpen(file)) return change { add(file, clipping, fonts) }
        val toEditor = SentClipping(file, clipping, fonts)
        return withTimeoutOrNull(EDITOR_TIME) {
            // The note may still be opening
            sent.subscriptionCount.first { it > 0 }
            sent.emit(toEditor)
            toEditor.page.await()
        } ?: throw IOException("The editor couldn't add it")
    }

    private fun add(file: File, clipping: Clipping, fonts: NoteFonts): Int = open(file).use { note ->
        if (note.isReadOnly) throw IOException("A newer app saved the note")
        saveInlineAssets(file, note)
        val asset = addAsset(file, note, clipping.picture)
        val (page, _) = note.addClipping(note.initialPage, asset, clipping, fonts) ?: throw IOException("Not a picture")
        // So that it's there when the note opens
        saveNote(file, note.write(page))
        page
    }

    /** Whether something can be added now, which needs the password if it's protected. */
    fun canAdd(file: File) = envelopeOf(file)?.let { vault.keyFor(it) != null } ?: true

    /** The note of this app at [path], or null if it isn't one. */
    fun noteAt(path: String): File? = File(path).canonicalFile.let { place ->
        list().find { it.canonicalFile == place }
    }

    // Trash

    /** Each note has its own folder there, so that notes with the same name fit. */
    private fun trashFolder(now: Long) = generateSequence(now) { it + 1 }.map { File(trash, "$it") }.first { !it.exists() }

    /** Moves a note, or every note in a folder, to the trash. */
    fun discard(file: File, now: Long = System.currentTimeMillis()) {
        if (file.isDirectory) {
            file.walkTopDown().filter(::isNote).toList().forEach { discard(it, now) }
            file.deleteRecursively()
            return
        }
        moveTo(file, File(trashFolder(now), pathOf(file)))
    }

    /** What was deleted last is the first. */
    fun trashed(): List<Trashed> = trash.listFiles().orEmpty().mapNotNull { folder ->
        val deletedAt = folder.name.toLongOrNull() ?: return@mapNotNull null
        val note = folder.walkTopDown().find(::isNote) ?: return@mapNotNull null
        Trashed(note, note.toRelativeString(folder), deletedAt)
    }.sortedByDescending { it.deletedAt }

    fun restore(trashed: Trashed): File {
        val place = File(root, trashed.path)
        val target = unusedFile(place.nameWithoutExtension, place.parentFile!!)
        moveTo(trashed.file, target)
        deleteForever(trashed)
        return target
    }

    fun deleteForever(trashed: Trashed) {
        File(trash, "${trashed.deletedAt}").deleteRecursively()
    }

    fun emptyTrash() = trashed().forEach(::deleteForever)

    /** Deletes what has been in the trash for too long. */
    fun cleanTrash(now: Long = System.currentTimeMillis()) =
        trashed().filter { now - it.deletedAt > TimeUnit.DAYS.toMillis(TRASH_DAYS) }.forEach(::deleteForever)

    // Protection

    fun isProtected(file: File) = Envelope.isProtected(start(file, 8))

    /** Null if the note isn't protected. */
    fun envelopeOf(file: File): Envelope? = Envelope.of(start(file, Envelope.LENGTH))

    private fun start(file: File, length: Int): ByteArray {
        if (!file.exists()) return ByteArray(0)
        val start = ByteArray(length)
        val count = file.inputStream().use { it.read(start) }
        return start.copyOf(count.coerceAtLeast(0))
    }

    /** The one for new protected notes, which may come from another device. */
    fun findEnvelope(): Envelope? {
        if (vault.envelope == null) list().firstNotNullOfOrNull(::envelopeOf)?.let(vault::adopt)
        return vault.envelope
    }

    fun protect(file: File, key: VaultKey) {
        if (isProtected(file)) return
        // The note is the first, so that a protected image always belongs to a protected note
        encrypt(file, key)
        for (part in assets(file)) {
            // The preview shows what is in the note
            if (part.extension == "p") part.delete() else encrypt(part, key)
        }
    }

    private fun encrypt(file: File, key: VaultKey) {
        val contents = file.readBytes()
        if (contents.isEmpty() || Envelope.isProtected(contents)) return
        val encrypted = vault.encrypt(contents, key)
        // This replaces the only copy
        if (!vault.decrypt(encrypted).contentEquals(contents)) throw IOException("Couldn't encrypt $file")
        save(file, encrypted)
    }

    /** Throws a [LockedException] if it's locked. */
    fun unprotect(file: File) {
        for (part in assets(file) + file) {
            if (isProtected(part)) save(part, read(part))
        }
    }

    /** Gives every note with this key the current password. */
    fun replaceEnvelope(envelope: Envelope) {
        for (file in root.walkTopDown() + trash.walkTopDown()) {
            if (file.isDirectory || envelopeOf(file)?.id != envelope.id) continue
            val contents = file.readBytes()
            envelope.bytes.copyInto(contents)
            save(file, contents)
        }
    }

    // Contents

    fun asset(file: File, number: Int) = File("${file.path}.$number")

    /** Saves an image in a new file next to the note, and returns its number. */
    fun addAsset(file: File, note: Note, contents: ByteArray): Int {
        val number = unusedAsset(file, note)
        saveLike(file, asset(file, number), contents)
        return number
    }

    /** The Flutter app stops at the first number that's missing. */
    private fun unusedAsset(file: File, note: Note) =
        generateSequence(note.inlineAssetCount) { it + 1 }.first { !asset(file, it).exists() }

    /**
     * Saves a PDF next to the note, and returns its number and the size of its
     * pages. A book can be larger than the memory.
     */
    fun addPdf(file: File, note: Note, contents: InputStream): Pair<Int, FloatArray> =
        addLarge(file, note, contents, ::measurePdf, ::measurePdf)

    /** Saves audio next to the note, and returns its number and its length in milliseconds. */
    fun addAudio(file: File, note: Note, contents: InputStream): Pair<Int, Long> =
        addLarge(file, note, contents, ::measureAudio, ::measureAudio)

    private fun <T> addLarge(
        file: File,
        note: Note,
        contents: InputStream,
        measure: (File) -> T,
        measureContents: (ByteArray) -> T,
    ): Pair<Int, T> {
        if (envelopeOf(file) != null) {
            // It can't be on the storage without encryption
            val large = contents.readAll()
            val size = measureContents(large)
            return addAsset(file, note, large) to size
        }
        val temporary = File("${file.path}.new.tmp")
        try {
            temporary.parentFile?.mkdirs()
            temporary.outputStream().use {
                contents.copyTo(it)
                it.fd.sync()
            }
            val size = measure(temporary)
            val number = unusedAsset(file, note)
            if (!temporary.renameTo(asset(file, number))) throw IOException("Couldn't save the file")
            onChange()
            return number to size
        } finally {
            temporary.delete()
        }
    }

    /** Deletes what is in a file that isn't in the note anymore. */
    fun deleteAsset(file: File, number: Int) {
        // The Flutter app stops at the first number that's missing, and an empty file is a deleted one for the server
        if (asset(file, number + 1).exists()) save(asset(file, number), byteArrayOf(0))
        else if (asset(file, number).delete()) onChange()
    }

    /** Deletes the last image files if they aren't in the note anymore. */
    fun deleteUnusedAssets(file: File, used: Collection<Int>) {
        val firstUnused = (used.maxOrNull() ?: -1) + 1
        generateSequence(firstUnused) { it + 1 }.map { asset(file, it) }.takeWhile { it.exists() }.forEach { it.delete() }
    }

    /** Saves the images that an old note had inside, if it's an old note. */
    fun saveInlineAssets(file: File, note: Note) {
        for (index in 0 until note.inlineAssetCount) saveLike(file, asset(file, index), note.inlineAsset(index))
    }

    /** Throws a [LockedException] instead of saving a protected note without protection. */
    fun saveNote(file: File, contents: ByteArray) = saveLike(file, file, contents)

    /** Protects [part] if the [note] is protected. */
    private fun saveLike(note: File, part: File, contents: ByteArray) {
        val envelope = envelopeOf(note) ?: return save(part, contents)
        save(part, vault.encrypt(contents, vault.keyFor(envelope) ?: throw LockedException()))
    }

    /** Leaves either the old or the new contents, even if the app is killed. */
    fun save(file: File, contents: ByteArray) {
        val directory = file.parentFile ?: throw IOException("$file has no folder")
        directory.mkdirs()
        val temporary = File(directory, "${file.name}.tmp")
        temporary.outputStream().use {
            it.write(contents)
            it.fd.sync()
        }
        if (!temporary.renameTo(file)) throw IOException("Couldn't replace $file")
        onChange()
    }

    /** The same with [contents] that may not fit in the memory. */
    fun save(file: File, contents: File) {
        val directory = file.parentFile ?: throw IOException("$file has no folder")
        directory.mkdirs()
        val temporary = File(directory, "${file.name}.tmp")
        temporary.outputStream().use { output ->
            contents.inputStream().use { it.copyTo(output) }
            output.fd.sync()
        }
        if (!temporary.renameTo(file)) throw IOException("Couldn't replace $file")
        onChange()
    }

    /** Adds a note with a name like [title]. The key of each one of its [parts] is how its name ends after the one of the note. */
    fun addCopy(title: String, folder: File, parts: Map<String, File>): File {
        val file = unusedFile(title, folder)
        // The note is the last one, so that it always has its images
        for ((ending, part) in parts.entries.sortedByDescending { it.key }) save(File(file.path + ending), part)
        return file
    }

    /** Deletes a note without the trash. */
    private fun delete(file: File) {
        assets(file).forEach { it.delete() }
        if (file.delete()) onChange()
    }

    /** Imports an `.sbn2`, `.sbn`, `.sba`, or `.pdf` file. Throws an IOException if it isn't one. */
    fun import(name: String, contents: ByteArray, folder: File = root): File {
        val title = name.substringBeforeLast('.')
        return when (name.substringAfterLast('.').lowercase()) {
            NOTE_EXTENSION -> importNote(folder, title, contents, isOldFormat = false)
            "sbn" -> importNote(folder, title, contents, isOldFormat = true)
            "sba" -> importArchive(folder, title, contents)
            "pdf" -> importPdf(folder, title, contents.inputStream())
            else -> throw IOException("Unknown kind of file")
        }
    }

    private fun importNote(
        folder: File,
        title: String,
        contents: ByteArray,
        isOldFormat: Boolean,
        assets: Map<String, ByteArray> = emptyMap(),
    ): File {
        val file = unusedFile(title, folder)
        if (Envelope.of(contents) != null) {
            for ((suffix, asset) in assets) save(File("${file.path}.$suffix"), asset)
            save(file, contents)
            return file
        }
        // Reading it first keeps broken files out
        Note.read(contents, isOldFormat).use { note ->
            for ((suffix, asset) in assets) save(File("${file.path}.$suffix"), asset)
            if (isOldFormat) saveInlineAssets(file, note)
            save(file, if (isOldFormat) note.write(note.initialPage) else contents)
        }
        return file
    }

    /** A new note to write on the pages of a PDF. */
    fun importPdf(folder: File, title: String, contents: InputStream): File {
        val file = unusedFile(title, folder)
        Note.create().use { note ->
            val (asset, sizes) = addPdf(file, note, contents)
            note.insertPdf(asset, sizes)
            saveNote(file, note.write(0))
        }
        return file
    }

    private fun importArchive(folder: File, title: String, contents: ByteArray): File {
        val note = Regex(""".*\.(sbn2?)""", RegexOption.IGNORE_CASE)
        val asset = Regex(""".*\.sbn2?\.(\d+)""", RegexOption.IGNORE_CASE)
        var main: Pair<String, ByteArray>? = null
        val assets = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(contents)).use { zip ->
            for (entry in generateSequence { zip.nextEntry }) {
                note.matchEntire(entry.name)?.let { main = it.groupValues[1] to zip.readBytes() }
                asset.matchEntire(entry.name)?.let { assets[it.groupValues[1]] = zip.readBytes() }
            }
        }
        val (extension, bytes) = main ?: throw IOException("The archive has no note")
        return importNote(folder, title, bytes, isOldFormat = extension.equals("sbn", ignoreCase = true), assets)
    }

    private fun unusedFile(name: String, folder: File): File {
        val title = cleanName(name)
        return generateSequence(1) { it + 1 }
            .map { File(folder, if (it == 1) "$title.$NOTE_EXTENSION" else "$title ($it).$NOTE_EXTENSION") }
            .first { !it.exists() }
    }

    /** Without what other systems don't allow in a name, because notes can be synced with them. */
    private fun cleanName(name: String): String =
        name.replace(Regex("""[/\\:*?"<>|\u0000-\u001f]"""), " ").trim().trimStart('.', '_').trimEnd('.')
            .ifEmpty { "Sapere" }

    companion object {
        private var instance: NoteStore? = null

        /** There's only one, so that all the changes are in order. */
        fun of(context: Context): NoteStore {
            val root = File(context.getDir("flutter", Context.MODE_PRIVATE), "Saber")
            return instance?.takeIf { it.root == root }
                ?: NoteStore(root, File(context.filesDir, "trash"), Vault(Settings.of(context))).also { instance = it }
        }
    }
}

internal fun hasSameContents(one: File, other: File): Boolean {
    if (one.length() != other.length()) return false
    one.inputStream().buffered().use { a ->
        other.inputStream().buffered().use { b ->
            while (true) {
                val byte = a.read()
                if (byte != b.read()) return false
                if (byte < 0) return true
            }
        }
    }
}

/** The images of a note. [file] is where it is now. */
fun NoteStore.assetsOf(note: Note, file: () -> File) = NoteAssets(
    note,
    plainFile = { number -> asset(file(), number).takeIf { it.exists() && !isProtected(it) } },
    readAsset = { read(asset(file(), it)) },
)

/** Throws an IOException if the file can't be read or imported. */
fun NoteStore.import(context: Context, uri: Uri, folder: File = root): File {
    val name = displayName(context, uri)
    val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("Couldn't open $name")
    return stream.use {
        if (name.endsWith(".pdf", ignoreCase = true)) importPdf(folder, name.dropLast(4), it) else import(name, it.readAll(), folder)
    }
}

/** Throws an IOException if it doesn't fit in the memory, instead of closing the app. */
fun InputStream.readAll(): ByteArray = try {
    readBytes()
} catch (error: OutOfMemoryError) {
    throw IOException("The file is too large", error)
}

fun displayName(context: Context, uri: Uri): String {
    val columns = arrayOf(OpenableColumns.DISPLAY_NAME)
    val name = context.contentResolver.query(uri, columns, null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
    return name ?: uri.lastPathSegment.orEmpty()
}
