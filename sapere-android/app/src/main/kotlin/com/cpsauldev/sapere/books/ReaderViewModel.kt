package com.cpsauldev.sapere.books

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.cpsauldev.sapere.Eink
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.Tips
import com.cpsauldev.sapere.currentLanguage
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.editor.HIGHLIGHTER_COLORS
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.positions
import org.readium.r2.shared.publication.services.search.search
import org.readium.r2.shared.util.getOrElse

private const val MOST_RESULTS = 300
private const val SAVE_DELAY = 500L

/** Until the sentence that is read aloud is marked. */
private const val MARK_DELAY = 500L

/** If a part of the mark is on the page. */
private const val SHOWS_VOICE = """Array.from(document.querySelectorAll('[data-group="$SPOKEN"] *')).some(mark => {
    const area = mark.getBoundingClientRect();
    return area.width > 0 && area.right > 0 && area.left < innerWidth && area.bottom > 0 && area.top < innerHeight;
})"""

/** How long the navigator can take to show the place where the person was. */
private const val SETTLE_TIME = 1500L

/** In the pixels of CSS. A line of the pen that is less high than this is over only one line of text. */
private const val PEN_LINE = 18f

/** In how many places to look for text, in each direction. */
private const val SAMPLES = 9

/** Reading until here is finishing it, because the last pages are often about the publisher. */
private const val FINISHED = 0.995f

/** In pixels, for the picture of a text. */
private const val PICTURE_WIDTH = 1000
private const val PICTURE_TEXT = 32f
private const val PICTURE_MARGIN = 24

/** What is selected in the book, and where it is on the screen. */
class BookSelection(val place: Locator, val text: String, val area: RectF?)

/** A page of an EPUB that is being cut. */
class Cropping(
    /** What is on the screen, because the page itself can change under the frame. */
    val page: Bitmap,
    val start: RectF,
    /** What the person was selecting or has circled, if there is text. */
    val selected: BookSelection?,
)

/** Where a link of a note goes. */
class Visit(val place: String, val area: RectF?)

/**
 * Selects the words that are at some points of the page, and the ones between them. Languages without spaces
 * aren't completed to whole words, which would be whole sentences. Returns whether there are any.
 */
private const val SELECT_AT = """(function(points, reach) {
    const found = [];
    for (const [x, y] of points) {
        const caret = document.caretRangeFromPoint(x, y);
        if (!caret || caret.startContainer.nodeType !== Node.TEXT_NODE) continue;
        const text = caret.startContainer;
        const letter = document.createRange();
        const start = Math.max(Math.min(caret.startOffset, text.length - 1), 0);
        letter.setStart(text, start);
        letter.setEnd(text, Math.min(start + 1, text.length));
        const box = letter.getBoundingClientRect();
        const space = box.height * reach;
        if (y < box.top - space || y > box.bottom + space || reach === 0 && (x < box.left - box.height || x > box.right + box.height)) continue;
        found.push(caret);
    }
    if (found.length === 0) return false;
    found.sort((one, other) => one.compareBoundaryPoints(Range.START_TO_START, other));
    const first = found[0], last = found[found.length - 1];
    const isLetter = (text, index) => {
        const letter = text.data[index];
        return letter !== undefined && /[\p{L}\p{N}\p{M}]/u.test(letter) && !/[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\p{Script=Thai}]/u.test(letter);
    };
    let start = first.startOffset, end = last.startOffset;
    while (isLetter(first.startContainer, start - 1)) start--;
    while (isLetter(last.startContainer, end)) end++;
    // The caret can be at the space before the word
    while (/\s/.test(first.startContainer.data[start] ?? '')) start++;
    const range = document.createRange();
    range.setStart(first.startContainer, start);
    range.setEnd(last.startContainer, end);
    if (range.toString().trim() === '') return false;
    const selection = getSelection();
    selection.removeAllRanges();
    selection.addRange(range);
    return true;
})"""

/** The sides of the picture that is at a point of the page, or null. */
private const val PICTURE_AT = """(function(x, y) {
    const picture = document.elementFromPoint(x, y)?.closest('img, svg, math, picture, figure, table, canvas');
    if (!picture) return null;
    const box = picture.getBoundingClientRect();
    return [box.left, box.top, box.right, box.bottom];
})"""

