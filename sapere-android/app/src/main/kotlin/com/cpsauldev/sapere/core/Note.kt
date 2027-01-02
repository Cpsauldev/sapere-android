package com.cpsauldev.sapere.core

import android.graphics.Path
import android.graphics.RectF
import java.io.Closeable
import org.json.JSONArray
import org.json.JSONObject

/** The width of the paper of a new note. */
private const val PAGE_WIDTH = 1000f

/** In the order that the Rust core expects. */
enum class Pen { Fountain, Ballpoint, Pencil, Highlighter, Shape, Laser }

/** A stroke ready to be painted, in page coordinates. */
class Stroke(val id: Long, val pen: Pen, val color: Int, val size: Float, val shape: Shape)

sealed interface Shape {
    class Filled(val path: Path) : Shape
    class Circle(val x: Float, val y: Float, val radius: Float) : Shape
    class Rectangle(val bounds: RectF) : Shape
}

/** Without a [color], the paper is the usual off-white. */
data class Background(val pattern: String, val lineHeight: Float, val lineThickness: Float, val color: Int?)

/** What a page looks like at some point. It doesn't change, so any thread can paint it. */
class PageContent(
    val width: Float,
    val height: Float,
    val background: Background,
    /** In drawing order. */
    val strokes: List<Stroke>,
    val images: List<NoteImage>,
    val backgroundImage: NoteImage?,
    val text: List<TextLine>,
    /** The same object as long as nothing else than the strokes changes. */
    private val rest: Any = Any(),
) {
    /** What [older] needs to look like this one, or null if it isn't enough to paint more strokes over it. */
    fun strokesAfter(older: PageContent): List<Stroke>? {
        if (rest !== older.rest || width != older.width || height != older.height || background != older.background) return null
        if (strokes.size < older.strokes.size) return null
        for (index in older.strokes.indices) if (strokes[index] !== older.strokes[index]) return null
        // The highlighter goes under the rest
        return strokes.drop(older.strokes.size).takeIf { added -> added.none { it.pen == Pen.Highlighter } }
    }

    /** It's like paper with something printed on it, so what is written there isn't inverted either. */
    val keepsColors get() = backgroundImage?.isInvertible == false

    val isBlank
        get() = strokes.isEmpty() && images.isEmpty() && backgroundImage == null &&
            text.all { line -> line.runs.all { it.text.isBlank() } }

    fun without(selection: Selection) = with(
        strokes.filterNot { it.id in selection.strokes },
        images.filterNot { it.id in selection.images },
    )

    fun only(selection: Selection) = with(
        strokes.filter { it.id in selection.strokes },
        images.filter { it.id in selection.images },
    )

    private fun with(strokes: List<Stroke>, images: List<NoteImage>) =
        PageContent(width, height, background, strokes, images, backgroundImage, text)

    fun withoutText() = PageContent(width, height, background, strokes, images, backgroundImage, emptyList())
}

/** Some strokes and images on the same page, by their ids. */
class Selection(val strokes: Set<Long>, val images: Set<Long>) {
    val isEmpty get() = strokes.isEmpty() && images.isEmpty()

    /** In the format of the core. */
    internal constructor(ids: LongArray) : this(
        ids.slice(1..ids[0].toInt()).toSet(),
        ids.drop(1 + ids[0].toInt()).toSet(),
    )

    internal fun toIds() = longArrayOf(strokes.size.toLong()) + strokes + images
}

/** The title of a page in the contents of the note. */
data class Heading(
    val page: Int,
    val title: String,
    /** It's a part of the topic before it. */
    val isPart: Boolean,
)

/** An open note. Lives in the Rust core until it is closed. Any thread can use it. */
class Note private constructor(private var handle: Long) : Closeable {
    val initialPage: Int

    /** The images that an old note has inside, which have to be saved in their own files. */
    val inlineAssetCount: Int

    /** A newer app saved the note, so saving it here could lose something. */
    val isReadOnly: Boolean

    private val strokes = HashMap<Long, Stroke>()

    /** What is on each page besides the strokes. */
    private class Content(val revision: Long, val text: String, val json: JSONObject)

    private val contents = HashMap<Int, Content>()

    init {
        val info = NativeCore.info(handle)
        initialPage = info[1].coerceIn(0, info[0] - 1).toInt()
        inlineAssetCount = info[6].toInt()
        isReadOnly = info[7] != 0L
    }

    @get:Synchronized
    val isClosed get() = handle == 0L

