package com.cpsauldev.sapere.books

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.displayName
import com.cpsauldev.sapere.sync.isBehind
import com.cpsauldev.sapere.sync.mergeBooks
import com.cpsauldev.sapere.vault.Vault
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import org.readium.r2.shared.publication.services.cover
import org.readium.r2.shared.publication.services.isRestricted

private const val COVER_WIDTH = 480

/** A book that only the app of its store can open. */
class ProtectedBookException : IOException("The book has copy protection")

/** A place in a book that is after the one here. */
class Further(val place: String, val progress: Float)

/**
 * The books on this device, apart from the notes. Each one has a folder with:
 *
 * - `book.json`: what [Book] has.
 * - `book.epub`, also for the books in other formats, or for a PDF, `notes/book.sbn2`, which is a note on its pages.
 * - `cover.jpg`, if it has one.
 * - `notes`: the handwritten notes, in the format of the others.
 *
 * Only the main thread changes [books].
 */
class BookStore(private val context: Context, val root: File, private val vault: Vault) {
    private val order = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val noteStores = ConcurrentHashMap<String, NoteStore>()

    /** The last one that was opened or added first. Null until they've been read. */
    var books by mutableStateOf<List<Book>?>(null)
        private set

    /** Called when a book or its notes change, and whether it's only the place where the person is. */
    var onChange: (isPlace: Boolean) -> Unit = {}

    /** The ones that are on the screen, by identifier. */
    private val open = mutableMapOf<String, Int>()

    /** Where the person got to on another device, by identifier. It replaced the place here. */
    val arrivals = mutableStateMapOf<String, String>()

    /** The same, when they've read here too since then but not so far. */
    val further = mutableStateMapOf<String, Further>()

    /** The ones that are being added from files. */
    val imports = Arrivals(scope)

    /** The ones that are being brought from other devices. */
    val received = Arrivals(scope)

    val shelves get() = books.orEmpty().map { it.shelf }.filter { it.isNotEmpty() }.distinct().sorted()

    operator fun get(id: String) = books?.find { it.id == id }

    fun folder(id: String) = File(root, id)
    fun file(book: Book) = File(folder(book.id), "book.${book.type.extension}")
    fun cover(book: Book) = File(folder(book.id), "cover.jpg")

    /** The pages of a PDF, or the handwritten notes of an EPUB. */
    fun notes(book: Book): NoteStore = noteStores.computeIfAbsent(book.id) {
        NoteStore(File(folder(book.id), "notes").apply { mkdirs() }, File(folder(book.id), "trash"), vault)
            .apply { onChange = { this@BookStore.onChange(false) } }
    }

    fun pdfNote(book: Book) = File(notes(book).root, "book.sbn2")
    fun drawing(book: Book, annotation: Annotation) = File(notes(book).root, "${annotation.id}.sbn2")

    suspend fun load() {
        if (books != null) return
        val found = withContext(Dispatchers.IO) {
            root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { folder ->
                try {
                    Book.read(folder.name, JSONObject(AtomicFile(File(folder, "book.json")).readFully().decodeToString()))
                } catch (_: IOException) {
                    // It wasn't completely imported
                    folder.deleteRecursively()
                    null
                } catch (error: JSONException) {
                    Log.w("BookStore", "Couldn't read ${folder.name}", error)
                    null
                }
            }
        }
        if (books == null) books = found.sorted()
    }

    private fun List<Book>.sorted() = sortedByDescending { it.usedAt }

    /**
     * Changes a book that may have changed in the meantime. It's saved in the
     * background. If the person hasn't moved, a different place is only how this
     * screen shows the same one.
     */
    fun update(id: String, hasMoved: Boolean = true, change: (Book) -> Book) {
        val current = this[id] ?: return
        var changed = change(current)
        if (changed == current) return
        if (hasMoved && changed.place != current.place) {
            changed = changed.copy(placedAt = System.currentTimeMillis())
        }
        set(id, changed)
        onChange(changed.isSameExceptPlace(current))
    }

