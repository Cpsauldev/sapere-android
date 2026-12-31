package com.cpsauldev.sapere.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.createBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cpsauldev.sapere.NoteStore
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.assetsOf
import com.cpsauldev.sapere.core.Background
import com.cpsauldev.sapere.core.Cover
import com.cpsauldev.sapere.core.Heading
import com.cpsauldev.sapere.core.MarginNote
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.NoteImage
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.core.PageText
import com.cpsauldev.sapere.core.Pen
import com.cpsauldev.sapere.core.Recording
import com.cpsauldev.sapere.core.Selection
import com.cpsauldev.sapere.core.TextLine
import com.cpsauldev.sapere.core.TextRun
import com.cpsauldev.sapere.core.measureImage
import com.cpsauldev.sapere.core.readText
import com.cpsauldev.sapere.core.writeText
import com.cpsauldev.sapere.displayName
import com.cpsauldev.sapere.readAll
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

private const val SAVE_DELAY = 1000L

/** What is typed without a longer pause is undone together. */
private const val TYPING_PAUSE = 2000L

/** Something smaller isn't a passage to read. */
private const val MIN_PASSAGE_SIDE = 20f
private const val PASSAGE_MARGIN = 8f

/** In pixels, for the reading assistant. */
private const val MAX_PASSAGE_SIDE = 1600f

private const val DUPLICATE_OFFSET = 25f

/** In the coordinates of a page. */
private const val UNDERLINE_SIZE = 2f

/** The letters don't fill their boxes. */
private const val HIGHLIGHT_HEIGHT = 1f

/** Text of a PDF, and where each of its lines is. */
class Passage(val page: Int, val text: String, val lines: List<RectF>)

/** A failure to tell the person about. */
enum class Problem {
    Open, Save, AddImage, AddPdf, Rename, Export, AddAudio, Record, PlayAudio,

    /** The person didn't let the app use it. */
    Microphone,

    /** Android doesn't let an app record when it isn't on screen. */
    RecordingStopped,
}