/** An entry of the table of contents. */
class Chapter(val link: Link, val depth: Int)

@OptIn(ExperimentalReadiumApi::class)
class ReaderViewModel(
    private val application: Application,
    private val id: String,
    /** Where to open it, if it's from a link of a note. */
    visit: Visit? = null,
) : ViewModel() {
    val store = BookStore.of(application)
    val settings = Settings.of(application)
    val book get() = store[id]

    /** Only of an EPUB. */
    var publication by mutableStateOf<Publication?>(null)
        private set
    var hasFailed by mutableStateOf(false)
        private set

    /** It shows the pages. Null until it's on the screen. */
    var navigator: EpubNavigatorFragment?
        get() = shownNavigator
        set(value) {
            shownNavigator = value
            settle()
        }
    private var shownNavigator by mutableStateOf<EpubNavigatorFragment?>(null)

    /** Until then, the person hasn't turned any page, and it's only the navigator that finds the place. */
    private var settlesAt = 0L
    private var settled: Locator? = null

    /** The page of a PDF where the person was on another device. */
    var pageToShow by mutableStateOf<Int?>(null)

    /** Every part of the book, which don't depend on the size of the text. */
    var positions by mutableStateOf(emptyList<Locator>())
        private set
    var place by mutableStateOf<Locator?>(null)
        private set
    var selection by mutableStateOf<BookSelection?>(null)
        private set

    /** What there is about it is on the screen. */
    var openAnnotation by mutableStateOf<String?>(null)

    /** Its handwritten note is on the screen. */
    var openDrawing by mutableStateOf<String?>(null)
    var wordToLookUp by mutableStateOf<String?>(null)

    var results by mutableStateOf<List<Locator>?>(null)
        private set
    var isSearching by mutableStateOf(false)
        private set
    private var searching: Job? = null

    /** The one of the search that is on the page. */
    var shownResult by mutableStateOf<Locator?>(null)
        private set
    private var saving: Job? = null

    /** Before opening it this time. */
    private var wasFinished = true
    private var turned = 0

    /** The person is only looking at this place, so where they were reading stays the same. Null if they go on from there. */
    var visit by mutableStateOf(visit)
        private set

    /** The frame to cut something out is on the screen. */
    var cropping by mutableStateOf<Cropping?>(null)

    /** Nothing can be over the page for a moment, because it's about to be cut. */
    var isCapturing by mutableStateOf(false)

    /** A picture to ask the reading assistant about, and its text if it has any. */
    var askedPicture by mutableStateOf<Pair<ByteArray, BookSelection?>?>(null)

    /** What was cut out of a page, until the person chooses where it goes. */
    var cutting by mutableStateOf<Cutting?>(null)

    /** Something that was just highlighted and where it is, to choose another color. */
    var recoloring by mutableStateOf<Pair<String, RectF?>?>(null)

    /** The selection is for the app, so the person doesn't see what to do with it. */
    private var isLooking = false

    /** What the person asks the reading assistant about. */
    var askedAbout by mutableStateOf<BookSelection?>(null)

    val speaker = BookSpeaker.of(application)
    val voices = Voices.of(application)

    /** This book is being read aloud, or it's paused. */
    val isSpoken get() = speaker.bookId == id

    /** The pages turn with the voice, until the person goes somewhere else. */
    private var isFollowing = true

    val language get() = publication?.metadata?.language?.code?.substringBefore('-')

    val chapters by lazy {
        fun flatten(links: List<Link>, depth: Int): List<Chapter> =
            links.flatMap { listOf(Chapter(it, depth)) + flatten(it.children, depth + 1) }
        flatten(publication?.tableOfContents.orEmpty(), 0)
    }

    init {
        store.setOpen(id, true)
        viewModelScope.launch {
            snapshotFlow { store.arrivals[id] }.collect { if (it != null) arrived(it) }
        }
        viewModelScope.launch {
            snapshotFlow { speaker.place.takeIf { isSpoken } }.collect { if (it != null) spoke(it) }
        }
        viewModelScope.launch {
            store.load()
            val book = book
            if (book == null) {
                hasFailed = true
                return@launch
            }
            Tips.used(settings)
            wasFinished = book.isFinished
            store.update(id) { it.copy(openedAt = System.currentTimeMillis()) }
            if (book.type == BookType.Pdf) return@launch
            try {
                val opened = withContext(Dispatchers.Default) {
                    Publications.of(application).open(store.file(book)).also { positions = it.positions() }
                }
                val visited = visit?.place?.let(::readLocator)
                place = visited ?: readLocator(book.place)
                if (visited?.text?.highlight != null) shownResult = visited
                publication = opened
            } catch (error: IOException) {
                Log.w("Reader", "Couldn't open the book", error)
                hasFailed = true
            }
        }
    }

    /** The person closes the book. */
    fun leave() {
        savePlace()
        if (!wasFinished && book?.isFinished == true) Tips.finished(settings)
    }

    override fun onCleared() {
        savePlace()
        store.setOpen(id, false)
        publication?.close()
    }

    // Pages

    /** Nothing is over the pages. */
    val canTurn get() = navigator != null && !isCapturing && cropping == null && cutting == null && askedPicture == null && openDrawing == null && openAnnotation == null && wordToLookUp == null && askedAbout == null

    fun turn(isForward: Boolean) {
        val isEink = settings.isEink
        val navigator = navigator ?: return
        isFollowing = false
        settlesAt = 0
        val hasTurned = if (isForward) navigator.goForward(animated = !isEink) else navigator.goBackward(animated = !isEink)
        if (hasTurned) pageTurned()
    }

    fun pageTurned() {
        clearSelection()
        recoloring = null
        shownResult = null
        if (!settings.isEink || settings.pagesUntilClean <= 0) return
        turned++
        if (turned < settings.pagesUntilClean) return
        turned = 0
        viewModelScope.launch {
            // Once the page is there
            delay(300)
            Eink.refresh(application)
        }
    }

    private fun settle() {
        settled = place
        settlesAt = SystemClock.elapsedRealtime() + SETTLE_TIME
    }

    /** The person has read on another device while the book was open here. */
    private fun arrived(there: String) {
        store.arrivals -= id
        // The voice is what they're following
        if (!isSpoken && visit == null) show(there)
    }

    private fun show(saved: String) {
        if (book?.type == BookType.Pdf) {
            pageToShow = saved.toIntOrNull()
            return
        }
        val locator = readLocator(saved) ?: return
        // The previous place would be saved after this one
        saving?.cancel()
        place = locator
        settle()
        navigator?.go(locator, animated = false)
    }

    /** The place after this one where the person got to on another device. */
    val further get() = store.further[id].takeIf { !isSpoken && visit == null }

    fun forgetFurther() {
        store.further -= id
    }

    fun goFurther() {
        val further = further ?: return
        forgetFurther()
        store.update(id) { it.copy(place = further.place, progress = further.progress) }
        show(further.place)
    }

    /** The navigator is in another place. */
    fun moved(to: Locator) {
        place = to
        if (SystemClock.elapsedRealtime() < settlesAt) settled = to
        saving?.cancel()
        saving = viewModelScope.launch {
            delay(SAVE_DELAY)
            savePlace()
        }
    }

    /** The last page of the book is on the screen. */
    private val isLastPage get() = place?.let { it.href == lastPage?.href && isSamePlace(it, lastPage!!) } == true
    private var lastPage by mutableStateOf<Locator?>(null)

    fun showedPage(index: Int, count: Int, place: Locator) {
        if (index >= count - 1 && place.href == publication?.readingOrder?.lastOrNull()?.url()) lastPage = place
    }

    /** Where each file of the book starts, from 0 to 1. The last one is the end. */
    private val starts by lazy {
        val first = positions.distinctBy { it.href }
        first.map { it.href } to first.map { (it.locations.totalProgression ?: 0.0).toFloat() } + 1f
    }

    /** From 0 to 1, in the whole book. Readium only knows it for every few pages. */
    fun progressOf(place: Locator): Float {
        val (files, starts) = starts
        val file = files.indexOf(place.href)
        if (file < 0) return (place.locations.totalProgression ?: 0.0).toFloat()
        val part = (place.locations.progression ?: 0.0).toFloat()
        return starts[file] + part * (starts[file + 1] - starts[file])
    }

    val progress get() = if (isLastPage) 1f else place?.let(::progressOf) ?: 0f

    fun savePlace() {
        if (visit != null) return
        val place = place ?: return
        val progress = this.progress
        store.update(id, hasMoved = place != settled) {
            it.copy(
                place = place.toJSON().toString(), chapter = place.title.orEmpty(), progress = progress,
                isFinished = it.isFinished || progress >= FINISHED,
            )
        }
    }

    /** The page of a PDF. */
    fun showedPage(page: Int, count: Int) {
        shownPage = page to count
        if (visit != null) return
        store.update(id) {
            val progress = if (count > 1) page / (count - 1f) else 0f
            it.copy(place = "$page", progress = progress, isFinished = it.isFinished || count > 1 && progress >= FINISHED)
        }
    }

    private var shownPage: Pair<Int, Int>? = null

    /** The person reads on from the place of a link. */
    fun stayHere() {
        visit = null
        shownResult = null
        settled = null
        shownPage?.let { (page, count) -> showedPage(page, count) }
        savePlace()
    }

    fun go(to: Locator) {
        isFollowing = false
        settlesAt = 0
        navigator?.go(to, animated = false)
    }

    fun go(chapter: Chapter) {
        isFollowing = false
        settlesAt = 0
        navigator?.go(chapter.link, animated = false)
    }

    // Reading aloud

    /** From the first text that starts on this page. */
    fun listenFromHere() {
        val navigator = navigator ?: return
        viewModelScope.launch {
            val place = place
            // It knows which element it is, but not how far it is in the book
            val first = navigator.firstVisibleElementLocator()?.takeIf { it.href == place?.href }
                ?.copyWithLocations(progression = place?.locations?.progression)
            isFollowing = true
            speaker.play(id, first ?: place)
        }
    }

    /** Reads aloud from the sentence where the selection starts. */
    fun listenFrom(selected: BookSelection) {
        clearSelection()
        isFollowing = true
        speaker.play(id, selected.place)
    }

    /** Goes to where the voice is. */
    private fun follow() {
        isFollowing = true
        speaker.place?.let(::show)
    }

    fun skip(isForward: Boolean) {
        follow()
        speaker.skip(isForward)
    }

    fun playOrPause() {
        if (speaker.isPlaying) return speaker.pause()
        follow()
        speaker.resume()
    }

    /** The voice has got to a sentence. It can also happen while the screen is off. */
    fun spoke(to: Locator) {
        if (isFollowing) return show(to)
        // The person may have come back to the page of the voice
        viewModelScope.launch {
            delay(MARK_DELAY)
            if (speaker.place == to && navigator?.evaluateJavascript(SHOWS_VOICE) == "true") isFollowing = true
        }
    }

    private fun show(spoken: Locator) {
        place = spoken.copy(title = speaker.chapter)
        navigator?.go(spoken, animated = false)
    }

    /** The one to read it aloud with. There may not be a voice for it. */
    val spokenLanguage
        get() = book?.spokenLanguage?.ifEmpty { null } ?: voiceLanguage(language) ?: currentLanguage(application.resources).substringBefore('-')

    val hasVoice get() = voices.voiceOf(spokenLanguage) != null

    fun chooseSpokenLanguage(language: String) {
        store.update(id) { it.copy(spokenLanguage = language) }
        if (!isSpoken) return
        if (voices.voiceOf(spokenLanguage) != null) speaker.languageChanged() else speaker.stop()
    }

    fun go(progress: Float) {
        val (files, starts) = starts
        val file = files.indices.lastOrNull { starts[it] <= progress } ?: return
        val length = (starts[file + 1] - starts[file]).takeIf { it > 0 } ?: 1f
        // The end is the last page, and not what comes after it
        val part = ((progress - starts[file]) / length).coerceIn(0f, 0.999f).toDouble()
        val start = positions.find { it.href == files[file] } ?: return
        go(start.copyWithLocations(progression = part, position = null, totalProgression = null))
    }

    // Bookmarks

    /** The ones that are where the person is. */
    val currentBookmarks: List<Bookmark>
        get() {
            val place = place ?: return emptyList()
            return book?.bookmarks.orEmpty().filter { bookmark ->
                val saved = readLocator(bookmark.place) ?: return@filter false
                saved.href == place.href && isSamePlace(saved, place)
            }
        }

    private fun isSamePlace(one: Locator, other: Locator) =
        abs((one.locations.progression ?: 0.0) - (other.locations.progression ?: 0.0)) < 0.0005

    fun toggleBookmark() {
        val place = place ?: return
        val current = currentBookmarks
        store.update(id) {
            val bookmark = Bookmark(place.toJSON().toString(), place.title.orEmpty(), progressOf(place))
            it.copy(
                bookmarks = if (current.isEmpty()) (it.bookmarks + bookmark).sortedBy { it.progress } else it.bookmarks - current.toSet(),
            )
        }
    }

    fun delete(bookmark: Bookmark) = store.update(id) { it.copy(bookmarks = it.bookmarks - bookmark) }

    // Highlights

    /** The person is selecting something. */
    fun selectionChanged() {
        if (isLooking) return
        viewModelScope.launch {
            val selected = navigator?.currentSelection() ?: return@launch
            if (isLooking) return@launch
            val text = selected.locator.text.highlight?.trim()
            selection = if (text.isNullOrEmpty()) null else BookSelection(selected.locator, text, selected.rect)
        }
    }

    fun selectionEnded() {
        selection = null
    }

    /** The text at some [points] of the page, which have their x and y in the pixels of its CSS. */
    private suspend fun textAt(points: List<Pair<Float, Float>>, reach: Float): BookSelection? {
        val navigator = navigator ?: return null
        isLooking = true
        try {
            val places = points.joinToString(",", "[", "]") { (x, y) -> "[$x,$y]" }
            if (navigator.evaluateJavascript("$SELECT_AT($places, $reach)") != "true") return null
            val selected = navigator.currentSelection() ?: return null
            val text = selected.locator.text.highlight?.trim()
            return if (text.isNullOrEmpty()) null else BookSelection(selected.locator, text, selected.rect)
        } finally {
            navigator.clearSelection()
            isLooking = false
        }
    }

    /** Highlights the words that the pen has gone over. [points] are in the pixels of CSS. */
    fun markAlong(points: FloatArray) {
        val y = points.filterIndexed { index, _ -> index % 2 == 1 }
        // The hand doesn't draw straight lines
        val isStraight = y.max() - y.min() < PEN_LINE
        fun end(index: Int) = points[index] to if (isStraight) y.average().toFloat() else points[index + 1]
        viewModelScope.launch {
            textAt(listOf(end(0), end(points.size - 2)), reach = 0.6f)?.let { annotate(selected = it) }
        }
    }

    /** The text in a part of the page, which is in the pixels of CSS. */
    suspend fun textInside(area: RectF): BookSelection? = textAt(
        List(SAMPLES * SAMPLES) {
            area.left + area.width() * (it % SAMPLES + 0.5f) / SAMPLES to area.top + area.height() * (it / SAMPLES + 0.5f) / SAMPLES
        },
        reach = 0f,
    )

    /** The picture at a point of the page, which is in the pixels of CSS. Null if there isn't any. */
    suspend fun pictureAt(x: Float, y: Float): RectF? {
        val sides = navigator?.evaluateJavascript("$PICTURE_AT($x, $y)") ?: return null
        return try {
            JSONArray(sides).let { RectF(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat(), it.getDouble(3).toFloat()) }
        } catch (_: JSONException) {
            null
        }
    }

    /** Cuts a part out of the page that is on the screen, in its pixels. */
    suspend fun cut(cropping: Cropping, area: Rect): Cutting? {
        val book = book ?: return null
        val place = cropping.selected?.place ?: place ?: return null
        if (!area.intersect(0, 0, cropping.page.width, cropping.page.height)) return null
        val picture = withContext(Dispatchers.Default) {
            Bitmap.createBitmap(cropping.page, area.left, area.top, area.width(), area.height()).toPng()
        }
        val link = store.linkTo(application, book, place.toJSON().toString(), progressOf(place))
        return Cutting(picture, area.width().toFloat() / cropping.page.width, link)
    }

    /** Highlights what is selected, and then offers the other colors. */
    fun highlight() {
        val area = selection?.area
        val annotation = annotate() ?: return
        if (!settings.prefersGray) recoloring = annotation.id to area
    }

    fun recolor(color: Int) {
        val (annotation, _) = recoloring ?: return
        settings.bookHighlight = color
        change(annotation) { it.copy(color = color) }
        recoloring = null
    }

    fun clearSelection() {
        if (selection != null) navigator?.clearSelection()
        selection = null
    }

    val highlightColor get() = settings.bookHighlight.takeIf { it in HIGHLIGHTER_COLORS } ?: HIGHLIGHTER_COLORS.first()

    /** Highlights what is selected. */
    fun annotate(
        color: Int = highlightColor, isUnderline: Boolean = false, note: String = "", selected: BookSelection? = selection,
    ): Annotation? {
        if (selected == null) return null
        settings.bookHighlight = color
        val place = selected.place
        val annotation = Annotation(
            UUID.randomUUID().toString(), place.toJSON().toString(), selected.text, color, isUnderline, note,
            chapter = place.title.orEmpty(), progress = progressOf(place),
        )
        store.update(id) { it.copy(annotations = (it.annotations + annotation).sortedBy { it.progress }) }
        clearSelection()
        return annotation
    }

    fun change(annotation: String, change: (Annotation) -> Annotation) = store.update(id) { book ->
        book.copy(annotations = book.annotations.map { if (it.id == annotation) change(it) else it })
    }

    fun delete(annotation: Annotation) {
        val book = book ?: return
        store.update(id) { it.copy(annotations = it.annotations.filter { it.id != annotation.id }) }
        if (!annotation.hasDrawing) return
        viewModelScope.launch {
            val drawing = store.drawing(book, annotation)
            store.notes(book).change { listOf(drawing).filter { it.exists() }.forEach { discard(it) } }
        }
    }

    /** Opens the handwritten note, or creates it. */
    fun draw(annotation: Annotation) {
        val book = book ?: return
        viewModelScope.launch {
            try {
                store.notes(book).change {
                    if (!store.drawing(book, annotation).exists()) create(annotation.id, settings.paper)
                }
                change(annotation.id) { it.copy(hasDrawing = true) }
                openDrawing = annotation.id
            } catch (error: IOException) {
                Log.w("Reader", "Couldn't create the note", error)
            }
        }
    }

    fun drawing(annotation: String): File? {
        val book = book ?: return null
        return book.annotations.find { it.id == annotation }?.let { store.drawing(book, it) }
    }

    /** What the navigator draws over the text. */
    fun decorations(annotations: List<Annotation>): List<Decoration> = annotations.mapNotNull {
        val place = readLocator(it.place) ?: return@mapNotNull null
        Decoration(it.id, place, style(it.color, it.isUnderline))
    }

    fun style(color: Int, isUnderline: Boolean): Decoration.Style {
        val tint = ColorUtils.setAlphaComponent(if (settings.prefersGray) PagePainter.grayHighlight(color) else color, 0xFF)
        return when {
            !isUnderline -> Decoration.Style.Highlight(tint)
            settings.prefersGray -> Decoration.Style.Underline(Color.BLACK)
            else -> Decoration.Style.Underline(tint)
        }
    }

    // Search

    fun search(text: String) {
        searching?.cancel()
        results = null
        if (text.isBlank()) return
        isSearching = true
        searching = viewModelScope.launch {
            val found = mutableListOf<Locator>()
            val iterator = publication?.search(text.trim())
            try {
                while (iterator != null && found.size < MOST_RESULTS) {
                    val page = iterator.next().getOrElse { null } ?: break
                    found += page.locators
                    results = found.toList()
                }
                results = found.toList()
            } finally {
                iterator?.close()
                isSearching = false
            }
        }
    }

    fun showResult(result: Locator) {
        go(result)
        shownResult = result
    }

    /** A PNG with a text, because the reading assistant works with pictures. */
    suspend fun pictureOf(text: String): ByteArray = withContext(Dispatchers.Default) {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = PICTURE_TEXT
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, PICTURE_WIDTH - 2 * PICTURE_MARGIN)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.2f).build()
        val picture = createBitmap(PICTURE_WIDTH, layout.height + 2 * PICTURE_MARGIN)
        Canvas(picture).apply {
            drawColor(Color.WHITE)
            translate(PICTURE_MARGIN.toFloat(), PICTURE_MARGIN.toFloat())
            layout.draw(this)
        }
        ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    class Factory(private val application: Application, private val id: String, private val visit: Visit?) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ReaderViewModel(application, id, visit) as T
    }
}

fun readLocator(json: String): Locator? = try {
    if (json.isEmpty()) null else Locator.fromJSON(JSONObject(json))
} catch (_: JSONException) {
    null
}
