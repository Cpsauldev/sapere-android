package com.cpsauldev.sapere.sync

import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.books.ArrivingBook
import com.cpsauldev.sapere.books.Book
import com.cpsauldev.sapere.books.BookStore
import com.cpsauldev.sapere.books.BookType
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

private const val BOOKS = "books:"
private const val STATE = "state"
private const val NOTES = "notes/"
private const val COVER = "cover.jpg"
private const val PROGRESS_STEP = 0.02f

/** What an EPUB has besides what the person does in it. They never change. */
private val FILES = listOf("book.epub", COVER)

/** With what the server says, a file can only end in the folder of its book. */
private val BOOK_PATH = Regex("""$BOOKS[0-9a-f-]{36}/($STATE|book\.epub|cover\.jpg|$NOTES[^/]+\.sbn2(\.\d+)?)""")

internal fun isBookPath(path: String) = BOOK_PATH.matches(path)

/**
 * The books of a [Round]. Each one has its files, its handwritten notes, and
 * what is in [Book], which is merged when two devices have changed it.
 */
internal class BookRound(
    private val round: Round,
    private val books: BookStore,
    private val notes: NoteStore,
    /** By identifier, how each book was after the last time. */
    private val synced: ConcurrentHashMap<String, Book>,
    /** Whether the new ones can be transferred, which are large. */
    private val takesNew: Boolean,
    /** How many files can be transferred at the same time. */
    private val transfers: Int,
) {
    @Volatile
    var hasWaiting = false
        private set

    private val pathsById = (round.remote.keys + round.synced.keys).filter(::isBookPath).groupBy(::idOf)

    private fun idOf(path: String) = path.removePrefix(BOOKS).substringBefore('/')
    private fun path(id: String, name: String) = "$BOOKS$id/$name"
    private fun state(id: String) = path(id, STATE)

    /** Only the main thread uses the list of books. */
    private suspend fun <T> onMain(action: suspend () -> T): T = withContext(Dispatchers.Main) { action() }

    /** What to do with each book. */
    suspend fun tasks(): List<suspend () -> Unit> {
        val here = onMain {
            books.load()
            books.books.orEmpty().map { it.id }
        }
        val unknown = pathsById.keys.filter { it !in here && !round.synced.containsKey(state(it)) && round.isThere(state(it)) }
        val new = if (takesNew) readStates(unknown, areNeeded = here.any { it !in pathsById }) else emptyMap()
        val skipped = if (takesNew) joinSame(here, new) else emptySet()
        val current = onMain {
            books.books.orEmpty().map { it.id }.also { current ->
                // Their places are there from the start
                books.received.expect(new.values.filter { it.id !in current && it.id !in skipped && isComplete(it) })
            }
        }
        return (current + pathsById.keys).distinct().filter { it !in skipped }.map { id -> suspend { sync(id) } }
    }

    /**
     * What there is on the server about some books, without the ones that can't be read.
     * If [areNeeded], a problem with the server isn't one of those.
     */
    private suspend fun readStates(ids: List<String>, areNeeded: Boolean): Map<String, Book> = coroutineScope {
        val limit = Semaphore(transfers)
        ids.map { id ->
            async {
                limit.withPermit {
                    try {
                        readState(id, round.remote.getValue(state(id)))
                    } catch (_: FileException) {
                        null
                    } catch (error: ServerException) {
                        if (areNeeded || error.code == 401) throw error
                        null
                    }
                }
            }
        }.awaitAll().filterNotNull().associateBy { it.id }
    }

    /**
     * Finds the books that the person added on two devices before they were
     * synced, and makes them the same one. Returns the ones that have to wait.
     */
    private suspend fun joinSame(here: List<String>, unknown: Map<String, Book>): Set<String> {
        val new = here.filter { it !in pathsById }
        if (new.isEmpty() || unknown.isEmpty()) return emptySet()
        val contents = unknown.values.filter { it.content.isNotEmpty() }.associateTo(HashMap()) { it.content to it.id }
        val skipped = HashSet<String>()
        for (id in new) {
            val content = onMain { books.contentOf(id) }.ifEmpty { null } ?: continue
            val other = contents.remove(content) ?: continue
            if (!onMain { books.rename(id, other) }) skipped += listOf(id, other)
        }
        return skipped
    }

    private suspend fun sync(id: String) {
        val state = round.remote[state(id)]
        val isThere = round.isThere(state(id))
        val last = round.synced[state(id)]
        val book = onMain { books[id] }
        when {
            book == null && !isThere -> {
                forget(id)
                // What another device couldn't delete, or hasn't finished uploading
                if (state != null) deleteFiles(id)
            }
            book == null && last != null -> if (hasNewWork(id, state!!, last)) get(id, state) else deleteOnServer(id, state)
            book == null -> if (takesNew) get(id, state!!) else hasWaiting = true
            !isThere && state != null && last != null && !hasNewWork(book) -> deleteHere(id)
            !isThere -> if (takesNew) put(book) else hasWaiting = true
            else -> merge(book, state!!, last)
        }
    }

    // Deleting. What the person did in the book meanwhile on another device is worth more.

    private fun hasNewWork(one: Book?, other: Book) =
        one == null || one.annotations != other.annotations || one.bookmarks != other.bookmarks

    /** On the server. */
    private fun hasNewWork(id: String, state: RemoteFile, last: Synced): Boolean {
        if (state.version == last.version) return false
        val hasNewNotes = pathsById[id].orEmpty().any { NOTES in it && round.isThere(it) && round.remote[it]?.version != round.synced[it]?.version }
        return hasNewNotes || readState(id, state)?.let { hasNewWork(synced[id], it) } == true
    }

    /** Here. */
    private suspend fun hasNewWork(book: Book): Boolean {
        val (_, local) = notesOf(book)
        return hasNewWork(synced[book.id], book) || local.any { (path, state) -> round.synced[path]?.local != state }
    }

    private suspend fun deleteHere(id: String) {
        // The next time, it's closed
        if (!onMain { books.deleteClosed(id) }) return
        forget(id)
        round.hasArrivals = true
    }

    private fun deleteOnServer(id: String, state: RemoteFile) {
        round.server.delete(state)
        deleteFiles(id)
        forget(id)
    }

    private fun deleteFiles(id: String) {
        val files = pathsById[id].orEmpty().filter { it != state(id) }.mapNotNull(round.remote::get)
        round.server.forget(files.flatMap { it.older + it })
    }

    private fun forget(id: String) {
        pathsById[id].orEmpty().forEach(round.synced::remove)
        synced.remove(id)
    }

    // Transferring

    private suspend fun put(book: Book) {
        val content = onMain { books.contentOf(book.id) }
        syncFiles(book)
        syncNotes(book)
        // The last one, because the other devices look for it
        putState((onMain { books[book.id] } ?: return).copy(content = content))
    }

    private suspend fun putState(book: Book) = withTemporary { file ->
        file.writeText("${book.toJson()}")
        val path = state(book.id)
        round.upload(path) { encrypt ->
            encrypt(file)
            LocalFile(0, System.currentTimeMillis())
        }
        synced[book.id] = book
    }

    private fun readState(id: String, file: RemoteFile): Book? = withTemporary {
        round.fetch(state(id), file, it) ?: return null
        try {
            Book.read(id, JSONObject(it.readText()))
        } catch (error: JSONException) {
            throw FileException("Damaged book", error)
        }
    }

    private fun filesOf(id: String) = pathsById.getValue(id).filter { it != state(id) && round.isThere(it) }

    private fun isComplete(book: Book) =
        path(book.id, if (book.type == BookType.Pdf) "${NOTES}book.sbn2" else "book.epub") in filesOf(book.id)

    /** Not each piece, because there are thousands. */
    private fun ArrivingBook.show(new: Float) {
        if (new >= progress + PROGRESS_STEP) progress = new.coerceAtMost(1f)
    }

    /** Brings a book that isn't here. */
    private suspend fun get(id: String, state: RemoteFile) {
        val book = readState(id, state) ?: return
        if (!isComplete(book)) throw FileException("The book isn't complete")
        val cover = path(id, COVER)
        // The cover is the first thing that the person sees
        val files = filesOf(id).sortedByDescending { it == cover }
        val size = files.sumOf { round.remote.getValue(it).size }.toFloat()
        val arriving = onMain { books.received[id] }
        var before = 0L
        val arrived = HashMap<String, Synced>()
        books.add(book) { folder ->
            for (path in files) {
                val file = round.remote.getValue(path)
                val place = File(folder, path.removePrefix(path(id, "")))
                place.parentFile!!.mkdirs()
                round.fetch(path, file, place) { arriving?.show((before + it) / size) } ?: throw FileException("The book isn't complete")
                before += file.size
                if (path == cover) arriving?.hasCover = true
                place.setLastModified(file.modified)
                arrived[path] = Synced(Round.stateOf(place), file.version)
            }
        }
        round.synced += arrived
        round.synced[state(id)] = Synced(LocalFile(0, state.modified), state.version)
        synced[id] = book
        round.hasArrivals = true
    }

    private suspend fun syncFiles(book: Book) {
        for (name in FILES) {
            val path = path(book.id, name)
            val file = File(books.folder(book.id), name)
            if (file.exists() && !round.isThere(path)) {
                round.upload(path) { encrypt ->
                    encrypt(file)
                    Round.stateOf(file)
                }
            }
        }
    }

    private suspend fun notesOf(book: Book): Pair<NotePlace, Map<String, LocalFile>> {
        val place = NotePlace(path(book.id, NOTES), books.notes(book), notes, book.title)
        return place to place.store.change { parts().associate { place.pathOf(it) to Round.stateOf(it) } }
    }

    private suspend fun syncNotes(book: Book) {
        val (place, local) = notesOf(book)
        val others = pathsById[book.id].orEmpty().filter { NOTES in it }
        for ((note, parts) in (local.keys + others).groupBy(Round::noteOf)) round.syncNote(place, note, parts.distinct(), local)
    }

    /** Both have it. */
    private suspend fun merge(book: Book, state: RemoteFile, last: Synced?) {
        syncFiles(book)
        syncNotes(book)
        val base = synced[book.id].takeIf { last != null }
        val isNew = last?.version != state.version || state.older.isNotEmpty()
        if (!isNew && base == book) return
        val others = if (isNew) (listOf(state) + state.older).mapNotNull { readState(book.id, it) } else emptyList()
        val merged = onMain { books.merge(book.id, base, others) } ?: return
        if (isNew && merged == others.firstOrNull()) {
            round.synced[state(book.id)] = Synced(LocalFile(0, state.modified), state.version)
            synced[book.id] = merged
        } else {
            putState(merged)
        }
        round.server.forget(state.older)
    }
}

