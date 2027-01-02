package com.cpsauldev.sapere.core

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withMatrix
import kotlin.math.roundToInt

private const val HIGHLIGHTER_ALPHA = 100
private val LIGHTEST_HIGHLIGHTS = 0x30..0x70
private const val PATTERN_ALPHA = 51

/** Lines need more on dark paper to be as easy to see. */
private const val DARK_PATTERN_ALPHA = 90

/**
 * How light the darkest color is on dark pages, out of 255. The paper isn't
 * black so that it's different from what is around it.
 */
const val DARKEST = 30
private const val PATTERN_COLOR = 0x2196F3
private const val MARGIN_COLOR = 0xF44336

/** How large the dots of the paper are, compared to its lines. They are darker because they are small. */
private const val DOT_RADIUS = 0.65f
private const val DOT_ALPHA = 1.8f

/** For the words and numbers that are part of the paper. */
private const val PRINT_ALPHA = 150

private const val PAGE_NUMBER_ALPHA = 128
private const val PAGE_NUMBER_SIZE = 20f

internal const val PAPER = 0xFFFCFCFC.toInt()

/** The grain of the pencil can't be seen when it's smaller than this. */
private const val MIN_PENCIL_SCALE = 0.9f
private const val MIN_PENCIL_PIXELS = 3f

/**
 * Paints pages like the Flutter app does. With [invert], light and dark are
 * swapped, for the dark theme, except on pages that keep their colors. Without [hasTexture], the pencil is flat, as in
 * documents that can be enlarged.
 */
