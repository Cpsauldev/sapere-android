package com.cpsauldev.sapere.books

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.graphics.createBitmap
import androidx.core.view.children
import com.cpsauldev.sapere.core.PagePainter
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.suspendCancellableCoroutine

private const val HOLD_MARGIN = 250L

/** Around the pages, to turn them at once instead of moving them with the finger. */
@SuppressLint("ViewConstructor")
class PageFrame(context: Context) : FrameLayout(context) {
    /** The pages don't follow the finger. */
    var holdsPages = false

    /** The pictures and the links of the books are shown in grays. */
    var isGray = false
        set(value) {
            if (field == value) return
            field = value
            if (value) setLayerType(LAYER_TYPE_HARDWARE, PagePainter.IN_GRAYS) else setLayerType(LAYER_TYPE_NONE, null)
        }

    /** The finger moved to one side, which is only called if [holdsPages]. */
    var onSwipe: (toLeft: Boolean) -> Unit = {}

    /** The finger is moving the end of a selection instead of a page. */
    var isSelecting = { false }

    /** The pen has drawn a line on the page, which has the x and y of each point. */
    var onPen: (points: FloatArray) -> Unit = {}

    /** Something without text was held down, such as a picture. */
    var onHold: (x: Float, y: Float) -> Unit = { _, _ -> }

    /** The color of the line while the pen draws it. */
    var penColor
        get() = ink.color
        set(value) {
            ink.color = value
        }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2 * context.resources.displayMetrics.density
    }
    private val line = mutableListOf<Float>()
    private val path = Path()

    /** The pen draws now. It starts when it moves, because its taps do the same as the ones of a finger. */
    private var isDrawing = false
    private val held = Runnable { if (!isSelecting()) onHold(startX, startY) }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var startTime = 0L

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                startTime = event.eventTime
                isDrawing = false
                removeCallbacks(held)
                // Later than the web view, which may find text there
                postDelayed(held, ViewConfiguration.getLongPressTimeout() + HOLD_MARGIN)
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(held)
            MotionEvent.ACTION_MOVE -> {
                val x = abs(event.x - startX)
                if (hypot(x, event.y - startY) > slop) removeCallbacks(held)
                // After holding the finger down, it selects text
                val isQuick = event.eventTime - startTime < ViewConfiguration.getLongPressTimeout()
                if (event.isFromPen() && event.pointerCount == 1) {
                    if (isQuick && !isSelecting() && hypot(x, event.y - startY) > slop) startDrawing()
                    return isDrawing
                }
                return holdsPages && isQuick && !isSelecting() && event.pointerCount == 1 && x > slop && x > abs(event.y - startY)
            }
        }
        return false
    }

    // The pages also react to a tap, which doesn't come here
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isDrawing) return draw(event)
        if (!holdsPages) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && abs(event.x - startX) > 2 * slop) onSwipe(event.x < startX)
        return true
    }

    // The web view asks for it as soon as it's touched
    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
        if (!holdsPages && !isPenDown) super.requestDisallowInterceptTouchEvent(disallow)
    }

    private var isPenDown = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) isPenDown = event.isFromPen()
        return super.dispatchTouchEvent(event)
    }

    private fun MotionEvent.isFromPen() = getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS

    private fun startDrawing() {
        isDrawing = true
        line.clear()
        path.reset()
        path.moveTo(startX, startY)
        line += listOf(startX, startY)
    }

    private fun draw(event: MotionEvent): Boolean {
        for (i in 0 until event.historySize) addPoint(event.getHistoricalX(i), event.getHistoricalY(i))
        addPoint(event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_UP -> {
                isDrawing = false
                onPen(line.toFloatArray())
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> isDrawing = false
        }
        if (!isDrawing) path.reset()
        invalidate()
        return true
    }

    private fun addPoint(x: Float, y: Float) {
        path.lineTo(x, y)
        line += listOf(x, y)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!path.isEmpty) canvas.drawPath(path, ink)
    }

    /** The page that is on the screen, and how far from here it starts. There are more pages at its sides. */
    private fun shownPage(): Triple<WebView, Float, Float>? {
        fun webViews(view: View): Sequence<WebView> = when (view) {
            is WebView -> sequenceOf(view)
            is ViewGroup -> view.children.flatMap(::webViews)
            else -> emptySequence()
        }
        val here = IntArray(2).also(::getLocationInWindow)
        return webViews(this).filter { it.isShown }.map {
            val there = IntArray(2).also(it::getLocationInWindow)
            Triple(it, (there[0] - here[0]).toFloat(), (there[1] - here[1]).toFloat())
        }.find { (page, x, _) -> width / 2f in x..x + page.width }
    }

    /** The place on the page of some points, which have their x and y, in the pixels of CSS. */
    fun toPage(points: FloatArray): FloatArray? {
        val (page, x, y) = shownPage() ?: return null
        return FloatArray(points.size) { (points[it] - if (it % 2 == 0) x else y) / page.zoom }
    }

    fun toPage(area: RectF) = toPage(floatArrayOf(area.left, area.top, area.right, area.bottom))?.let { RectF(it[0], it[1], it[2], it[3]) }

    fun fromPage(area: RectF): RectF? {
        val (page, x, y) = shownPage() ?: return null
        val zoom = page.zoom
        return RectF(area.left * zoom + x, area.top * zoom + y, area.right * zoom + x, area.bottom * zoom + y)
    }

    /** How many pixels there are in one of CSS. What replaces this only tells when it changes. */
    @Suppress("DEPRECATION")
    private val WebView.zoom get() = scale

    /** What is on the screen here, or null if it can't be read. */
    suspend fun capture(window: Window): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val picture = createBitmap(width, height)
        val place = IntArray(2).also(::getLocationInWindow)
        val area = Rect(place[0], place[1], place[0] + width, place[1] + height)
        val result = suspendCancellableCoroutine { done ->
            try {
                PixelCopy.request(window, area, picture, { done.resume(it) }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) {
                // The window is gone
                done.resume(PixelCopy.ERROR_SOURCE_INVALID)
            }
        }
        return picture.takeIf { result == PixelCopy.SUCCESS }
    }
}