class EditorViewModel(
    private val store: NoteStore,
    file: File,
    private val settings: Settings,
    /** Where to start, instead of the page where the note was. */
    private val initialPage: Int? = null,
    /** The highlighter follows the text of a PDF. */
    val isBook: Boolean = false,
    /** The whiteboard is one sheet, without an empty page after it. It can have more if they were already used. */
    val isBoard: Boolean = false,
) : ViewModel() {
    /** Where the note is. */
    var file by mutableStateOf(file)
        private set

    var note by mutableStateOf<Note?>(null)
        private set

    /** The images of [note]. */
    val assets by lazy { store.assetsOf(checkNotNull(note)) { this.file } }

    var problem by mutableStateOf<Problem?>(null)

    private var toolBeforeEraser = Tool.FountainPen
    private var currentTool by mutableStateOf(settings.lastTool.takeIf { it in Tool.available(settings.isEink) } ?: Tool.FountainPen)
    var tool
        get() = currentTool
        set(value) {
            if (value == Tool.Eraser && currentTool != Tool.Eraser) toolBeforeEraser = currentTool
            // Also the one that was already there when the note opened
            for (tool in listOf(currentTool, value)) if (tool in Tool.PENS) settings.lastPen = tool
            currentTool = value
            settings.lastTool = value
            if (value != Tool.Select) selection = null
        }

    private var currentSelection by mutableStateOf<PageSelection?>(null)
    var selection
        get() = currentSelection
        private set(value) {
            currentSelection = value
            passage = null
            if (value != null && value.selection.isEmpty) findPassage(value)
        }

    var pageCount by mutableIntStateOf(0)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** Goes up with each change to the note, so that it's shown again. */
    var changes by mutableIntStateOf(0)
        private set

    /** The page on screen, which is where the note opens next time. */
    var currentPage by mutableIntStateOf(0)

    /** A page that has to be shown because something was added there. */
    var pageToShow by mutableStateOf<Int?>(null)

    /** There are no pages to turn. */
    val isOneSheet get() = isBoard && pageCount == 1

    val color get() = settings.color(tool)
    val size get() = settings.size(tool)

    var recordings by mutableStateOf(emptyList<Recording>())
        private set

    /** The contents of the note. */
    var headings by mutableStateOf(emptyList<Heading>())
        private set

    val player = AudioPlayer(store) { this.file }
    private var recorder: Recorder? = null
    private var recordingPlace: File? = null
    private var recordingPage = 0
    private var recordingDate = 0L

    /** The start of what is being recorded, in the time of [SystemClock.elapsedRealtime]. */
    var recordingSince by mutableStateOf<Long?>(null)
        private set
    val isRecording get() = recordingSince != null

    /** Saves the last audio. It needs the note to be open. */
    private var addingAudio: Job? = null
    private var isCleared = false

    private var isChanged = false
    private var hasInlineAssets = false
    private var pendingSave: Job? = null
    private var lastTyping = 0L

    init {
        store.setOpen(file, true)
        viewModelScope.launch {
            var read: Note? = null
            try {
                withContext(Dispatchers.IO) { read = store.open(file) }
                val opened = checkNotNull(read)
                currentPage = initialPage?.coerceIn(0, opened.pageCount - 1) ?: opened.initialPage
                if (isBoard) currentPage = currentPage.coerceAtMost(opened.usedPageCount - 1)
                hasInlineAssets = opened.inlineAssetCount > 0
                note = opened
                refresh()
            } catch (_: IOException) {
                problem = Problem.Open
            } finally {
                // The person may have left in the meantime
                if (note == null) read?.close()
            }
        }
    }

    /** Applies to the current pen, or to what is selected. */
    fun selectColor(color: Int) {
        if (tool == Tool.Select) {
            edit { note ->
                val selected = selection ?: return
                select(selected.page, note.recolor(selected.page, selected.selection, color))
            }
        } else {
            val opacity = if (tool == Tool.Highlighter) HIGHLIGHTER_OPACITY else 0xFF
            settings.setColor(tool, color and 0xFFFFFF or (opacity shl 24))
        }
    }

    /** Takes the eraser, or the tool that was used before it. */
    fun switchEraser() {
        tool = if (tool == Tool.Eraser) toolBeforeEraser else Tool.Eraser
    }

    // Drawing

    fun add(page: Int, points: FloatArray) {
        val pen = tool.pen ?: return
        if (isBook && tool == Tool.Highlighter && highlightText(page, points)) return
        edit { it.add(page, pen, color, size, points, settings.straightensLines) }
    }

    // Text of a PDF

    /** The one of the page on screen, which is read before it's needed. */
    private var pageText: Pair<Int, PageText?>? = null
    private var readingText: Job? = null

    fun readText(page: Int) {
        if (pageText?.first == page) return
        val content = note?.page(page) ?: return
        readingText?.cancel()
        readingText = viewModelScope.launch {
            val text = withContext(Dispatchers.Default) { assets.text(content) }
            pageText = page to text
            // The person may have been faster
            selection?.takeIf { it.page == page && it.selection.isEmpty && passage == null }?.let { findPassage(it) }
        }
    }

    private fun textOf(page: Int) = pageText?.takeIf { it.first == page }?.second

    /** The text that is selected in a PDF. */
    var passage by mutableStateOf<Passage?>(null)
        private set

    private fun findPassage(selected: PageSelection) {
        val text = textOf(selected.page)
        val range = text?.inside(selected.area)
        passage = if (text == null || range == null) null else Passage(selected.page, text.read(range), text.lines(range))
    }

    /** Marks the lines of a stroke that goes over text. Returns false if it doesn't. */
    private fun highlightText(page: Int, points: FloatArray): Boolean {
        val text = textOf(page) ?: return false
        if (points.size < 6) return false
        val end = points.size - 3
        val range = text.between(points[0], points[1], points[end], points[end + 1]) ?: return false
        mark(page, text.lines(range), Pen.Highlighter, color)
        return true
    }

    private fun mark(page: Int, lines: List<RectF>, pen: Pen, color: Int): Unit = edit { note ->
        for (line in lines) {
            val isUnderline = pen != Pen.Highlighter
            val size = if (isUnderline) UNDERLINE_SIZE else line.height() * HIGHLIGHT_HEIGHT
            val y = if (isUnderline) line.bottom + UNDERLINE_SIZE else line.centerY()
            // The ends of a stroke are round
            val inset = min(if (isUnderline) 0f else size / 2, line.width() / 2 - 1).coerceAtLeast(0f)
            val left = line.left + inset
            val right = line.right - inset
            note.add(page, pen, color, size, floatArrayOf(left, y, Float.NaN, (left + right) / 2, y, Float.NaN, right, y, Float.NaN))
        }
    }

    fun highlightPassage(color: Int) {
        val passage = passage ?: return
        mark(passage.page, passage.lines, Pen.Highlighter, color)
        selection = null
    }

    fun underlinePassage(color: Int) {
        val passage = passage ?: return
        mark(passage.page, passage.lines, Pen.Ballpoint, color)
        selection = null
    }

    fun erase(page: Int, x: Float, y: Float) {
        if (note?.erase(page, x, y, Tool.Eraser.defaultSize) == true) changed()
    }

    /** Erases the strokes inside a line, which has the x and y of each point. */
    fun eraseInside(page: Int, lasso: FloatArray) = erase(page) { it.select(page, lasso) }

    fun eraseAt(page: Int, x: Float, y: Float, reach: Float) = erase(page) { it.selectAt(page, x, y, reach) }

    /** Images stay, like with the usual eraser. */
    private fun erase(page: Int, find: (Note) -> Selection) {
        val strokes = Selection(find(note ?: return).strokes, emptySet())
        if (!strokes.isEmpty) edit { it.delete(page, strokes) }
        finishErasing()
    }

    fun finishErasing() {
        note?.finishErasing()
        if (settings.erasesOnce && tool == Tool.Eraser) tool = toolBeforeEraser
    }

    /** Returns the page that changed. */
    fun undo(): Int? = note?.undo(currentPage)?.also { restored() }

    /** Returns the page that changed. */
    fun redo(): Int? = note?.redo(currentPage)?.also { restored() }

    private fun restored() {
        selection = null
        lastTyping = 0
        changed()
    }

    // Selection

    /** Selects what is inside a line, which has the x and y of each point. */
    fun select(page: Int, lasso: FloatArray) {
        val note = note ?: return
        if (lasso.isEmpty()) {
            selection = null
            return
        }
        val selected = note.select(page, lasso)
        if (!selected.isEmpty) return select(page, selected)
        // There can be something to read in a PDF or a picture
        val x = lasso.filterIndexed { index, _ -> index % 2 == 0 }
        val y = lasso.filterIndexed { index, _ -> index % 2 == 1 }
        val area = RectF(x.min(), y.min(), x.max(), y.max())
        if (!area.intersect(0f, 0f, note.pageWidth(page), note.pageHeight(page))) return
        val isPassage = area.width() >= MIN_PASSAGE_SIDE && area.height() >= MIN_PASSAGE_SIDE
        selection = if (isPassage) PageSelection(page, selected, area) else null
    }

    fun selectAt(page: Int, x: Float, y: Float, reach: Float) {
        val found = (note ?: return).selectAt(page, x, y, reach)
        val text = textOf(page)
        val word = if (found.isEmpty) text?.wordAt(x, y) else null
        if (text == null || word == null) return select(page, found)
        val area = text.lines(word).reduce { all, line -> all.apply { union(line) } }
        selection = PageSelection(page, found, area)
    }

    /** Selects the words of a book from one place to another. Returns false if it doesn't start at a word. */
    fun selectText(page: Int, start: PointF, end: PointF): Boolean {
        val text = textOf(page) ?: return false
        val first = text.wordAt(start.x, start.y) ?: return false
        val last = text.wordAt(end.x, end.y) ?: text.between(start.x, start.y, end.x, end.y) ?: return true
        val range = min(first.first, last.first)..max(first.last, last.last)
        val lines = text.lines(range)
        if (selection?.lines == lines) return true
        val area = lines.fold(RectF(lines.first())) { all, line -> all.apply { union(line) } }
        selection = PageSelection(page, Selection(emptySet(), emptySet()), area, lines)
        passage = Passage(page, text.read(range), lines)
        return true
    }

    /** The finger does something else with the pages of a book. */
    fun leaveText() {
        if (selection?.lines?.isNotEmpty() == true) selection = null
    }

    private fun select(page: Int, selected: Selection) {
        val area = note?.bounds(page, selected)
        selection = if (area == null) null else PageSelection(page, selected, area)
    }

    // Reading assistant

    /** A PNG of what is selected, with everything that is there. */
    suspend fun selectedPicture(fonts: NoteFonts): ByteArray = withContext(Dispatchers.Default) {
        val note = checkNotNull(note)
        val selected = checkNotNull(selection)
        val area = RectF(selected.area)
        // Letters at the edges may be outside
        area.inset(-PASSAGE_MARGIN, -PASSAGE_MARGIN)
        area.intersect(0f, 0f, note.pageWidth(selected.page), note.pageHeight(selected.page))
        val scale = min(2f, MAX_PASSAGE_SIDE / maxOf(area.width(), area.height()))
        val picture = createBitmap(ceil(area.width() * scale).toInt(), ceil(area.height() * scale).toInt())
        val toPixels = Matrix().apply {
            setTranslate(-area.left, -area.top)
            postScale(scale, scale)
        }
        PagePainter(assets, fonts, invert = false).paint(Canvas(picture), note.page(selected.page), toPixels)
        ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    fun addMarginNote(page: Int, marginNote: MarginNote): Unit = edit { it.addMarginNote(page, marginNote) }
    fun deleteMarginNote(page: Int, marginNote: MarginNote): Unit = edit { it.deleteMarginNote(page, marginNote) }

    /** The image that is selected, if there isn't anything else. */
    fun selectedImage(): NoteImage? {
        val selected = selection ?: return null
        val image = selected.selection.images.singleOrNull()?.takeIf { selected.selection.strokes.isEmpty() }
        return note?.page(selected.page)?.images?.find { it.id == image }
    }

    fun transform(toPage: Int, scale: Float, x: Float, y: Float): Unit = edit { note ->
        val selected = selection ?: return
        select(toPage, note.transform(selected.page, selected.selection, toPage, scale, x, y))
    }

    fun unselect() {
        selection = null
    }

    fun deleteSelection(): Unit = edit { note ->
        val selected = selection?.takeUnless { it.selection.isEmpty } ?: return
        note.delete(selected.page, selected.selection)
        selection = null
    }

    fun duplicateSelection(): Unit = edit { note ->
        val selected = selection?.takeUnless { it.selection.isEmpty } ?: return
        val copy = note.copy(selected.page, selected.selection)
        select(selected.page, note.paste(selected.page, copy, DUPLICATE_OFFSET, DUPLICATE_OFFSET))
    }

    fun copySelection(context: Context, isCut: Boolean) {
        val note = note ?: return
        val selected = selection ?: return
        val bounds = note.bounds(selected.page, selected.selection) ?: return
        val content = note.copy(selected.page, selected.selection)
        val images = note.page(selected.page).images.filter { it.id in selected.selection.images }
        val assets = images.map { it.asset }.distinct().mapNotNull { asset ->
            assets.contents(asset)?.let { asset to it }
        }
        NoteClipboard.copy(context, content, assets.toMap(), bounds, isCut)
        if (isCut) deleteSelection()
    }

    fun paste(context: Context) {
        val note = note ?: return
        val page = currentPage
        val copied = NoteClipboard.current(context)
        if (copied == null) return pasteFromOtherApps(context, page)
        viewModelScope.launch {
            val assets = trying(Problem.AddImage) {
                copied.assets.mapValues { (_, contents) -> store.addAsset(file, note, contents) }
            } ?: return@launch
            val (x, y) = copied.nextOffset(note.pageWidth(page), note.pageHeight(page))
            edit {
                tool = Tool.Select
                select(page, note.paste(page, copied.content, x, y, assets))
            }
        }
    }

    private fun pasteFromOtherApps(context: Context, page: Int) {
        val clip = NoteClipboard.fromOtherApps(context) ?: return
        val items = List(clip.itemCount, clip::getItemAt)
        val images = items.mapNotNull { it.uri }
        if (images.isNotEmpty()) return addImages(context, images)
        val text = items.mapNotNull { it.coerceToText(context) }.joinToString("\n")
        if (text.isBlank()) return
        edit { note ->
            val lines = note.text(page)?.let(::readText).orEmpty()
            val added = text.replace("\r\n", "\n").split('\n')
            note.setText(page, writeText(lines + added.map { TextLine(listOf(TextRun(it, emptyMap())), emptyMap()) }), false)
        }
    }

    // Images

    /** Adds images to the page on screen, and selects them to put them in their place. */
    fun addImages(context: Context, images: List<Uri>) {
        val note = note ?: return
        val page = currentPage
        viewModelScope.launch {
            val added = images.mapNotNull { uri ->
                trying(Problem.AddImage) {
                    val extension = extensionOf(context, uri)
                    val contents = context.contentResolver.openInputStream(uri)?.use { it.readAll() }
                        ?: throw IOException("Couldn't open the image")
                    val size = measureImage(contents, extension == ".svg") ?: throw IOException("Not an image")
                    Triple(store.addAsset(file, note, contents), extension, size)
                }
            }
            if (added.isEmpty()) return@launch
            edit {
                val pageWidth = note.pageWidth(page)
                val pageHeight = note.pageHeight(page)
                val ids = added.flatMapIndexed { index, (asset, extension, size) ->
                    val (width, height) = size
                    val scale = min(1f, min(pageWidth / width, pageHeight / height) * 0.8f)
                    val left = (pageWidth - width * scale) / 2 + index * DUPLICATE_OFFSET
                    val top = (pageHeight - height * scale) / 2 + index * DUPLICATE_OFFSET
                    val bounds = RectF(left, top, left + width * scale, top + height * scale)
                    note.addImage(page, asset, extension, width, height, bounds).images
                }
                tool = Tool.Select
                select(page, Selection(emptySet(), ids.toSet()))
            }
        }
    }

    private fun extensionOf(context: Context, uri: Uri): String {
        val type = context.contentResolver.getType(uri)?.let(MimeTypeMap.getSingleton()::getExtensionFromMimeType)
        return "." + (type ?: displayName(context, uri).substringAfterLast('.', "png").lowercase())
    }

    /** Adds the pages of a PDF before the blank page at the end. */
    fun addPdf(context: Context, uri: Uri) {
        val note = note ?: return
        viewModelScope.launch {
            val (asset, sizes) = trying(Problem.AddPdf) {
                context.contentResolver.openInputStream(uri)?.use { store.addPdf(file, note, it) }
                    ?: throw IOException("Couldn't open the PDF")
            } ?: return@launch
            edit { pageToShow = note.insertPdf(asset, sizes) }
        }
    }

    private suspend fun <T> trying(problem: Problem, action: () -> T): T? = try {
        withContext(Dispatchers.IO) { action() }
    } catch (_: IOException) {
        this.problem = problem
        null
    } catch (_: SecurityException) {
        // The other app doesn't let this one read it anymore
        this.problem = problem
        null
    }

    fun setInvertible(isInvertible: Boolean): Unit = edit { note ->
        val selected = selection ?: return
        note.setInvertible(selected.page, selectedImage()?.id ?: return, isInvertible)
    }

    /** Makes the selected image the background of its page. */
    fun useAsBackground(): Unit = edit { note ->
        val selected = selection ?: return
        note.setBackgroundImage(selected.page, selectedImage()?.id ?: return)
        selection = null
    }

    /** Makes the background of a page an image that can be moved. */
    fun removeBackground(page: Int): Unit = edit { it.setBackgroundImage(page, null) }

    // Audio

    /** Records until [finishRecording], and links it to the page on screen. */
    fun startRecording(context: Context) {
        val note = note?.takeUnless { it.isReadOnly } ?: return
        if (isRecording || addingAudio?.isActive == true) return
        player.stop()
        val audio = recordingFile(context.cacheDir)
        val recorder = Recorder.create(context.applicationContext)
        try {
            audio.delete()
            recorder.start(audio)
        } catch (_: IOException) {
            audio.delete()
            problem = Problem.Record
            return
        }
        this.recorder = recorder
        recordingSince = SystemClock.elapsedRealtime()
        recordingPage = currentPage
        recordingDate = System.currentTimeMillis()
        recordingPlace = audio
    }

    /** Saves what was recorded, if anything is being recorded. */
    fun finishRecording() {
        val recorder = recorder ?: return
        this.recorder = null
        recordingSince = null
        val audio = checkNotNull(recordingPlace)
        if (recorder.stop()) {
            addAudio("", recordingPage, recordingDate, audio::inputStream, onEnd = audio::delete)
        } else {
            audio.delete()
            problem = Problem.Record
        }
    }

    /** Links an audio file to the page on screen. */
    fun addAudio(context: Context, uri: Uri) {
        val name = displayName(context, uri).substringBeforeLast('.')
        addAudio(name, currentPage, System.currentTimeMillis(), {
            context.contentResolver.openInputStream(uri) ?: throw IOException("Couldn't open the audio")
        })
    }

    private fun addAudio(name: String, page: Int, date: Long, open: () -> InputStream, onEnd: () -> Unit = {}) {
        val note = note ?: return
        addingAudio = inOrder {
            val added = trying(Problem.AddAudio) { open().use { store.addAudio(file, note, it) } }
            onEnd()
            val (asset, duration) = added ?: return@inOrder
            edit { it.recordings += Recording(asset, name, duration, date, page.coerceAtMost(it.pageCount - 1)) }
            save()
        }
    }

    /** Stops recording, and calls [onReady] when the note can be closed. */
    fun leave(onReady: () -> Unit) {
        finishRecording()
        val adding = addingAudio?.takeIf { it.isActive } ?: return onReady()
        inOrder {
            adding.join()
            // The person may have opened another note in the meantime
            if (!isCleared) onReady()
        }
    }

    fun play(recording: Recording) {
        viewModelScope.launch {
            try {
                player.play(recording)
            } catch (_: IOException) {
                problem = Problem.PlayAudio
            }
        }
    }

    fun renameRecording(recording: Recording, name: String): Unit = edit { note ->
        note.recordings = note.recordings.map { if (it.asset == recording.asset) it.copy(name = name) else it }
    }

    fun deleteRecording(recording: Recording) {
        if (player.asset == recording.asset) player.stop()
        edit { note -> note.recordings = note.recordings.filter { it.asset != recording.asset } }
        val saved = save() ?: return
        inOrder {
            saved.join()
            // The note that is saved could still need it
            if (!isChanged) trying(Problem.Save) { store.deleteAsset(file, recording.asset) }
        }
    }

    // Typed text

    fun setText(page: Int, text: JSONArray): Unit = edit { note ->
        val now = System.currentTimeMillis()
        note.setText(page, text, isSameEdit = now - lastTyping < TYPING_PAUSE)
        lastTyping = now
    }

    // Contents

    fun setHeading(heading: Heading): Unit = edit { it.setHeading(heading) }
    fun removeHeading(page: Int): Unit = edit { it.removeHeading(page) }

    // Pages

    fun insertPage(page: Int): Unit = edit {
        it.insertPage(page)
        pageToShow = page
    }

    fun duplicatePage(page: Int): Unit = edit { it.duplicatePage(page) }
    fun deletePage(page: Int): Unit = edit { it.deletePage(page) }
    fun clearPage(page: Int): Unit = edit { it.clearPage(page) }
    fun movePage(page: Int, to: Int): Unit = edit { it.movePage(page, to) }

    fun setPaper(paper: Background): Unit = edit {
        it.background = paper
        settings.paper = paper
    }

    /** With null, the page is like the rest of the note. */
    fun setPagePattern(page: Int, pattern: String?): Unit = edit { it.setPagePattern(page, pattern) }

    fun setCover(cover: Cover?, photo: ByteArray?) {
        val note = note ?: return
        viewModelScope.launch {
            val saved = if (photo == null) null else trying(Problem.AddImage) { store.addAsset(file, note, photo) } ?: return@launch
            edit { it.cover = if (saved == null) cover else cover?.copy(photo = saved) }
        }
    }

    /** Makes a change to the note. */
    private inline fun edit(change: (Note) -> Unit) {
        val note = note?.takeUnless { it.isReadOnly } ?: return
        val typing = lastTyping
        change(note)
        // Typing continues only if nothing else happened
        if (lastTyping == typing) lastTyping = 0
        val selected = selection
        if (selected != null && selected.page >= note.pageCount) selection = null
        changed()
    }

    private fun changed() {
        changes++
        isChanged = true
        refresh()
        pendingSave?.cancel()
        pendingSave = viewModelScope.launch {
            delay(SAVE_DELAY)
            save()
        }
    }

    private fun refresh() {
        val note = note ?: return
        pageCount = if (isBoard) maxOf(note.usedPageCount, currentPage + 1) else note.pageCount
        canUndo = note.canUndo
        canRedo = note.canRedo
        recordings = note.recordings
        headings = note.headings
    }

    /** Saves in the background, also after the editor closes. */
    fun save(): Job? {
        val note = note ?: return null
        if (!isChanged) return null
        isChanged = false
        val contents = try {
            if (hasInlineAssets) store.saveInlineAssets(file, note)
            hasInlineAssets = false
            note.write(currentPage)
        } catch (_: IOException) {
            problem = Problem.Save
            return null
        }
        return inOrder {
            try {
                store.change { saveNote(file, contents) }
            } catch (_: IOException) {
                isChanged = true
                problem = Problem.Save
            }
        }
    }

    override fun onCleared() {
        isCleared = true
        player.stop()
        finishRecording()
        val adding = addingAudio?.takeIf { it.isActive } ?: return close()
        inOrder {
            adding.join()
            close()
        }
    }

    private fun close() {
        save()
        // Nothing can be undone anymore
        val used = note?.takeIf { it.canUndo || it.canRedo }?.usedAssets()
        inOrder {
            store.change {
                if (used != null) deleteUnusedAssets(file, used)
                setOpen(file, false)
            }
        }
        val note = note ?: return
        assets.close()
        note.close()
    }

    fun rename(name: String): Job = inOrder {
        try {
            file = store.change {
                rename(file, name).also {
                    setOpen(file, false)
                    setOpen(it, true)
                }
            }
        } catch (_: IOException) {
            problem = Problem.Rename
        }
    }

    /**
     * Starts right away, so that the store makes the changes in the order in
     * which they're asked for. They also finish if the editor closes.
     */
    private fun inOrder(change: suspend () -> Unit): Job =
        saving.launch(start = CoroutineStart.UNDISPATCHED) { change() }

    private companion object {
        val saving = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