    /** For every page, except for the pattern of the ones that have their own. See [pagePattern]. */
    var background: Background
        get() = use { handle ->
            val info = NativeCore.info(handle)
            Background(
                pattern = NativeCore.pattern(handle),
                lineHeight = info[2].toFloat(),
                lineThickness = info[3].toFloat(),
                color = if (info[5] != 0L) info[4].toInt() else null,
            )
        }
        set(value) = use {
            val color = value.color
            NativeCore.setPaper(
                it, value.pattern, color ?: 0, color != null, value.lineHeight.toInt(), value.lineThickness.toInt(),
            )
        }

    /** Null if the first page is the cover. */
    var cover: Cover?
        get() = use { NativeCore.cover(it) }?.let(Cover::parse)
        set(value) = use { NativeCore.setCover(it, value?.toString()) }

    /** They aren't part of what can be undone. */
    var recordings: List<Recording>
        get() = use { readRecordings(JSONArray(NativeCore.recordings(it))) }
        set(value) = use { NativeCore.setRecordings(it, JSONArray(value.map(Recording::toJson)).toString()) }

    /** In the order of the pages. */
    val headings: List<Heading>
        get() {
            val json = JSONArray(use { NativeCore.headings(it) })
            return List(json.length()) {
                val heading = json.getJSONObject(it)
                Heading(heading.getInt("p"), heading.optString("n"), heading.optInt("l") > 0)
            }
        }

    /** Replaces the title that its page had. */
    fun setHeading(heading: Heading) = use {
        val json = JSONObject().put("n", heading.title).put("l", if (heading.isPart) 1 else 0)
        NativeCore.setHeading(it, heading.page, json.toString())
    }

    fun removeHeading(page: Int) = use { NativeCore.setHeading(it, page, null) }

    val pageCount get() = use { NativeCore.info(it)[0].toInt() }
    /** Without the empty pages at the end, but at least one. */
    val usedPageCount get() = 1 + ((pageCount - 1 downTo 1).firstOrNull { !page(it).isBlank } ?: 0)

    val canUndo get() = use { NativeCore.history(it) and 1 != 0 }
    val canRedo get() = use { NativeCore.history(it) and 2 != 0 }

    fun pageWidth(page: Int) = use { NativeCore.pageSize(it, page)[0] }
    fun pageHeight(page: Int) = use { NativeCore.pageSize(it, page)[1] }

    fun page(page: Int): PageContent = use { handle ->
        val (width, height) = NativeCore.pageSize(handle, page)
        val content = content(page)
        val images = content.optJSONArray("i")
        PageContent(
            width,
            height,
            pagePattern(page)?.let { background.copy(pattern = it) } ?: background,
            strokes(page),
            List(images?.length() ?: 0) { NoteImage(images!!.getJSONObject(it)) },
            content.optJSONObject("b")?.let(::NoteImage),
            content.optJSONArray("q")?.let(::readText).orEmpty(),
            rest = content,
        )
    }

    /** The same as in its [PageContent]. */
    fun keepsColors(page: Int) = use { content(page).optJSONObject("b")?.let { !NoteImage(it).isInvertible } ?: false }

    /** Goes up with each change to what is on a page. */
    fun revision(page: Int) = use { NativeCore.revision(it, page) }

    private fun content(page: Int): JSONObject = use { handle ->
        val revision = NativeCore.revision(handle, page)
        val known = contents[page]
        if (known?.revision == revision) {
            known.json
        } else {
            val text = NativeCore.content(handle, page)
            val json = if (known?.text == text) known.json else JSONObject(text)
            contents[page] = Content(revision, text, json)
            json
        }
    }

    /** The strokes on a page in drawing order. */
    fun strokes(page: Int): List<Stroke> = use { handle ->
        NativeCore.strokeIds(handle, page).mapIndexed { index, id ->
            strokes.getOrPut(id) {
                readStroke(id, NativeCore.stroke(handle, page, index), NativeCore.strokeColor(handle, page, index))
            }
        }
    }

    fun inlineAsset(index: Int): ByteArray = use { NativeCore.inlineAsset(it, index) }

    /** With [straighten], a stroke that looks like a line becomes one. */
    fun add(page: Int, pen: Pen, color: Int, size: Float, points: FloatArray, straighten: Boolean = false) =
        use { NativeCore.addStroke(it, page, pen.ordinal, color, size, points, straighten) }

    /** Returns whether there was something to erase. Call [finishErasing] at the end. */
    fun erase(page: Int, x: Float, y: Float, reach: Float) = use { NativeCore.erase(it, page, x, y, reach) }