    private fun set(id: String, changed: Book) {
        books = books.orEmpty().map { if (it.id == id) changed else it }.sorted()
        // Starts right away, so that the last change is the one that stays
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            order.withLock {
                withContext(Dispatchers.IO) {
                    try {
                        // It may have been deleted
                        if (folder(id).isDirectory) write(changed)
                    } catch (error: IOException) {
                        Log.w("BookStore", "Couldn't save $id", error)
                    }
                }
            }
        }
    }

    private fun write(book: Book) {
        val file = AtomicFile(File(folder(book.id), "book.json"))
        val output = file.startWrite()
        try {
            output.write(book.toJson().toString().encodeToByteArray())
            file.finishWrite(output)
        } catch (error: IOException) {
            file.failWrite(output)
            throw error
        }
    }

    // Syncing

    fun setOpen(id: String, isOpen: Boolean) {
        val count = (open[id] ?: 0) + if (isOpen) 1 else -1
        if (count > 0) open[id] = count else open -= id
    }

    /** Joins a book with how it is on [others]. Null if it isn't here anymore. */
    fun merge(id: String, base: Book?, others: List<Book>): Book? {
        val mine = this[id] ?: return null
        val merged = others.fold(mine) { book, other -> mergeBooks(base, book, other) }
        others.filter { isBehind(base, mine, it) }.maxByOrNull { it.progress }?.let { further[id] = Further(it.place, it.progress) }
        if (merged.place != mine.place) {
            further -= id
            if (id in open) arrivals[id] = merged.place
        }
        if (merged != mine) set(id, merged)
        return merged
    }

    /** Adds a book from another device. [fill] puts its files in the folder, in the background. */
    suspend fun add(book: Book, fill: suspend (File) -> Unit) {
        withContext(Dispatchers.IO) {
            val folder = folder(book.id)
            try {
                folder.mkdirs()
                fill(folder)
                write(book)
            } catch (error: Throwable) {
                folder.deleteRecursively()
                throw error
            }
        }
        withContext(Dispatchers.Main) {
            books = (books.orEmpty().filter { it.id != book.id } + book).sorted()
            received.arrive(book.id)
        }
    }

    /** Finds out which text a book has, if it isn't known. */
    suspend fun contentOf(id: String): String {
        val book = this[id] ?: return ""
        if (book.content.isNotEmpty()) return book.content
        // The first file next to the note is the PDF
        val file = if (book.type == BookType.Pdf) File("${pdfNote(book).path}.0") else file(book)
        val content = withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext ""
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val piece = ByteArray(1 shl 16)
                generateSequence { input.read(piece).takeIf { it >= 0 } }.forEach { digest.update(piece, 0, it) }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        this[id]?.let { set(id, it.copy(content = content)) }
        return content
    }

    /** Gives a book the identifier that it has on the other devices. Returns false if it's open. */
    suspend fun rename(id: String, newId: String): Boolean {
        val book = this[id] ?: return false
        if (id in open) return false
        order.withLock {
            withContext(Dispatchers.IO) {
                if (!folder(id).renameTo(folder(newId))) throw IOException("Couldn't move the book")
            }
        }
        noteStores -= id
        // It may have changed in the meantime
        val current = this[id] ?: book
        books = books.orEmpty().filter { it.id != id } + current.copy(id = newId)
        set(newId, current.copy(id = newId))
        return true
    }

    /** Deletes a book that was deleted on another device. Returns false if it's open. */
    suspend fun deleteClosed(id: String): Boolean {
        if (id in open) return false
        remove(setOf(id))
        return true
    }

    suspend fun delete(ids: Set<String>) {
        remove(ids)
        onChange(false)
    }

    private suspend fun remove(ids: Set<String>) {
        books = books.orEmpty().filter { it.id !in ids }
        order.withLock {
            withContext(Dispatchers.IO) {
                // Without this file the rest is deleted the next time, if the app closes now
                for (id in ids) {
                    AtomicFile(File(folder(id), "book.json")).delete()
                    folder(id).deleteRecursively()
                }
            }
        }
        noteStores.keys -= ids
    }

    /** Adds several books, which have their places from the start. [onProblem] gets the ones that can't be added. */
    suspend fun importAll(uris: List<Uri>, shelf: String, onProblem: (name: String, error: Exception) -> Unit) {
        val names = withContext(Dispatchers.IO) { uris.map { displayName(context, it) } }
        val now = System.currentTimeMillis()
        // In the same order as they were chosen
        val expected = names.mapIndexed { index, name -> newBook(name, now + names.size - index, shelf) }
        imports.expect(expected)
        try {
            for ((index, book) in expected.withIndex()) {
                try {
                    import(uris[index], names[index], book)
                } catch (error: IOException) {
                    onProblem(names[index], error)
                } catch (error: SecurityException) {
                    onProblem(names[index], error)
                }
                // If it's here, it isn't one of them anymore
                imports.giveUp(book.id)
            }
        } finally {
            imports.giveUp()
        }
    }

    private fun newBook(fileName: String, addedAt: Long, shelf: String = "") =
        Book(UUID.randomUUID().toString(), BookType.Epub, fileName.substringBeforeLast('.'), shelf = shelf, addedAt = addedAt)

    /**
     * Copies a book that is in another app. Throws an [IOException] if it can't be read,
     * which is a [ProtectedBookException] if it has copy protection.
     */
    suspend fun import(uri: Uri): Book {
        val name = displayName(context, uri)
        return import(uri, name, newBook(name, System.currentTimeMillis()))
    }

    private suspend fun import(uri: Uri, name: String, new: Book): Book {
        load()
        val book = withContext(Dispatchers.IO) {
            val folder = folder(new.id)
            if (!folder.mkdirs()) throw IOException("Couldn't create $folder")
            try {
                val copy = File(folder, "copy")
                (context.contentResolver.openInputStream(uri) ?: throw IOException("Couldn't open $name")).use { input ->
                    copy.outputStream().use(input::copyTo)
                }
                add(new, name, copy)
            } catch (error: Throwable) {
                folder.deleteRecursively()
                throw error
            }
        }
        books = (books.orEmpty() + book).sorted()
        imports.arrive(book.id)
        onChange(false)
        return book
    }

    private suspend fun add(new: Book, fileName: String, copy: File): Book {
        val start = copy.inputStream().use { input -> ByteArray(4).also { input.read(it) } }
        var book = new
        val cover: Bitmap?
        if (start.decodeToString() == "%PDF") {
            book = book.copy(type = BookType.Pdf)
            cover = firstPage(copy)
            val notes = notes(book)
            copy.inputStream().use { notes.importPdf(notes.root, "book", it) }
            if (!copy.delete()) Log.w("BookStore", "Couldn't delete the copy")
        } else {
            val file = file(book)
            when (NativeBooks.convert(copy.path, fileName, file.path)) {
                NativeBooks.PROTECTED -> throw ProtectedBookException()
                NativeBooks.ALREADY_EPUB -> if (!copy.renameTo(file)) throw IOException("Couldn't move the book")
                else -> if (!copy.delete()) Log.w("BookStore", "Couldn't delete the copy")
            }
            val publication = Publications.of(context).open(file)
            try {
                if (publication.isRestricted) throw ProtectedBookException()
                book = book.copy(
                    title = publication.metadata.title?.takeIf { it.isNotBlank() } ?: new.title,
                    author = publication.metadata.authors.joinToString { it.name },
                )
                cover = publication.cover()
            } finally {
                publication.close()
            }
        }
        if (cover != null) {
            val small = if (cover.width > COVER_WIDTH) {
                cover.scale(COVER_WIDTH, (cover.height * COVER_WIDTH / cover.width).coerceAtLeast(1))
            } else {
                cover
            }
            FileOutputStream(cover(book)).use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        }
        write(book)
        return book
    }

    private fun firstPage(pdf: File): Bitmap? = try {
        PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { document ->
            document.openPage(0).use { page ->
                createBitmap(COVER_WIDTH, (page.height * COVER_WIDTH / page.width).coerceIn(1, 3 * COVER_WIDTH)).also {
                    it.eraseColor(Color.WHITE)
                    page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            }
        }
    } catch (_: SecurityException) {
        throw ProtectedBookException()
    }

    companion object {
        private var instance: BookStore? = null

        /** Books can be large, and Android doesn't make any copy if everything together is too large. */
        fun of(context: Context): BookStore {
            val root = File(context.applicationContext.noBackupFilesDir, "books")
            return instance?.takeIf { it.root == root }
                ?: BookStore(context.applicationContext, root, NoteStore.of(context).vault).also { instance = it }
        }
    }
}

/** What the files of books end in, except PDF. */
private val BOOKS = setOf("epub", "mobi", "azw", "azw3", "prc", "kfx", "fb2", "cbz", "docx", "txt", "md", "markdown", "html", "htm", "xhtml")
private val BOOK_TYPES = setOf(
    "application/epub+zip", "application/x-mobipocket-ebook", "application/vnd.amazon.ebook", "application/vnd.amazon.mobi8-ebook",
    "application/x-fictionbook+xml", "application/vnd.comicbook+zip", "application/x-cbz",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "text/plain", "text/markdown", "text/html",
)

/** Whether a file from another app is a book instead of a note. PDFs from other apps are to write on them. */
fun isBook(context: Context, uri: Uri): Boolean {
    val name = displayName(context, uri).lowercase()
    return context.contentResolver.getType(uri) in BOOK_TYPES || name.substringAfterLast('.') in BOOKS || name.endsWith(".fb2.zip")
}
