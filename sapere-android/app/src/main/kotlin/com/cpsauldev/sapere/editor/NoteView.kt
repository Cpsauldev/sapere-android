package com.cpsauldev.sapere.editor

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withMatrix
import androidx.core.graphics.withSave
import com.cpsauldev.sapere.Eink
import com.cpsauldev.sapere.PenOverlay
import com.cpsauldev.sapere.ScreenMode
import com.cpsauldev.sapere.ai.icon
import com.cpsauldev.sapere.createLenovoPenOverlay
import com.cpsauldev.sapere.createPenOverlay
import com.cpsauldev.sapere.core.BookLink
import com.cpsauldev.sapere.core.MarginNote
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.NoteAssets
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.core.Pen
import com.cpsauldev.sapere.core.PenMark
import com.cpsauldev.sapere.core.PencilTexture
import com.cpsauldev.sapere.core.ReadingTask
import com.cpsauldev.sapere.core.Selection
import com.cpsauldev.sapere.core.Shape
import com.cpsauldev.sapere.core.linkBounds
import com.cpsauldev.sapere.core.penMark
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TURN_DURATION = 250L
private const val DETAIL_DELAY = 80L

/** Zooming this little is a mistake, so it goes back to the whole page. */
private const val ZOOM_SNAP = 1.05f

/** After zooming this much, a drag doesn't turn the page. */
private const val ZOOM_SLOP = 0.05f

/** For when the whole page is visible, because then two fingers usually turn it. They never keep the same distance. */
private const val ZOOM_SLOP_TURNING = 0.15f

/** How long after writing a touch can be the palm of the hand. */
private const val PALM_TIME = 3000L
private const val TAP_TIME = 300L

/** How often the shape pen shows what it has recognized. */
private const val GUESS_DELAY = 500L

/** Of the color over the text that is selected in a book. */
private const val MARKER_ALPHA = 80
private const val GUESS_OPACITY = 100

/** Waiting this near the edge with a selection turns the page. In dp. */
private const val TURN_EDGE = 32f
private const val TURN_DELAY = 700L

private const val DOUBLE_TAP_TIME = 300L

/** In dp. */
private const val DOUBLE_TAP_REACH = 48f

/** Shorter while writing, because a colon is also two taps. */
private const val DOUBLE_TAP_REACH_WRITING = 16f

/** On electronic ink, dragging this part of the width turns the page. */
private const val TURN_DISTANCE = 0.12f

/** Cleaning an electronic ink screen flashes, so it waits until the pen has been still for this long. */
private const val CLEAN_DELAY = 1500L

/** For after moving or turning the page, when the hand isn't writing. */
private const val SHORT_CLEAN_DELAY = 500L
private const val STROKES_UNTIL_CLEAN = 30

/** A window can be very narrow. */
private const val MAX_PAPER_RATIO = 2.2f

/** A board follows the window in both directions. */
private const val MAX_BOARD_RATIO = 3f

/** The one of new notes. */
private const val PAPER_RATIO = 1.4f

private const val HANDLE_RADIUS = 8f
private const val HANDLE_REACH = 24f
private const val TAP_REACH = 8f
private const val LINK_REACH = 48f

/** In the units of the page. */
private const val MIN_RESIZED_SIDE = 10f
private const val MAX_FLOATING_SIDE = 3000f

private const val ERASER_COLOR = 0xFF5F6368.toInt()

/** The strokes and images that are selected on a page. */
class PageSelection(
    val page: Int,
    /** Empty if only the page's background is there. */
    val selection: Selection,
    /** Where it is on the page. */
    val area: RectF,
    /** Around each line, if it's the text of a book. */
    val lines: List<RectF> = emptyList(),
)

/** What the pages respond to. */
data class NoteViewOptions(
    val writesWithFinger: Boolean = true,
    val swipeTurnsPages: Boolean = true,
    val tapTurnsPages: Boolean = true,
    /** The whole page is always visible. */
    val isPageFitLocked: Boolean = false,
    val isZoomLocked: Boolean = false,
    /** Only two fingers move the page. */
    val isFingerPanLocked: Boolean = false,
    /** The page moves either horizontally or vertically. */
    val isPanAxisLocked: Boolean = false,
    /** The screen is slow, so nothing is animated. */
    val isEink: Boolean = false,
    /** The paper is at least as tall as the screen. */
    val fillsScreen: Boolean = false,
    /** Strokes are plain black or white until they are finished, and then the screen is cleaned. */
    val hasFastInk: Boolean = false,
    /** The system draws what the pen writes. */
    val hasSystemInk: Boolean = false,
    /** The eraser removes what is inside a line. */
    val erasesByCircling: Boolean = false,
    /** How many pages are turned on electronic ink before cleaning the screen. */
    val pagesUntilClean: Int = 5,
    /** Tapping twice with a finger does something. */
    val hasDoubleTap: Boolean = true,
    /** Two pages are shown together on a wide screen. */
    val showsPairs: Boolean = false,
    /** Paper that is a bit taller than the screen has no margins at the sides. */
    val fitsWidth: Boolean = false,
    /** The pen marks a book instead of writing on it. */
    val readsWithPen: Boolean = false,
)

/**
 * The pages of a note, which can be turned, moved, and zoomed, and the stroke
 * that is being drawn.
 *
 * A pen always writes. A finger writes if the options say so, and otherwise
 * moves the page. Two fingers move and zoom it.
 */