/** When the person was there. Before syncing, only the time when they opened the book is known. */
private val Book.readAt get() = if (placedAt > 0) placedAt else openedAt

/** Whether the person has read on both devices since they were the same, and [mine] is behind. */
internal fun isBehind(base: Book?, mine: Book, theirs: Book) =
    base != null && mine.readAt != base.readAt && theirs.readAt != base.readAt && theirs.readAt < mine.readAt &&
        theirs.progress > mine.progress + 0.01f

/**
 * Joins what the person did in a book on two devices since it was like [base],
 * which is null if it isn't known. The last place where they read is the one
 * that stays, and nothing that they highlighted is lost.
 */
internal fun mergeBooks(base: Book?, mine: Book, theirs: Book): Book {
    val last = if (theirs.readAt > mine.readAt) theirs else mine

    fun <T> pick(value: (Book) -> T): T = when {
        base != null && value(mine) == value(base) -> value(theirs)
        base != null && value(theirs) == value(base) -> value(mine)
        else -> value(if (theirs.openedAt > mine.openedAt) theirs else mine)
    }

    fun <T> join(key: (T) -> Any, progress: (T) -> Float, values: (Book) -> List<T>): List<T> {
        val before = base?.let(values).orEmpty().associateBy(key)
        val here = values(mine).associateBy(key)
        val there = values(theirs).associateBy(key)
        return (here.keys + there.keys).mapNotNull {
            val one = here[it]
            val other = there[it]
            when {
                one == other || other == before[it] && other != null -> one
                one == before[it] && one != null -> other
                // It was changed on one of them, and maybe deleted on the other one
                else -> (if (last === theirs) other ?: one else one ?: other)
            }
        }
            // In the same order on both, or they would never be equal
            .sortedWith(compareBy<T> { progress(it) }.thenBy { "${key(it)}" })
    }

    return mine.copy(
        title = pick(Book::title), author = pick(Book::author), shelf = pick(Book::shelf), spokenLanguage = pick(Book::spokenLanguage),
        addedAt = minOf(mine.addedAt, theirs.addedAt), openedAt = maxOf(mine.openedAt, theirs.openedAt),
        place = last.place, chapter = last.chapter, progress = last.progress, placedAt = last.placedAt,
        isFinished = if (base == null) mine.isFinished || theirs.isFinished else pick(Book::isFinished),
        annotations = join({ it.id }, { it.progress }, Book::annotations),
        bookmarks = join({ it.place }, { it.progress }, Book::bookmarks),
        content = mine.content.ifEmpty { theirs.content },
    )
}