    fun finishErasing() = use { NativeCore.finishErasing(it) }

    /** Returns the page that changed, or null. It's [currentPage] if all of them did. */
    fun undo(currentPage: Int) = use { handle -> NativeCore.undo(handle, currentPage).takeIf { it >= 0 } }

    /** Returns the page that changed, or null. It's [currentPage] if all of them did. */
    fun redo(currentPage: Int) = use { handle -> NativeCore.redo(handle, currentPage).takeIf { it >= 0 } }

    /** What is inside a line around it, which has the x and y of each point. */
    fun select(page: Int, lasso: FloatArray) = use { Selection(NativeCore.select(it, page, lasso)) }

    /** The topmost stroke or image. */
    fun selectAt(page: Int, x: Float, y: Float, reach: Float) =
        use { Selection(NativeCore.selectAt(it, page, x, y, reach)) }

    fun bounds(page: Int, selection: Selection): RectF? = use {
        val sides = NativeCore.selectionBounds(it, page, selection.toIds())
        if (sides.isEmpty()) null else RectF(sides[0], sides[1], sides[2], sides[3])
    }

    /** Resizes the selection from the corner of the page and then moves it. Returns it as it is now. */
    fun transform(page: Int, selection: Selection, toPage: Int, scale: Float, x: Float, y: Float) =
        use { Selection(NativeCore.transform(it, page, selection.toIds(), toPage, scale, x, y)) }

    fun delete(page: Int, selection: Selection) = use { NativeCore.deleteSelection(it, page, selection.toIds()) }

    /** Returns the selection as it is now. */
    fun recolor(page: Int, selection: Selection, color: Int) =
        use { Selection(NativeCore.recolor(it, page, selection.toIds(), color)) }

    /** For [paste], in this note or in another one. */
    fun copy(page: Int, selection: Selection): ByteArray = use { NativeCore.copy(it, page, selection.toIds()) }

    /** [assets] has the new number of each image file. The ones that aren't there keep theirs. */
    fun paste(page: Int, copy: ByteArray, x: Float, y: Float, assets: Map<Int, Int> = emptyMap()) = use {
        val pairs = assets.flatMap { (old, new) -> listOf(old.toLong(), new.toLong()) }
        Selection(NativeCore.paste(it, page, copy, x, y, pairs.toLongArray()))
    }

    /** Adds an image that is in the file number [asset]. */
    fun addImage(
        page: Int, asset: Int, extension: String, width: Float, height: Float, bounds: RectF, link: BookLink? = null,
    ) = use {
        val image = JSONObject()
            .put("id", 0).put("e", extension).put("i", page).put("v", true).put("f", 1)
            .put("x", bounds.left.toDouble()).put("y", bounds.top.toDouble())
            .put("w", bounds.width().toDouble()).put("h", bounds.height().toDouble())
            .put("nw", width.toDouble()).put("nh", height.toDouble()).put("a", asset)
            .putOpt("bl", link?.toJson())
        Selection(NativeCore.addImage(it, page, image.toString()))
    }

    fun setInvertible(page: Int, image: Long, isInvertible: Boolean) =
        use { NativeCore.setInvertible(it, page, image, isInvertible) }

    /** The previous background becomes an image. With null, there isn't a new one. */
    fun hasBackgroundImage(page: Int) = content(page).optJSONObject("b") != null
    fun setBackgroundImage(page: Int, image: Long?) = use { NativeCore.setBackgroundImage(it, page, image ?: -1) }

    /** The numbers of the files of the images on the pages and of the recordings. */
    fun usedAssets(): List<Int> = use { handle -> NativeCore.usedAssets(handle).map { it.toInt() } }

    /** The typed text of a page as Quill operations. */
    fun text(page: Int): JSONArray? = content(page).optJSONArray("q")

    /** With [isSameEdit], it's undone together with the previous change. */
    fun setText(page: Int, text: JSONArray, isSameEdit: Boolean) =
        use { NativeCore.setText(it, page, text.toString(), isSameEdit) }

    /** What the reading assistant wrote in the margin. */
    fun marginNotes(page: Int): List<MarginNote> = readMarginNotes(content(page).optJSONArray("mn"))

    fun addMarginNote(page: Int, note: MarginNote) = use {
        val notes = JSONArray(content(page).optJSONArray("mn")?.toString() ?: "[]")
        NativeCore.setMarginNotes(it, page, notes.put(note.toJson()).toString())
    }