@SuppressLint("ViewConstructor")
class NoteView(
    context: Context,
    val note: Note,
    assets: NoteAssets,
    private val fonts: NoteFonts,
    invert: Boolean,
    private val isGray: Boolean = false,
    /** The paper always has the shape of the screen. */
    private val isBoard: Boolean = false,
) : View(context) {
    var options = NoteViewOptions()
        set(value) {
            val fits = value.isPageFitLocked && !field.isPageFitLocked
            val previous = field
            field = value
            if (value.showsPairs != camera.allowsPairs) {
                finishTurn()
                camera.allowsPairs = value.showsPairs
                onMove()
            }
            if (value.isPageFitLocked != previous.isPageFitLocked || value.fitsWidth != previous.fitsWidth) camera.refit()
            if (fits && camera.isReady) zoomTo(MIN_ZOOM)
        }

    var tool = Tool.FountainPen
        set(value) {
            if (field != value) hideText(value == Tool.Text)
            if (field != value && value == Tool.Pencil) scope.launch(Dispatchers.Default) { PencilTexture.prepare() }
            field = value
        }
    var color = 0

    /** For what isn't part of the note, such as the line around the selection. */
    var accentColor = 0

    /** For the edge of the pages, on electronic ink. */
    var edgeColor
        get() = edge.color
        set(value) {
            edge.color = value
        }

    /** For what is over [accentColor]. */
    var onAccentColor = 0
    var size = 0f

    var onStroke: (page: Int, points: FloatArray) -> Unit = { _, _ -> }
    var onErase: (page: Int, x: Float, y: Float) -> Unit = { _, _, _ -> }
    var onFinishErasing: () -> Unit = {}

    /** A line around what to erase. It has the x and y of each point. */
    var onEraseInside: (page: Int, lasso: FloatArray) -> Unit = { _, _ -> }
    var onEraseAt: (page: Int, x: Float, y: Float, reach: Float) -> Unit = { _, _, _, _ -> }

    /** A finger tapped twice. If it writes, the first tap has left a dot. */
    var onDoubleTap: (hasLeftDot: Boolean) -> Unit = {}

    /** A line around what to select. It has the x and y of each point. */
    var onSelect: (page: Int, lasso: FloatArray) -> Unit = { _, _ -> }
    var onSelectAt: (page: Int, x: Float, y: Float, reach: Float) -> Unit = { _, _, _, _ -> }

    /**
     * A finger that doesn't write was held down at the start, and it's at the end now. Returns
     * whether there is text. Null if there is nothing to select this way.
     */
    var onHold: ((page: Int, start: PointF, end: PointF) -> Boolean)? = null

    var onOpenMarginNote: (page: Int, note: MarginNote) -> Unit = { _, _ -> }

    /** The link of a picture, which goes to a book. */
    var onOpenLink: (link: BookLink) -> Unit = {}

    /** The pen has drawn a line on a book, which has the x and y of each point. */
    var onPen: (page: Int, line: FloatArray, mark: PenMark) -> Unit = { _, _, _ -> }

    /** Where a link goes: a part of a page. */
    var shownArea: Pair<Int, RectF>? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    /** The selection was resized from the corner of the page and then moved, maybe to another page. */
    var onTransform: (toPage: Int, scale: Float, x: Float, y: Float) -> Unit = { _, _, _, _ -> }

    /** Something other than the drawing has to follow the page. */
    var onMove: () -> Unit = {}
    /** Returns whether these keys did something. */
    var onShortcut: (keyCode: Int, event: KeyEvent) -> Boolean = { _, _ -> false }
    var onPenDetected: () -> Unit = {}

    /** A finger or a pen starts touching the pages. */
    var onTouch: () -> Unit = {}
    var onPageChange: (page: Int) -> Unit = {}

    /** Other pages are shown now, which isn't so when choosing between two that already were. */
    var onTurn: () -> Unit = {}
    var onZoomChange: (zoom: Float) -> Unit = {}

    /** A finger tapped a page without writing. It's the current one now. */
    var onTapPage: () -> Unit = {}

    val camera = Camera().apply {
        jumpTo(if (isBoard) note.initialPage.coerceAtMost(note.usedPageCount - 1) else note.initialPage)
        if (!isBoard) maxFit = resources.displayMetrics.density
        // Only what was made taller for a screen. Documents are shown whole.
        fitsWidth = {
            options.fitsWidth && !options.isPageFitLocked &&
                note.pageHeight(it) > note.pageWidth(it) * PAPER_RATIO && !note.hasBackgroundImage(it)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val painter = PagePainter(assets, fonts, invert, isGray = isGray)
    private val renderer = PageRenderer(scope, note, painter, ::pagePainted)
    private val edge = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }
    private val paper = Paint()
    private val marker = Paint()
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val invertsPages = invert

    private fun invertsColors(page: Int) = invertsPages && !note.keepsColors(page)

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    // Painting

    /** A finished stroke that the pictures of its page don't have yet. */
    private class WetStroke(val page: Int, val shape: Shape, val pen: Pen, val color: Int, val size: Float, val revision: Long)

    private val wetStrokes = mutableListOf<WetStroke>()
    private var outline: Path? = null
    private var drawnPage = 0
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)

    /** What the stroke of the shape pen would become now. */
    private var shape: Shape? = null
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val laserTrails = mutableListOf<LaserTrail>()
    private var pointTimes = LongArray(256)

    /** What [papers] was when a board got its size. */
    private var fitted: Any? = null

    /** The paper of the note, and of the pages that have their own. */
    private fun papers() = note.background to (0..<note.pageCount).mapNotNull(note::pagePattern)

    /** The pages changed: how many there are, or what is on them. */
    fun update() {
        // Choosing a template gives the paper the shape of a sheet
        if (isBoard && fitted != null && fitted != papers()) resize()
        val sizes = pageSizes()
        if (sizes != camera.pages) {
            camera.pages = sizes
            wetStrokes.clear()
        }
        requestPictures()
        updateOverlay()
        invalidate()
    }

    private fun pageSizes(): List<Pair<Float, Float>> {
        // A board has no empty page to go to, but the one on screen doesn't go away while it's erased
        val count = if (isBoard) maxOf(note.usedPageCount, camera.page + 1).coerceAtMost(note.pageCount) else note.pageCount
        return List(count) { note.pageWidth(it) to note.pageHeight(it) }
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        finishTurn()
        resize()
        requestPictures()
        onMove()
    }

    /**
     * The height without the keyboard and the format of the text, which cover part of the page
     * instead of making it smaller. It has to be set before the size changes. Zero if there
     * is nothing else.
     */
    var fullHeight = 0

    private fun resize() {
        if (isBoard) fitted = papers()
        val fitHeight = maxOf(height, fullHeight).toFloat()
        camera.resize(width.toFloat(), height.toFloat(), fitHeight)
        if (options.fillsScreen && width > 0) {
            val ratio = fitHeight / width
            if (isBoard) {
                note.fitScreen(ratio.coerceIn(1 / MAX_BOARD_RATIO, MAX_BOARD_RATIO), fonts)
            } else {
                note.fillHeight(ratio.coerceAtMost(MAX_PAPER_RATIO))
            }
            camera.pages = pageSizes()
        }
    }

    /** Moves the page up or down until this part of it is visible. */
    fun reveal(top: Float, bottom: Float) {
        if (!camera.isReady) return
        val start = camera.bounds(camera.page).top
        val from = start + top * camera.scale
        val to = start + bottom * camera.scale
        val move = when {
            to > height -> height - to
            from < 0 -> -from
            else -> return
        }
        camera.pan(0f, move, turning = false)
        moved()
    }

    private fun requestPictures() {
        if (!camera.isReady) return
        // Only in detail when it's still
        val isStill = gesture !is Gesture.Pan && turn == null && scroller.isFinished
        val details = if (camera.zoom > 1.001f && isStill) {
            camera.shownPages.mapNotNull { page -> visibleArea(page)?.let { page to it } }.toMap()
        } else {
            emptyMap()
        }
        renderer.request(camera.nearbyPages, camera, details)
    }

    private val requestDetail = Runnable { requestPictures() }

    private fun moved() {
        // Electronic ink doesn't show pages that are still moving in detail
        if (options.isEink && gesture is Gesture.Pan) setMoving(true)
        invalidate()
        onMove()
        removeCallbacks(requestDetail)
        postDelayed(requestDetail, DETAIL_DELAY)
        // The number would leave a trace
        if (!isMoving) onZoomChange(camera.zoom)
        updateOverlay()
    }

    /** The part of a page on screen, or null if there is none. */
    private fun visibleArea(page: Int): RectF? {
        val area = camera.bounds(page)
        if (!area.intersect(0f, 0f, width.toFloat(), height.toFloat())) return null
        val (left, top) = onPage(page, area.left, area.top)
        val (right, bottom) = onPage(page, area.right, area.bottom)
        return RectF(left, top, right, bottom)
    }

    private fun pagePainted() {
        wetStrokes.removeAll { isShown(it.page, it.revision) }
        dropped?.let { if (isShown(it.page, it.revision)) dropped = null }
        invalidate()
    }

    /** Whether what is on screen is from this revision or later. */
    private fun isShown(page: Int, revision: Long): Boolean {
        val shown = listOfNotNull(renderer.picture(page), renderer.detail(page))
        return shown.isNotEmpty() && shown.all { it.revision >= revision && it.hidden == null }
    }

    /** Typed text is over the page while it's being edited. */
    private fun hideText(isHidden: Boolean) {
        renderer.hidden = if (isHidden) Hidden(camera.page, hasText = true) else null
        requestPictures()
    }

    override fun onDraw(canvas: Canvas) {
        if (!camera.isReady) return
        for (page in camera.nearbyPages) {
            val bounds = camera.bounds(page)
            if (!bounds.intersects(0f, 0f, width.toFloat(), height.toFloat())) continue
            // Electronic ink shows the paper like what surrounds it
            if (options.isEink) canvas.drawRect(RectF(bounds).apply { inset(-edge.strokeWidth / 2, -edge.strokeWidth / 2) }, edge)
            canvas.withSave {
                clipRect(bounds)
                val invert = invertsColors(page)
                paper.color = PagePainter.inverted(android.graphics.Color.WHITE, invert)
                drawRect(bounds, paper)
                withMatrix(camera.toScreen(page)) {
                    for (picture in listOfNotNull(renderer.picture(page), renderer.detail(page))) {
                        drawBitmap(picture.bitmap, null, picture.area, smooth)
                    }
                    for (stroke in wetStrokes) {
                        if (stroke.page != page) continue
                        val ink = PagePainter.ink(stroke.pen, shown(stroke.pen, stroke.color), stroke.size, invert, camera.scale)
                        PagePainter.paint(this, stroke.shape, stroke.size, ink)
                    }
                    if (drawnPage == page) paintCurrentStroke(this)
                    paintSelection(this, page)
                    paintMarginNotes(this, page)
                    val now = SystemClock.uptimeMillis()
                    for (trail in laserTrails) if (trail.page == page) trail.paint(this, now, ink)
                }
            }
        }
        if (camera.shownPages.count() > 1) {
            // Where the two pages meet
            val bounds = camera.bounds(camera.shownPages.last)
            canvas.drawLine(bounds.left, bounds.top, bounds.left, bounds.bottom, edge)
        }
        if (laserTrails.isNotEmpty()) {
            val now = SystemClock.uptimeMillis()
            if (gesture is Gesture.Draw) laserTrails.forEach { it.postpone(now) }
            laserTrails.removeAll { it.isGone(now) }
            postInvalidateOnAnimation()
        }
    }

    /** As it will be in the pictures of the pages. */
    private fun shown(pen: Pen?, color: Int) = when {
        !isGray -> color
        pen == Pen.Highlighter -> PagePainter.grayHighlight(color)
        else -> PagePainter.gray(color)
    }

    private fun paintCurrentStroke(canvas: Canvas) {
        val pen = tool.pen
        if (gesture is Gesture.Lasso) canvas.drawPath(lassoPath(), dashes())
        if (gesture is Gesture.Read) canvas.drawPath(lassoPath(), dashes().apply { pathEffect = null })
        // The circle would leave a trace on electronic ink
        if (gesture is Gesture.Erase && length > 0 && !options.isEink) {
            border.color = PagePainter.inverted(ERASER_COLOR, invertsColors(drawnPage))
            border.strokeWidth = onScreen(1f)
            canvas.drawCircle(points[0], points[1], Tool.Eraser.defaultSize, border)
        }
        val outline = outline ?: return
        if (pen == Pen.Laser) return paintLaser(canvas, points.copyOf(length), ink)
        if (!isFinger && (options.hasSystemInk || overlayPen != null && overlay?.isDrawing == true)) return
        val ink = PagePainter.ink(pen ?: return, shown(pen, color), size, invertsColors(drawnPage), if (options.hasFastInk) 0f else camera.scale)
        if (options.hasFastInk && pen != Pen.Highlighter) {
            // The fastest updates only have black and white
            if (ColorUtils.calculateLuminance(ink.color) < 0.5) ink.color = android.graphics.Color.BLACK
            ink.isAntiAlias = false
        }
        canvas.drawPath(outline, ink)
        shape?.let { PagePainter.paint(canvas, it, size, ink.apply { alpha = GUESS_OPACITY }) }
    }

    private val startHold = Runnable {
        val page = pageAt(downX)
        val start = onPage(page, downX, downY).let { (x, y) -> PointF(x, y) }
        if (gesture !is Gesture.Pan && gesture !is Gesture.Read || !canBeTap || onHold?.invoke(page, start, start) != true) return@Runnable
        canBeTap = false
        length = 0
        choosePage(page)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        gesture = Gesture.Hold(heldPointer, page, start)
    }

    private val guessShape = Runnable {
        if (outline == null || tool.pen != Pen.Shape) return@Runnable
        shape = Note.shape(size, points.copyOf(length))
        invalidate()
    }

    // Electronic ink

    /** What the maker of the device has for writing sooner. Only created for a note that can be written on. */
    private var overlay: PenOverlay? = null

    /** What [overlay] draws now. */
    private var overlayPen: Pen? = null
    private var overlayInk: Triple<Pen?, Int, Float>? = null
    private val overlayArea = Rect()

    /** The parts of the view that are under buttons. */
    var covered = emptyList<Rect>()
        set(value) {
            if (field == value) return
            field = value
            overlayArea.setEmpty()
        }

    private fun updateOverlay() {
        val overlay = overlay ?: return
        val pen = tool.pen.takeIf { hasWindowFocus() && options.hasFastInk && !options.hasSystemInk && !note.isReadOnly }
        overlayPen = pen?.takeIf(overlay::canDraw)
        val ink = Triple(overlayPen, PagePainter.inverted(shown(overlayPen, color), invertsColors(camera.page)), size * camera.scale)
        if (ink != overlayInk) overlay.setInk(ink.first, ink.second, ink.third)
        overlayInk = ink
        val area = Rect().also(::getLocalVisibleRect)
        if (area == overlayArea) return
        overlayArea.set(area)
        overlay.setArea(area, covered)
    }

    private var strokesUntilClean = STROKES_UNTIL_CLEAN
    private var turnsSinceClean = 0

    /** How long to wait before cleaning the screen, or null if it isn't needed. */
    private var cleanDelay: Long? = null
    private val cleanNow = Runnable(::clean)

    /** Removes what is left from before on electronic ink, which flashes. */
    fun clean() {
        removeCallbacks(cleanNow)
        cleanDelay = null
        strokesUntilClean = STROKES_UNTIL_CLEAN
        turnsSinceClean = 0
        if (options.isEink) overlay?.clear() ?: Eink.refresh(context)
    }

    /** Cleans the screen once nobody has touched it for a while. */
    private fun cleanAfter(delay: Long) {
        if (!options.isEink) return
        cleanDelay = maxOf(delay, cleanDelay ?: 0)
        waitToClean()
    }

    private fun waitToClean() {
        removeCallbacks(cleanNow)
        cleanDelay?.let { postDelayed(cleanNow, it) }
    }

    /** Whether the page or the selection follows the finger. Electronic ink shows it sooner, but worse. */
    private var isMoving = false

    private fun setMoving(isMoving: Boolean) {
        if (isMoving == this.isMoving || isMoving && !options.isEink) return
        this.isMoving = isMoving
        Eink.setMode(this, if (isMoving) ScreenMode.Moving else ScreenMode.Normal)
        if (isMoving) return
        onZoomChange(camera.zoom)
        invalidate()
        cleanAfter(SHORT_CLEAN_DELAY)
    }

    private fun strokeFinished(isErased: Boolean) {
        if (!options.isEink) return
        strokesUntilClean--
        // What the system or the maker draws stays until the screen is cleaned
        val isDrawnByOthers = !isFinger && (options.hasSystemInk || overlayPen != null && overlay?.leavesInk == true)
        if (isErased || isDrawnByOthers || strokesUntilClean <= 0) cleanAfter(CLEAN_DELAY)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        overlay = createLenovoPenOverlay(this) ?: createPenOverlay(this)
        overlayInk = null
        overlayArea.setEmpty()
    }

    override fun onDetachedFromWindow() {
        setMoving(false)
        removeCallbacks(cleanNow)
        overlay?.close()
        overlay = null
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        // Or it would draw over a menu
        updateOverlay()
    }

    // Selection

    /** Follows the finger over the page. [x] and [y] are how far it has moved on the page. */
    private class Floating(var page: Int, val bounds: RectF) {
        var x = 0f
        var y = 0f
        var scale = 1f
        var picture: Picture? = null

        /** The one of the page once it has what was dropped. */
        var revision = 0L

        val current get() = RectF(
            bounds.left + x,
            bounds.top + y,
            bounds.left + x + bounds.width() * scale,
            bounds.top + y + bounds.height() * scale,
        )
    }

    /** What is selected, and what was until the page is painted with it. */
    private var floating: Floating? = null
    private var dropped: Floating? = null
    private var isSelectionMoving = false

    var selection: PageSelection? = null
        set(value) {
            if (field === value) return
            field = value
            floating?.let {
                if (!isSelectionMoving) return@let
                it.revision = note.revision(it.page)
                dropped = it
            }
            isSelectionMoving = false
            if (renderer.hidden != null && tool != Tool.Text) renderer.hidden = null
            floating = value?.let { selected ->
                note.bounds(selected.page, selected.selection)?.let { Floating(selected.page, it) }
            }
            requestPictures()
            invalidate()
            if (value != null) scope.launch { paintFloating(value, floating ?: return@launch) }
        }

    private suspend fun paintFloating(selected: PageSelection, floating: Floating) {
        if (!camera.isReady) return
        val area = floating.bounds
        val scale = camera.scale.coerceAtMost(MAX_FLOATING_SIDE / maxOf(area.width(), area.height(), 1f))
        val content = note.page(selected.page).only(selected.selection)
        floating.picture = withContext(Dispatchers.Default) {
            val bitmap = createBitmap(
                ceil(area.width() * scale).toInt().coerceAtLeast(1),
                ceil(area.height() * scale).toInt().coerceAtLeast(1),
            )
            val toPixels = Matrix().apply {
                setTranslate(-area.left, -area.top)
                postScale(scale, scale)
            }
            Canvas(bitmap).withMatrix(toPixels) { painter.paintItems(this, content, toPixels) }
            Picture(selected.page, area, scale, 0, null, content, bitmap)
        }
        invalidate()
    }

    private fun paintSelection(canvas: Canvas, page: Int) {
        for (floating in listOfNotNull(dropped, floating)) {
            val picture = floating.picture
            if (floating.page != page || picture == null) continue
            if (floating === dropped || isSelectionMoving) canvas.drawBitmap(picture.bitmap, null, floating.current, smooth)
        }
        val passage = selection?.takeIf { it.page == page && it.selection.isEmpty }
        if (passage != null && passage.lines.isEmpty()) canvas.drawRect(passage.area, dashes())
        marker.color = ColorUtils.setAlphaComponent(accentColor, MARKER_ALPHA)
        for (line in passage?.lines.orEmpty()) canvas.drawRect(line, marker)
        shownArea?.takeIf { it.first == page }?.let { canvas.drawRect(it.second, dashes().apply { pathEffect = null }) }
        val floating = floating?.takeIf { it.page == page } ?: return
        val dashes = dashes()
        canvas.drawRect(floating.current, dashes)
        ink.color = dashes.color
        canvas.drawCircle(floating.current.right, floating.current.bottom, onScreen(HANDLE_RADIUS), ink)
    }

    // Margin notes

    /** Where the button of each note is on the page. */
    private fun marginNotes(page: Int): List<Pair<MarginNote, RectF>> {
        val notes = note.marginNotes(page)
        val (width, height) = camera.pages[page]
        return notes.zip(MarginNote.places(notes, width, height)) { note, place ->
            note to RectF(place.x, place.y, place.x + MarginNote.BUTTON_SIZE, place.y + MarginNote.BUTTON_SIZE)
        }
    }

    private fun paintMarginNotes(canvas: Canvas, page: Int) {
        for ((note, place) in marginNotes(page)) {
            ink.color = accentColor
            canvas.drawOval(place, ink)
            val icon = marginIcons.getOrPut(note.task) { checkNotNull(ContextCompat.getDrawable(context, note.task.icon)).mutate() }
            icon.setTint(onAccentColor)
            canvas.withSave {
                translate(place.left + place.width() / 5, place.top + place.height() / 5)
                val side = icon.intrinsicWidth.coerceAtLeast(1)
                scale(place.width() * 0.6f / side, place.height() * 0.6f / side)
                icon.setBounds(0, 0, side, side)
                icon.draw(this)
            }
        }
    }

    private val marginIcons = HashMap<ReadingTask, Drawable>()

    private fun marginNoteAt(page: Int, x: Float, y: Float): MarginNote? {
        val (pageX, pageY) = onPage(page, x, y)
        return marginNotes(page).lastOrNull { (_, place) -> place.contains(pageX, pageY) }?.first
    }

    // Links to books

    /** The link that is there, or null. The ones of a picture that is selected move with it. */
    private fun linkAt(page: Int, event: MotionEvent): BookLink? {
        if (selection != null) return null
        val (x, y) = onPage(page, event.x, event.y)
        val images = renderer.picture(page)?.content?.images.orEmpty()
        return images.lastOrNull { image ->
            val bounds = image.linkBounds() ?: return@lastOrNull false
            // A finger isn't as precise, but something can be written next to it
            val missing = if (event.isFromPen() || options.writesWithFinger) 0f else (onScreen(LINK_REACH) - bounds.height()) / 2
            if (missing > 0) bounds.inset(-missing, -missing)
            bounds.contains(x, y)
        }?.link
    }

    /** Where a part of a page is on the screen. */
    fun toScreen(page: Int, area: RectF) = RectF(area).also { camera.toScreen(page).mapRect(it) }

    /** What part of a page is there on the screen. */
    fun toPage(page: Int, area: RectF): RectF {
        val (left, top) = onPage(page, area.left, area.top)
        val (right, bottom) = onPage(page, area.right, area.bottom)
        return RectF(left, top, right, bottom)
    }

    /** A length in dp as it is on the page. */
    private fun onScreen(length: Float) = length * resources.displayMetrics.density / camera.scale

    private fun dashes() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = accentColor
        strokeWidth = onScreen(2f)
        pathEffect = DashPathEffect(floatArrayOf(onScreen(6f), onScreen(4f)), 0f)
    }

    private fun lassoPath() = Path().apply {
        for (i in 0 until length step 3) {
            if (i == 0) moveTo(points[0], points[1]) else lineTo(points[i], points[i + 1])
        }
    }

    private fun beginSelecting(pointer: Int, page: Int, x: Float, y: Float): Gesture {
        val floating = floating
        if (floating != null && floating.page == page) {
            val area = floating.current
            val (pageX, pageY) = onPage(page, x, y)
            if (hypot(pageX - area.right, pageY - area.bottom) < onScreen(HANDLE_REACH)) {
                return Gesture.Resize(pointer, area.right - pageX, area.bottom - pageY)
            }
            if (area.contains(pageX, pageY)) return Gesture.Drag(pointer, pageX - area.left, pageY - area.top)
        }
        onSelect(page, FloatArray(0))
        return Gesture.Lasso(pointer, page)
    }

    private fun startMovingSelection() {
        if (isSelectionMoving) return
        isSelectionMoving = true
        setMoving(true)
        val selected = selection ?: return
        renderer.hidden = Hidden(selected.page, selected.selection)
        requestPictures()
    }

    private fun dragSelection(drag: Gesture.Drag, x: Float, y: Float) {
        val floating = floating ?: return
        // It can go to the other page that is shown
        floating.page = pageAt(x)
        val (pageX, pageY) = onPage(floating.page, x, y)
        floating.x = pageX - drag.x - floating.bounds.left
        floating.y = pageY - drag.y - floating.bounds.top
        startMovingSelection()
        invalidate()

        // Waiting at the edge of the screen turns the page
        val edge = TURN_EDGE * resources.displayMetrics.density
        val next = when {
            x < edge -> camera.previousPage
            x > width - edge -> camera.nextPage
            else -> null
        } ?: -1
        if (next == nextPageForSelection) return
        removeCallbacks(turnWithSelection)
        nextPageForSelection = next
        if (next in camera.pages.indices) postDelayed(turnWithSelection, TURN_DELAY)
    }

    /** The page that is about to be turned to, or -1. */
    private var nextPageForSelection = -1
    private val turnWithSelection = Runnable {
        val page = nextPageForSelection
        nextPageForSelection = -1
        val floating = floating ?: return@Runnable
        if (gesture !is Gesture.Drag) return@Runnable
        showPage(page, animate = false)
        floating.page = camera.page
        invalidate()
    }

    private fun resizeSelection(resize: Gesture.Resize, x: Float, y: Float) {
        val floating = floating ?: return
        val (pageX, pageY) = onPage(floating.page, x, y)
        val area = floating.bounds
        if (area.width() <= 0 && area.height() <= 0) return
        // The corner follows the finger as well as the proportions allow
        val width = pageX + resize.x - area.left
        val height = pageY + resize.y - area.top
        val along = width * area.width() + height * area.height()
        val scale = along / (area.width() * area.width() + area.height() * area.height())
        floating.scale = scale.coerceIn(MIN_RESIZED_SIDE / maxOf(area.width(), area.height()), 20f)
        startMovingSelection()
        invalidate()
    }

    private fun dropSelection() {
        removeCallbacks(turnWithSelection)
        nextPageForSelection = -1
        val floating = floating ?: return
        if (!isSelectionMoving) return
        val x = floating.current.left - floating.bounds.left * floating.scale
        val y = floating.current.top - floating.bounds.top * floating.scale
        onTransform(floating.page, floating.scale, x, y)
    }

    // Turning and moving pages

    private var turn: ValueAnimator? = null
    private val scroller = OverScroller(context)

    fun showNext() = camera.nextPage?.let { showPage(it) }
    fun showPrevious(fromBottom: Boolean = false) = camera.previousPage?.let { showPage(it, fromBottom = fromBottom) }

    /** Makes one of the pages that are shown the current one. */
    private fun choosePage(page: Int) {
        if (page != camera.page && page in camera.shownPages) showPage(page)
    }

    /** Turns to a page, keeping the zoom. */
    fun showPage(page: Int, animate: Boolean = true, fromBottom: Boolean = false) {
        finishTurn()
        if (!camera.isReady) return camera.jumpTo(page)
        val target = page.coerceIn(camera.pages.indices)
        val previous = camera.page
        val turns = camera.turnsTo(target)
        val startLeft: Float
        val startTop: Float
        if (abs(turns) == 1) {
            val from = camera.leftOf(target)
            camera.jumpTo(target, fromBottom)
            startLeft = from
            startTop = camera.top
        } else {
            startLeft = camera.left
            startTop = camera.top
            camera.jumpTo(target, fromBottom)
        }
        val endLeft = camera.left
        val endTop = camera.top
        val isShort = abs(turns) <= 1
        if (animate && !options.isEink && isShort && ValueAnimator.areAnimatorsEnabled() && (startLeft != endLeft || startTop != endTop)) {
            camera.moveTo(startLeft, startTop)
            turn = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = TURN_DURATION
                interpolator = DecelerateInterpolator(1.5f)
                addUpdateListener {
                    val done = it.animatedValue as Float
                    camera.moveTo(startLeft + (endLeft - startLeft) * done, startTop + (endTop - startTop) * done)
                    if (done == 1f) turn = null
                    moved()
                }
                start()
            }
        }
        if (target != previous) {
            if (tool == Tool.Text) hideText(true)
            onPageChange(target)
            if (turns != 0) {
                turnsSinceClean++
                onTurn()
            }
            if (turnsSinceClean >= options.pagesUntilClean) cleanAfter(SHORT_CLEAN_DELAY)
            requestPictures()
        }
        moved()
    }

    private fun finishTurn() {
        turn?.end()
        turn = null
    }

    fun zoomTo(zoom: Float) {
        if (!camera.isReady) return
        finishTurn()
        camera.zoomTo(zoom, width / 2f, height / 2f)
        moved()
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        camera.moveTo(scroller.currX.toFloat(), scroller.currY.toFloat())
        moved()
        postInvalidateOnAnimation()
    }

    // Touch

    private sealed class Gesture(val pointer: Int = -1) {
        class Draw(pointer: Int, val page: Int) : Gesture(pointer)
        class Erase(pointer: Int, val page: Int) : Gesture(pointer)
        class Lasso(pointer: Int, val page: Int, val erases: Boolean = false) : Gesture(pointer)

        /** Marks a book with the pen. */
        class Read(pointer: Int, val page: Int) : Gesture(pointer)

        /** Moves the selection. It was touched at this distance from its corner. */
        class Drag(pointer: Int, val x: Float, val y: Float) : Gesture(pointer)

        /** Resizes the selection. */
        class Resize(pointer: Int, val x: Float, val y: Float) : Gesture(pointer)

        class Pan : Gesture() {
            var x = 0f
            var y = 0f
            var span = 0f
            var fingers = 0
            var maxFingers = 0
            var hasZoomed = false

            /** How much farther apart the fingers are than at the start. */
            var stretch = 1f

            /** How far the fingers have gone past the edge of the page, and up or down, on electronic ink. */
            var pastEdge = 0f
            var vertical = 0f

            /** Where it goes if it can only move one way. Null until it's clear. */
            var isHorizontal: Boolean? = null
        }

        /** Selects text from there. */
        class Hold(pointer: Int, val page: Int, val start: PointF) : Gesture(pointer)

        /** Until every finger is lifted. */
        data object Ignored : Gesture()
    }

    private var gesture: Gesture? = null
    private var velocity: VelocityTracker? = null
    private var points = FloatArray(3 * 256)
    private var length = 0
    private var isFinger = false

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 6f
    private var downX = 0f
    private var downY = 0f
    private var canBeTap = false
    private var heldPointer = 0

    /** The last tap that didn't do anything. */
    private var lastTap: PointF? = null
    private var lastTapTime = 0L

    /** What the button that is being pressed does, which is the one of a margin note or a link. */
    private var touched: (() -> Unit)? = null
    private var lastPenTime: Long? = null

    // Drawing isn't a click, and the page buttons do the same as taps
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!camera.isReady) return false
        if (event.isFromPen()) penDetected(event)
        if (gesture is Gesture.Pan) velocity?.addMovement(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onTouch()
                downX = event.x
                downY = event.y
                canBeTap = true
                val page = pageAt(event.x)
                val marginNote = marginNoteAt(page, event.x, event.y)
                val link = linkAt(page, event)
                touched = when {
                    marginNote != null -> ({ onOpenMarginNote(page, marginNote) })
                    link != null -> ({ onOpenLink(link) })
                    else -> null
                }
                if (touched == null) begin(event) else gesture = Gesture.Ignored
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                canBeTap = false
                removeCallbacks(startHold)
                val current = gesture
                // A second finger means that this isn't writing. With the pen it's the hand.
                val isWriting = current is Gesture.Draw || current is Gesture.Lasso
                if (isWriting && isFinger || current is Gesture.Pan) {
                    if (isWriting) discardStroke()
                    val pan = current as? Gesture.Pan ?: beginPan(event)
                    anchor(pan, event)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(event.x - downX, event.y - downY) > slop) canBeTap = false
                if (!canBeTap) removeCallbacks(startHold)
                move(event)
            }
            MotionEvent.ACTION_POINTER_UP -> when (val current = gesture) {
                is Gesture.Pan -> anchor(current, event, lifted = event.actionIndex)
                null, Gesture.Ignored -> {}
                else -> if (event.getPointerId(event.actionIndex) == current.pointer) finish(event)
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(startHold)
                touched?.takeIf { canBeTap }?.invoke()
                finish(event)
                gesture = null
                setMoving(false)
                waitToClean()
                requestPictures()
            }
            MotionEvent.ACTION_CANCEL -> {
                canBeTap = false
                removeCallbacks(startHold)
                when (val current = gesture) {
                    is Gesture.Draw, is Gesture.Lasso, is Gesture.Read -> discardStroke()
                    is Gesture.Erase -> onFinishErasing()
                    is Gesture.Drag, is Gesture.Resize -> dropSelection()
                    is Gesture.Pan -> showPage(camera.page)
                    else -> {}
                }
                gesture = null
                setMoving(false)
                waitToClean()
                requestPictures()
            }
        }
        return true
    }

    private fun begin(event: MotionEvent) {
        requestFocus()
        scroller.forceFinished(true)
        isFinger = !event.isFromPen()
        removeCallbacks(cleanNow)
        // A finger can always move what is selected
        val x = event.x
        val y = event.y
        val touchesSelection = tool == Tool.Select && floating?.let { selected ->
            selected.page == pageAt(x) && RectF(selected.current).run {
                inset(-onScreen(HANDLE_REACH), -onScreen(HANDLE_REACH))
                onPage(selected.page, x, y).let { contains(it.first, it.second) }
            }
        } == true
        val erases = event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER || event.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY)
        val reads = !isFinger && options.readsWithPen && !erases
        val writes = !reads && tool != Tool.Text && (!note.isReadOnly || tool == Tool.Laser) &&
            (!isFinger || options.writesWithFinger || touchesSelection)
        if (turn != null) {
            // Don't write while the page is still moving
            finishTurn()
            if (writes) {
                gesture = Gesture.Ignored
                return
            }
        }
        if (!writes) {
            if (reads) beginReading(event) else anchor(beginPan(event), event)
            if (onHold != null && (reads || tool != Tool.Text)) {
                heldPointer = event.getPointerId(0)
                postDelayed(startHold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            return
        }
        parent.requestDisallowInterceptTouchEvent(true)
        // Get every point as soon as it's measured, not once per frame
        requestUnbufferedDispatch(event)
        val page = pageAt(event.x)
        choosePage(page)
        val pointer = event.getPointerId(0)
        drawnPage = page
        length = 0
        gesture = when {
            tool == Tool.Eraser && options.erasesByCircling && !note.isReadOnly -> Gesture.Lasso(pointer, page, erases = true)
            (erases || tool == Tool.Eraser) && !note.isReadOnly -> Gesture.Erase(pointer, page)
            tool == Tool.Select -> beginSelecting(pointer, page, event.x, event.y)
            else -> Gesture.Draw(pointer, page)
        }
        if (tool.pen == Pen.Shape) postDelayed(guessShape, GUESS_DELAY)
        move(event)
    }

    private fun beginReading(event: MotionEvent) {
        parent.requestDisallowInterceptTouchEvent(true)
        drawnPage = pageAt(event.x)
        length = 0
        gesture = Gesture.Read(event.getPointerId(0), drawnPage)
        move(event)
    }

    private fun beginPan(event: MotionEvent) = Gesture.Pan().also {
        gesture = it
        velocity?.recycle()
        velocity = VelocityTracker.obtain().apply { addMovement(event) }
    }

    /** The pages next to the current one can be partly on screen. */
    private fun pageAt(x: Float): Int {
        fun distance(page: Int) = camera.bounds(page).let { maxOf(it.left - x, x - it.right, 0f) }
        return camera.nearbyPages.firstOrNull { distance(it) == 0f } ?: camera.shownPages.minBy(::distance)
    }

    /** Starts measuring from where the fingers are now. */
    private fun anchor(pan: Gesture.Pan, event: MotionEvent, lifted: Int = -1) {
        val fingers = (0 until event.pointerCount).filter { it != lifted }
        pan.fingers = fingers.size
        pan.maxFingers = maxOf(pan.maxFingers, fingers.size)
        pan.x = fingers.map(event::getX).average().toFloat()
        pan.y = fingers.map(event::getY).average().toFloat()
        pan.span = fingers.map { hypot(event.getX(it) - pan.x, event.getY(it) - pan.y) }.average().toFloat()
    }

    private fun move(event: MotionEvent) {
        when (val current = gesture) {
            is Gesture.Draw -> {
                val index = event.findPointerIndex(current.pointer)
                if (index < 0) return
                val hasPressure = event.getToolType(index) == MotionEvent.TOOL_TYPE_STYLUS
                forEachPoint(event, index) { x, y, pressure ->
                    addPoint(current.page, x, y, if (hasPressure) pressure else Float.NaN)
                }
                outline = Note.outline(tool.pen ?: return, size, points.copyOf(length))
                invalidate()
            }
            is Gesture.Lasso -> {
                val index = event.findPointerIndex(current.pointer)
                if (index < 0) return
                forEachPoint(event, index) { x, y, _ -> addPoint(current.page, x, y, 0f) }
                invalidate()
            }
            is Gesture.Read -> {
                val index = event.findPointerIndex(current.pointer)
                if (index < 0) return
                forEachPoint(event, index) { x, y, _ -> addPoint(current.page, x, y, 0f) }
                if (!canBeTap) invalidate()
            }
            is Gesture.Drag, is Gesture.Resize -> {
                val index = event.findPointerIndex(current.pointer)
                if (index < 0 || !isSelectionMoving && hypot(event.x - downX, event.y - downY) < slop) return
                val x = event.getX(index)
                val y = event.getY(index)
                if (current is Gesture.Drag) dragSelection(current, x, y)
                if (current is Gesture.Resize) resizeSelection(current, x, y)
            }
            is Gesture.Erase -> {
                val index = event.findPointerIndex(current.pointer)
                if (index < 0) return
                forEachPoint(event, index) { x, y, _ ->
                    val (pageX, pageY) = onPage(current.page, x, y)
                    onErase(current.page, pageX, pageY)
                    length = 0
                    addPoint(current.page, x, y, 0f)
                }
                invalidate()
            }
            is Gesture.Pan -> pan(current, event)
            is Gesture.Hold -> {
                val index = event.findPointerIndex(current.pointer)
                if (index < 0) return
                val (x, y) = onPage(current.page, event.getX(index), event.getY(index))
                onHold?.invoke(current.page, current.start, PointF(x, y))
            }
            else -> {}
        }
    }

    private inline fun forEachPoint(event: MotionEvent, pointer: Int, action: (Float, Float, Float) -> Unit) {
        for (i in 0 until event.historySize) {
            action(
                event.getHistoricalX(pointer, i),
                event.getHistoricalY(pointer, i),
                event.getHistoricalPressure(pointer, i),
            )
        }
        action(event.getX(pointer), event.getY(pointer), event.getPressure(pointer))
    }

    private fun onPage(page: Int, x: Float, y: Float): Pair<Float, Float> {
        val bounds = camera.bounds(page)
        val scale = camera.fit(page) * camera.zoom
        return Pair((x - bounds.left) / scale, (y - bounds.top) / scale)
    }

    private fun addPoint(page: Int, x: Float, y: Float, pressure: Float) {
        val (pageX, pageY) = onPage(page, x, y)
        if (length == points.size) points = points.copyOf(2 * length)
        if (length / 3 == pointTimes.size) pointTimes = pointTimes.copyOf(2 * pointTimes.size)
        pointTimes[length / 3] = SystemClock.uptimeMillis()
        points[length++] = pageX
        points[length++] = pageY
        points[length++] = pressure
    }

    private fun pan(pan: Gesture.Pan, event: MotionEvent) {
        val fingers = 0 until event.pointerCount
        val x = fingers.map(event::getX).average().toFloat()
        val y = fingers.map(event::getY).average().toFloat()
        val span = fingers.map { hypot(event.getX(it) - x, event.getY(it) - y) }.average().toFloat()
        var moveX = x - pan.x
        var moveY = y - pan.y

        if (options.isPanAxisLocked && pan.fingers == 1) {
            if (pan.isHorizontal == null) {
                if (hypot(moveX, moveY) < slop) return
                pan.isHorizontal = abs(moveX) > abs(moveY)
            }
            if (pan.isHorizontal == true) moveY = 0f else moveX = 0f
        }

        val canZoom = pan.fingers >= 2 && !options.isPageFitLocked && !options.isZoomLocked
        val previousZoom = camera.zoom
        if (canZoom && pan.span > 0 && span > 0) {
            pan.stretch *= span / pan.span
            val turning = maxOf(abs(camera.overscroll), if (options.isEink) abs(pan.pastEdge) else 0f)
            val zoomSlop = if (camera.zoom > 1.001f) ZOOM_SLOP else ZOOM_SLOP_TURNING
            if (pan.hasZoomed) {
                camera.zoomTo(camera.zoom * span / pan.span, pan.x, pan.y)
            } else if (abs(pan.stretch - 1) > zoomSlop && turning < width * TURN_DISTANCE) {
                pan.hasZoomed = true
            }
        }
        val previousLeft = camera.left
        val previousTop = camera.top
        if (pan.fingers >= 2 || !options.isFingerPanLocked) {
            // Electronic ink turns the page at once, when the finger is lifted
            camera.pan(moveX, moveY, turning = options.swipeTurnsPages && !pan.hasZoomed && !options.isEink)
            pan.pastEdge += moveX - (camera.left - previousLeft)
            pan.vertical += moveY
        }
        pan.x = x
        pan.y = y
        pan.span = span
        val isStill = camera.left == previousLeft && camera.top == previousTop && camera.zoom == previousZoom
        if (!isStill || !options.isEink) moved()
    }

    private fun finish(event: MotionEvent) {
        val current = gesture
        gesture = Gesture.Ignored
        when (current) {
            is Gesture.Draw -> {
                move(event)
                val turnTo = if (isFinger) pageForTap(event, isWriting = true) else null
                if (turnTo != null) {
                    discardStroke()
                    showPage(turnTo)
                } else if (isFinger && isDoubleTap(event, DOUBLE_TAP_REACH_WRITING)) {
                    discardStroke()
                    onDoubleTap(tool != Tool.Laser)
                } else {
                    keepStroke(current.page)
                    strokeFinished(isErased = false)
                }
            }
            is Gesture.Erase -> {
                onFinishErasing()
                discardStroke()
                strokeFinished(isErased = true)
            }
            is Gesture.Lasso -> {
                val turnTo = if (isFinger) pageForTap(event, isWriting = true) else null
                if (turnTo != null) showPage(turnTo) else finishLasso(current)
                discardStroke()
            }
            is Gesture.Read -> finishReading(current, event)
            is Gesture.Drag, is Gesture.Resize -> {
                move(event)
                dropSelection()
            }
            is Gesture.Pan -> finishPan(current, event)
            else -> {}
        }
    }

    private fun finishReading(read: Gesture.Read, event: MotionEvent) {
        val line = drawnLine()
        discardStroke()
        if (!canBeTap) return onPen(read.page, line, penMark(line, onScreen(1f)))
        // A tap is the same with the pen and with a finger
        val turnTo = pageForTap(event, isWriting = false, canBePalm = false)
        if (turnTo != null) return showPage(turnTo)
        choosePage(read.page)
        if (isDoubleTap(event, DOUBLE_TAP_REACH, canBePalm = false)) onDoubleTap(false)
    }

    /** The x and y of each point. */
    private fun drawnLine() = FloatArray(length / 3 * 2) { points[it / 2 * 3 + it % 2] }

    private fun keepStroke(page: Int) {
        val outline = outline ?: return
        val pen = tool.pen ?: return
        if (tool == Tool.Laser) {
            laserTrails += LaserTrail(page, points.copyOf(length), pointTimes.copyOf(length / 3))
        } else {
            onStroke(page, points.copyOf(length))
            // A shape isn't what was drawn
            val shape = if (tool == Tool.ShapePen) Note.shape(size, points.copyOf(length)) else Shape.Filled(outline)
            wetStrokes += WetStroke(page, shape, pen, color, size, note.revision(page))
        }
        discardStroke()
    }

    private fun finishLasso(gesture: Gesture.Lasso) {
        val page = gesture.page
        val lasso = drawnLine()
        val isTap = lasso.size < 6 || canBeTap
        val reach = onScreen(TAP_REACH)
        when {
            gesture.erases && isTap -> onEraseAt(page, points[0], points[1], reach)
            gesture.erases -> onEraseInside(page, lasso)
            isTap -> onSelectAt(page, points[0], points[1], reach)
            else -> onSelect(page, lasso)
        }
        if (gesture.erases) strokeFinished(isErased = true)
    }

    private fun discardStroke() {
        removeCallbacks(guessShape)
        shape = null
        outline = null
        length = 0
        invalidate()
    }

    private fun finishPan(pan: Gesture.Pan, event: MotionEvent) {
        val turnTo = if (pan.maxFingers == 1) pageForTap(event, isWriting = false) else null
        if (turnTo != null) return showPage(turnTo)
        // The hand isn't writing while typing
        val isTap = pan.maxFingers == 1 && canBeTap && event.eventTime - event.downTime <= TAP_TIME
        if (isTap && (tool == Tool.Text || !isPalm(event))) {
            val page = pageAt(event.x)
            if (page != camera.page && page in camera.shownPages) {
                choosePage(page)
                onTapPage()
            }
        }
        if (pan.maxFingers == 1 && tool != Tool.Text && isDoubleTap(event, DOUBLE_TAP_REACH)) return onDoubleTap(false)

        if (camera.zoom < ZOOM_SNAP && camera.zoom != MIN_ZOOM && !options.isZoomLocked) zoomTo(MIN_ZOOM)
        val tracker = velocity ?: return
        velocity = null
        tracker.computeCurrentVelocity(1000)
        val x = tracker.xVelocity
        val y = tracker.yVelocity
        tracker.recycle()

        val isFling = abs(x) > minFling && abs(x) > abs(y)
        if (options.isEink) {
            val isTurn = options.swipeTurnsPages && !pan.hasZoomed && abs(pan.pastEdge) > abs(pan.vertical) &&
                (abs(pan.pastEdge) > width * TURN_DISTANCE || isFling && abs(pan.pastEdge) > slop && x * pan.pastEdge > 0)
            if (isTurn) if (pan.pastEdge > 0) showPrevious() else showNext()
        } else if (abs(camera.overscroll) >= 0.5f) {
            showPage(if (pan.hasZoomed) camera.page else camera.pageAfterDrag(x.takeIf { isFling }))
        } else if (pan.maxFingers == 1 && !options.isFingerPanLocked && hypot(x, y) > minFling) {
            val horizontal = camera.horizontalLimits()
            val vertical = camera.verticalLimits()
            scroller.fling(
                camera.left.toInt(), camera.top.toInt(),
                if (pan.isHorizontal == false) 0 else x.toInt(), if (pan.isHorizontal == true) 0 else y.toInt(),
                horizontal.start.toInt(), horizontal.endInclusive.toInt(),
                vertical.start.toInt(), vertical.endInclusive.toInt(),
            )
            postInvalidateOnAnimation()
        }
    }

    /** [maxDistance] is in dp. */
    private fun isDoubleTap(event: MotionEvent, maxDistance: Float, canBePalm: Boolean = true): Boolean {
        if (!options.hasDoubleTap || !canBeTap || event.eventTime - event.downTime > TAP_TIME) return false
        if (canBePalm && isPalm(event)) return false
        val reach = maxDistance * resources.displayMetrics.density
        val isSecond = lastTap?.let { hypot(event.x - it.x, event.y - it.y) < reach } == true &&
            event.downTime - lastTapTime < DOUBLE_TAP_TIME
        lastTap = if (isSecond) null else PointF(event.x, event.y)
        lastTapTime = event.eventTime
        return isSecond
    }

    /** The hand can touch the screen while the pen writes. */
    private fun isPalm(event: MotionEvent) = lastPenTime?.let { event.eventTime - it < PALM_TIME } == true

    /** The page to turn to if this was a tap on the edge of the screen. */
    private fun pageForTap(event: MotionEvent, isWriting: Boolean, canBePalm: Boolean = true): Int? {
        if (!options.tapTurnsPages || !canBeTap || event.eventTime - event.downTime > TAP_TIME) return null
        if (canBePalm && isPalm(event)) return null
        val edge = when {
            // Leave more space for taking notes
            isWriting -> 32 * resources.displayMetrics.density
            options.isPageFitLocked -> width / 5f
            else -> width / 8f
        }
        return when {
            event.x < edge -> camera.previousPage
            event.x > width - edge -> camera.nextPage
            else -> null
        }
    }

    private fun MotionEvent.isFromPen() =
        getToolType(actionIndex).let { it == MotionEvent.TOOL_TYPE_STYLUS || it == MotionEvent.TOOL_TYPE_ERASER }

    private fun penDetected(event: MotionEvent) {
        if (lastPenTime == null) onPenDetected()
        lastPenTime = event.eventTime
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (event.isFromPen()) penDetected(event)
        return super.onHoverEvent(event)
    }

    /** Something is being written, erased, or moved, so this isn't the moment to change the page or the tool. */
    val isInUse get() = gesture.let { it != null && it !is Gesture.Pan && it != Gesture.Ignored }

    // Mouse and keyboard

    private var pendingScroll = 0f
    private var lastScrollTurn = 0L

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_SCROLL || !camera.isReady) return super.onGenericMotionEvent(event)
        val factor = ViewConfiguration.get(context).scaledVerticalScrollFactor
        val y = event.getAxisValue(MotionEvent.AXIS_VSCROLL) * factor
        val x = -event.getAxisValue(MotionEvent.AXIS_HSCROLL) * factor
        when {
            event.metaState and KeyEvent.META_CTRL_ON != 0 -> {
                if (options.isPageFitLocked || options.isZoomLocked) return true
                camera.zoomTo(camera.zoom * (1 + y / factor / 10), event.x, event.y)
                moved()
            }
            camera.canPan(x, y) -> {
                pendingScroll = 0f
                camera.pan(x, y, turning = false)
                moved()
            }
            event.eventTime - lastScrollTurn > 400 -> {
                pendingScroll += if (abs(x) > abs(y)) x else y
                if (abs(pendingScroll) < factor / 2) return true
                val isForward = pendingScroll < 0
                pendingScroll = 0f
                lastScrollTurn = event.eventTime
                if (isForward) showNext() else showPrevious(fromBottom = true)
            }
        }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!camera.isReady) return super.onKeyDown(keyCode, event)
        if (onShortcut(keyCode, event)) return true
        val step = 50 * resources.displayMetrics.density
        fun moveOrTurn(x: Float) {
            when {
                camera.canPan(x, 0f) -> camera.pan(x, 0f, turning = false).also { moved() }
                x < 0 -> showNext()
                else -> showPrevious()
            }
        }
        val canZoom = event.isCtrlPressed && !options.isPageFitLocked && !options.isZoomLocked
        when (keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> showNext()
            KeyEvent.KEYCODE_PAGE_UP -> showPrevious()
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveOrTurn(-step)
            KeyEvent.KEYCODE_DPAD_LEFT -> moveOrTurn(step)
            KeyEvent.KEYCODE_DPAD_DOWN -> camera.pan(0f, -step, turning = false).also { moved() }
            KeyEvent.KEYCODE_DPAD_UP -> camera.pan(0f, step, turning = false).also { moved() }
            KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_NUMPAD_ADD ->
                if (canZoom) zoomTo(camera.zoom + 0.1f) else return super.onKeyDown(keyCode, event)
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT ->
                if (canZoom) zoomTo(camera.zoom - 0.1f) else return super.onKeyDown(keyCode, event)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /** For when the view won't be used again. */
    fun release() {
        removeCallbacks(startHold)
        removeCallbacks(guessShape)
        removeCallbacks(turnWithSelection)
        turn?.cancel()
        removeCallbacks(requestDetail)
        scope.cancel()
    }
}
