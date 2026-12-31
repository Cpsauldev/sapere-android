package com.cpsauldev.sapere.books

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** For how long the screen says that everything has arrived, in milliseconds. */
private const val FINISHED_TIME = 2000L

/** A book that isn't here yet, but already has its place among the others. */
class ArrivingBook(val book: Book) {
    /** From 0 to 1. It stays at 0 if it isn't known. */
    var progress by mutableFloatStateOf(0f)

    /** Its cover is here before the rest. */
    var hasCover by mutableStateOf(false)

    /** Whether the screen has shown it already, so that it doesn't appear again when the person scrolls. */
    var isShown = false
}

/** How many books of the ones that arrive together are here. */
data class ArrivalCount(val done: Int, val total: Int) {
    val isFinished get() = done == total
}

/** Some books that arrive together. Only the main thread changes it. */
class Arrivals(private val scope: CoroutineScope) {
    private val waiting = mutableStateListOf<ArrivingBook>()
    val books: List<ArrivingBook> get() = waiting

    /** Null if there isn't anything to say. */
    var count by mutableStateOf<ArrivalCount?>(null)
        private set
    private var clearing: Job? = null

    operator fun get(id: String) = waiting.find { it.book.id == id }

    /** Can be called again before the others arrive. */
    fun expect(books: List<Book>) {
        val new = books.filter { this[it.id] == null }
        if (new.isEmpty()) return
        clearing?.cancel()
        val current = count?.takeIf { !it.isFinished } ?: ArrivalCount(0, 0)
        waiting += new.map(::ArrivingBook)
        count = current.copy(total = current.total + new.size)
    }

    fun arrive(id: String) {
        if (remove(id)) change { it.copy(done = it.done + 1) }
    }

    /** It won't arrive. */
    fun giveUp(id: String) {
        if (remove(id)) change { it.copy(total = it.total - 1) }
    }

    /** None of the ones that are missing will. */
    fun giveUp() = waiting.map { it.book.id }.forEach(::giveUp)

    private fun remove(id: String) = waiting.removeAll { it.book.id == id }

    private fun change(change: (ArrivalCount) -> ArrivalCount) {
        val changed = change(count ?: return)
        count = changed.takeIf { it.total > 0 }
        if (!changed.isFinished) return
        clearing = scope.launch {
            delay(FINISHED_TIME)
            count = null
        }
    }
}