    fun deleteMarginNote(page: Int, note: MarginNote) = use {
        val notes = JSONArray(content(page).optJSONArray("mn")?.toString() ?: "[]")
        for (index in 0 until notes.length()) {
            if (MarginNote.read(notes.getJSONObject(index)) != note) continue
            notes.remove(index)
            break
        }
        NativeCore.setMarginNotes(it, page, notes.toString())
    }

    /**
     * Makes the paper taller, to at least [ratio] times its width. Documents keep their
     * shape, and templates have the one of a usual sheet. It isn't a change to undo, and is only kept if the note is saved.
     */
    fun fillHeight(ratio: Float) = use { NativeCore.fillHeight(it, ratio) }

    /**
     * Gives the paper the shape of a screen that is [ratio] times as tall as it's wide, with
     * space for everything on it. Like [fillHeight], but it can also become wider or smaller.
     */
    fun fitScreen(ratio: Float, fonts: NoteFonts) {
        val style = NoteTextStyle(background.lineHeight, fonts, invert = false)
        val texts = (0..<pageCount).mapNotNull(::text)
        val textHeight = texts.maxOfOrNull { style.height(readText(it), PAGE_WIDTH) } ?: 0f
        use { NativeCore.fitScreen(it, ratio, textHeight) }
    }

    /** Null if the page is like the rest of the note. */
    fun pagePattern(page: Int): String? = content(page).opt("pattern") as? String

    fun setPagePattern(page: Int, pattern: String?) = use { NativeCore.setPagePattern(it, page, pattern) }

    /** With [isSameEdit], it's undone together with the previous change. */
    fun insertPage(page: Int, isSameEdit: Boolean = false) = use { NativeCore.insertPage(it, page, isSameEdit) }
    fun duplicatePage(page: Int) = use { NativeCore.duplicatePage(it, page) }
    fun deletePage(page: Int) = use { NativeCore.deletePage(it, page) }
    fun clearPage(page: Int) = use { NativeCore.clearPage(it, page) }
    fun movePage(page: Int, to: Int) = use { NativeCore.movePage(it, page, to) }

    /** [sizes] has the width and height of each page. Returns where the first one is. */
    fun insertPdf(asset: Int, sizes: FloatArray): Int = use { NativeCore.insertPdf(it, asset.toLong(), sizes) }

    fun write(currentPage: Int): ByteArray = use { NativeCore.write(it, currentPage) }

    @Synchronized
    override fun close() {
        if (handle != 0L) NativeCore.close(handle)
        handle = 0
    }

    @Synchronized
    private fun <T> use(action: (Long) -> T): T {
        check(handle != 0L) { "The note is closed" }
        return action(handle)
    }

    companion object {
        fun create() = Note(NativeCore.create())

        /** Throws an IOException if [contents] can't be read. */
        fun read(contents: ByteArray, isOldFormat: Boolean = false) = Note(NativeCore.open(contents, isOldFormat))

        /**
         * The outline of a stroke that is being drawn. [points] holds x, y, and
         * pressure for each point, with NaN for unknown pressure.
         */
        fun outline(pen: Pen, size: Float, points: FloatArray): Path =
            polygon(NativeCore.outline(pen.ordinal, size, points), 0)

        /** What a stroke of the shape pen would become now. */
        fun shape(size: Float, points: FloatArray): Shape = readStroke(0, NativeCore.shape(size, points), 0).shape
    }
}

private const val OUTLINE_START = 7

private fun readStroke(id: Long, data: FloatArray, color: Int): Stroke {
    val (a, b, c, d) = data.slice(3 until OUTLINE_START)
    val shape = when (data[1].toInt()) {
        1 -> Shape.Circle(a, b, c)
        2 -> Shape.Rectangle(RectF(a, b, a + c, b + d))
        else -> Shape.Filled(smoothPolygon(data, OUTLINE_START))
    }
    return Stroke(id, Pen.entries[data[0].toInt()], color, data[2], shape)
}

private fun polygon(points: FloatArray, start: Int) = Path().apply {
    if (points.size <= start) return@apply
    moveTo(points[start], points[start + 1])
    for (i in start + 2 until points.size step 2) lineTo(points[i], points[i + 1])
    close()
}

/** Curves through the middle of each side, like the Flutter app. */
private fun smoothPolygon(points: FloatArray, start: Int) = Path().apply {
    if (points.size <= start) return@apply
    moveTo(points[start], points[start + 1])
    for (i in start + 2 until points.size - 2 step 2) {
        val x = points[i]
        val y = points[i + 1]
        quadTo(x, y, (x + points[i + 2]) / 2, (y + points[i + 3]) / 2)
    }
    close()
}