class PagePainter(
    private val assets: NoteAssets,
    private val fonts: NoteFonts,
    private val invert: Boolean,
    private val hasTexture: Boolean = true,
    /** Everything is gray, for screens without colors. */
    private val isGray: Boolean = false,
) {
    /**
     * [toCanvas] maps the page's coordinates to the ones of [canvas]. [toPixels]
     * is for the resolution of the pictures if the canvas isn't a bitmap.
     */
    fun paint(canvas: Canvas, page: PageContent, toCanvas: Matrix, toPixels: Matrix = toCanvas) = canvas.withMatrix(toCanvas) {
        val saved = saveInGrays(this)
        val bounds = RectF(0f, 0f, page.width, page.height)
        clipRect(bounds)
        val invert = inverts(page)
        if (page.backgroundImage != null) {
            drawColor(inverted(Color.WHITE, invert))
            assets.paint(this, page.backgroundImage, bounds, isBackground = true, toPixels, invert)
        } else {
            paintPaper(this, page.background, page.width, page.height, invert, fonts)
        }
        NoteTextStyle(page.background.lineHeight, fonts, invert).paint(this, page.text, page.width)
        paintContents(this, page, toPixels)
        restoreToCount(saved)
    }

    /** What is painted until the canvas is restored is gray, if this painter is. */
    private fun saveInGrays(canvas: Canvas) = if (isGray) canvas.saveLayer(null, IN_GRAYS) else canvas.save()

    private fun inverts(page: PageContent) = invert && !page.keepsColors

    /** In the corner, and only for exported pages. */
    fun paintPageNumber(canvas: Canvas, page: PageContent, number: Int, count: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(inverted(Color.BLACK, inverts(page)), PAGE_NUMBER_ALPHA)
            textSize = PAGE_NUMBER_SIZE
            textAlign = Paint.Align.RIGHT
            typeface = fonts.handwriting
        }
        canvas.drawText("$number / $count", page.width - PAGE_NUMBER_SIZE, page.height - PAGE_NUMBER_SIZE, paint)
    }

    /** Paints strokes and images on a canvas that already has the page's coordinates. */
    fun paintItems(canvas: Canvas, page: PageContent, toPixels: Matrix) {
        val saved = saveInGrays(canvas)
        paintContents(canvas, page, toPixels)
        canvas.restoreToCount(saved)
    }

    private fun paintContents(canvas: Canvas, page: PageContent, toPixels: Matrix) {
        val bounds = RectF(0f, 0f, page.width, page.height)
        val invert = inverts(page)
        for (image in page.images) assets.paint(canvas, image, bounds, isBackground = false, toPixels, invert)
        for (image in page.images) paintLink(canvas, image, invert)

        val (highlights, others) = page.strokes.partition { it.pen == Pen.Highlighter }
        paintHighlights(canvas, highlights, invert)
        paintStrokes(canvas, others, toPixels, invert)
    }

    private fun paintStrokes(canvas: Canvas, strokes: List<Stroke>, toPixels: Matrix, invert: Boolean) {
        val scale = if (hasTexture) toPixels.mapRadius(1f) else 0f
        for (stroke in strokes) {
            paint(canvas, stroke.shape, stroke.size, ink(stroke.pen, stroke.color, stroke.size, invert, scale))
        }
    }

    /** Paints the [strokes] over a [page] that is already painted. */
    fun paintMore(canvas: Canvas, page: PageContent, strokes: List<Stroke>, toCanvas: Matrix) = canvas.withMatrix(toCanvas) {
        val saved = saveInGrays(this)
        clipRect(0f, 0f, page.width, page.height)
        paintStrokes(this, strokes, toCanvas, inverts(page))
        restoreToCount(saved)
    }

    /** Each color is a layer, so that going over it twice doesn't darken it. */
    private fun paintHighlights(canvas: Canvas, strokes: List<Stroke>, invert: Boolean) {
        val layer = Paint().apply {
            alpha = HIGHLIGHTER_ALPHA
            xfermode = PorterDuffXfermode(if (invert) PorterDuff.Mode.LIGHTEN else PorterDuff.Mode.DARKEN)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((color, group) in strokes.groupBy { it.color or Color.BLACK }) {
            paint.color = inverted(if (isGray) grayHighlight(color) else color, invert)
            canvas.saveLayer(null, layer)
            for (stroke in group) (stroke.shape as? Shape.Filled)?.let { canvas.drawPath(it.path, paint) }
            canvas.restore()
        }
    }

    companion object {
        /** An empty page. */
        fun paintPaper(canvas: Canvas, background: Background, width: Float, height: Float, invert: Boolean, fonts: NoteFonts) {
            canvas.drawColor(inverted((background.color ?: PAPER) or Color.BLACK, invert))
            val step = background.lineHeight
            if (step <= 0) return
            val alpha = if (invert) DARK_PATTERN_ALPHA else PATTERN_ALPHA
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = PATTERN_COLOR or (alpha shl 24)
                strokeWidth = background.lineThickness
            }
            val margin = Paint(line).apply { color = MARGIN_COLOR or (alpha shl 24) }

            fun horizontal(y: Float, from: Float = 0f, to: Float = width) = canvas.drawLine(from, y, to, y, line)
            fun positions(from: Float, to: Float) = generateSequence(from) { it + step }.takeWhile { it < to }

            fun ink() = ColorUtils.setAlphaComponent(inverted(Color.BLACK, invert), PRINT_ALPHA)
            fun dots() {
                val dot = Paint(line).apply { this.alpha = (alpha * DOT_ALPHA).roundToInt() }
                for (y in positions(step * 2, height + 1)) {
                    for (x in positions(0f, width + 1)) canvas.drawCircle(x, y, line.strokeWidth * DOT_RADIUS, dot)
                }
            }

            when (background.pattern) {
                "college", "college-rtl", "lined" -> {
                    positions(step * 2, height).forEach { horizontal(it) }
                    if (background.pattern == "college") canvas.drawLine(step * 2, 0f, step * 2, height, margin)
                    if (background.pattern == "college-rtl") {
                        canvas.drawLine(width - step * 2, 0f, width - step * 2, height, margin)
                    }
                }
                "grid" -> {
                    positions(step * 2, height).forEach { horizontal(it) }
                    positions(0f, width).forEach { canvas.drawLine(it, step * 2, it, height, line) }
                }
                // The one of a new note, which is only a name for what it has inside
                "dots", DOT_JOURNAL -> dots()
                "eisenhower" -> paintEisenhowerMatrix(canvas, step, width, height, line, ink(), fonts)
                "franklin" -> paintFranklinDay(canvas, step, width, height, line, ink(), fonts)
                BULLET_INDEX -> paintBulletIndex(canvas, step, width, height, line)
                BULLET_FUTURE -> {
                    dots()
                    paintFutureLog(canvas, step, width, height, line)
                }
                BULLET_MONTH -> paintMonthlyLog(canvas, step, width, height, line, ink(), fonts)
                "staffs", "tablature" -> {
                    val spaces = if (background.pattern == "staffs") 4 else 5
                    val staff = step * spaces
                    var top = step * 2
                    while (top + staff < height) {
                        for (i in 0..spaces) horizontal(top + step * i, step, width - step)
                        canvas.drawLine(step, top, step, top + staff, line)
                        canvas.drawLine(width - step, top, width - step, top + staff, line)
                        top += staff + step * 3
                    }
                }
                "cornell" -> {
                    horizontal(step * 2, step, width / 2 - step / 2)
                    horizontal(step * 2, width / 2 + step / 2, width - step)
                    horizontal(step * 3, step, width - step)
                    positions(step * 5, height * 0.7f).forEach { horizontal(it, width * 0.35f, width - step) }
                }
            }
        }

        /** Takes the colors out of what is painted with it. */
        val IN_GRAYS = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }

        /** The one that [IN_GRAYS] leaves. */
        fun gray(color: Int): Int {
            val light = (0.213f * Color.red(color) + 0.715f * Color.green(color) + 0.072f * Color.blue(color)).roundToInt()
            return Color.argb(Color.alpha(color), light, light, light)
        }

        /** Dark enough to be seen on electronic ink, where a bright color is almost like the paper. */
        fun grayHighlight(color: Int): Int {
            val light = (ColorUtils.calculateLuminance(color or Color.BLACK) * 255).toInt().coerceIn(LIGHTEST_HIGHLIGHTS)
            return Color.argb(Color.alpha(color), light, light, light)
        }

        /** What to paint a stroke with when each unit of the page has [scale] pixels. */
        fun ink(pen: Pen, color: Int, size: Float, invert: Boolean, scale: Float) = Paint(Paint.ANTI_ALIAS_FLAG).also {
            it.color = visibleColor(pen, color, invert)
            if (pen == Pen.Pencil && scale >= MIN_PENCIL_SCALE && size * scale >= MIN_PENCIL_PIXELS) {
                it.color = inverted(color, invert) or Color.BLACK
                PencilTexture.applyTo(it, size)
            }
        }

        fun paint(canvas: Canvas, shape: Shape, size: Float, paint: Paint) {
            if (shape !is Shape.Filled) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = size
            }
            when (shape) {
                is Shape.Filled -> canvas.drawPath(shape.path, paint)
                is Shape.Circle -> canvas.drawCircle(shape.x, shape.y, shape.radius, paint)
                is Shape.Rectangle -> canvas.drawRoundRect(shape.bounds, size / 4, size / 4, paint)
            }
        }

        fun visibleColor(pen: Pen, color: Int, invert: Boolean): Int = when (pen) {
            // Graphite never covers the paper completely
            Pen.Pencil -> ColorUtils.blendARGB(
                inverted(Color.WHITE, invert),
                inverted(color, invert) or Color.BLACK,
                0.6f,
            )
            Pen.Highlighter -> ColorUtils.setAlphaComponent(inverted(color, invert), HIGHLIGHTER_ALPHA)
            else -> inverted(color, invert)
        }

        /** Swaps light and dark, and keeps the hue. */
        fun inverted(color: Int, invert: Boolean = true): Int {
            if (!invert) return color
            val channels = intArrayOf(Color.red(color), Color.green(color), Color.blue(color))
            val shift = 255 - channels.max() - channels.min()
            val (red, green, blue) = channels.map { DARKEST + (it + shift) * (255 - DARKEST) / 255 }
            return Color.argb(Color.alpha(color), red, green, blue)
        }
    }
}
