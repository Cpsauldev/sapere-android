package com.cpsauldev.sapere.editor

import android.graphics.Matrix
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

const val MIN_ZOOM = 1f
const val MAX_ZOOM = 10f

/** Dragging the next page this far, as a fraction of the screen, turns to it. */
private const val TURN_DISTANCE = 0.25f

/** Two pages are only shown together if they are at least this large, compared to one alone. */
private const val MIN_PAIR_FIT = 0.75f

/** How much taller than the screen a page can be to still use all of its width. */
private const val WIDTH_FIT_SLACK = 1.3f

/**
 * Where the pages are on the screen.
 *
 * Pages are side by side like in a book, each in the middle of a space as big
 * as the screen. At a [zoom] of 1 the whole page fits, or its width if [fitsWidth]. A page that is larger
 * than the screen can be moved up to its edges, and one that is smaller stays
 * centered.
 *
 * On a wide screen there can be two pages in each space, as in an open book.
 * They move and zoom together, and one of them is the current [page].
 */
class Camera {
    var width = 0f
        private set
    var height = 0f
        private set

    /** The width and height of each page. */
    var pages: List<Pair<Float, Float>> = emptyList()
        set(value) {
            field = value
            page = page.coerceIn(0, max(value.lastIndex, 0))
            isPaired = allowsPairs && canPair()
            clamp()
        }

    /** Shows two pages together where they fit well. */
    var allowsPairs = false
        set(value) {
            if (field == value) return
            keepingMiddle(width, height) { field = value }
        }

    /** Whether there are two pages in each space now. */
    private var isPaired = false

    /** The one that is being edited. */
    var page = 0
        private set
    var zoom = 1f
        private set

    /** Where the top left corner of what is in the space of [page] is. */
    var left = 0f
        private set
    var top = 0f
        private set

    val isReady get() = width > 0 && height > 0 && pages.isNotEmpty()

    /** Pages aren't shown larger than this until zoomed in. */
    var maxFit = Float.MAX_VALUE

    /**
     * Whether a page that is a bit taller than the screen moves up and down, instead of
     * having margins at the sides.
     */
    var fitsWidth: (page: Int) -> Boolean = { false }

    /** A page fits in this height, even if there is less now. */
    private var fitHeight = 0f

    /** The pages that are in the same space as [page]. */
    private fun spread(page: Int): IntRange {
        if (!isPaired) return page..page
        val first = page - page % 2
        return first..min(first + 1, pages.lastIndex)
    }

    /** The current page and the one that is next to it, if there are two. */
    val shownPages get() = spread(page)

    /** The first page after the ones that are shown, or null if there isn't any. */
    val nextPage get() = (shownPages.last + 1).takeIf { it <= pages.lastIndex }

    /** The first of the pages before the ones that are shown, or null if there aren't any. */
    val previousPage get() = (shownPages.first - 1).takeIf { it >= 0 }?.let { spread(it).first }

    /** The pages that are shown, and then the ones that can come into view by turning. */
    val nearbyPages get() = shownPages + listOfNotNull(nextPage, previousPage).flatMap(::spread)

    /** How many times to turn to get from the current page to [page]. Negative if it's before. */
    fun turnsTo(page: Int) = if (isPaired) page / 2 - this.page / 2 else page - this.page

    private fun widthOf(spread: IntRange) = spread.sumOf { pages[it].first.toDouble() }.toFloat()
    private fun heightOf(spread: IntRange) = spread.maxOf { pages[it].second }

    /** Whether two pages can be together on this screen, also if they aren't allowed. */
    val fitsPairs get() = isReady && canPair()

    /** Whether most pages are almost as large in pairs as alone. Slides for example aren't. */
    private fun canPair(): Boolean {
        if (pages.size < 2 || width <= fitHeight) return false
        val fitting = pages.count { (pageWidth, pageHeight) ->
            val alone = minOf(width / pageWidth, fitHeight / pageHeight, maxFit)
            minOf(width / 2 / pageWidth, alone) >= MIN_PAIR_FIT * alone
        }
        return 2 * fitting > pages.size
    }

    /** Pixels for each unit of a page without zoom. */
    fun fit(page: Int): Float {
        val spread = spread(page)
        // The last page can be alone, and is as large as the others
        val space = if (isPaired && spread.first == spread.last) width / 2 else width
        val fitWidth = space / widthOf(spread)
        val height = heightOf(spread) * fitWidth
        val isBitTaller = !isPaired && height > fitHeight + 0.5f && height <= fitHeight * WIDTH_FIT_SLACK
        return minOf(fitWidth, if (isBitTaller && fitsWidth(page)) fitWidth else fitHeight / heightOf(spread), maxFit)
    }

    fun resize(width: Float, height: Float, fitHeight: Float = height) {
        keepingMiddle(width, height) { this.fitHeight = fitHeight }
    }

    /**
     * The same part of the page stays in the middle after a [change], or in its place if there is
     * only more or less below.
     */
    private inline fun keepingMiddle(width: Float, height: Float, change: () -> Unit) {
        val middle = if (isReady) pointOnPage(this.width / 2, this.height / 2) else null
        val previousWidth = this.width
        val previousScale = if (isReady) scale else 0f
        val wasPaired = isPaired
        this.width = width
        this.height = height
        change()
        isPaired = allowsPairs && canPair()
        if (!isReady) return
        if (middle != null && (width != previousWidth || scale != previousScale || isPaired != wasPaired)) {
            val bounds = bounds(page)
            left += width / 2 - bounds.left - middle.first * scale
            top += height / 2 - bounds.top - middle.second * scale
        }
        clamp()
    }

    /** What decides [fit] changed. */
    fun refit() = clamp()

    /** Pixels for each unit of the current page. */
    val scale get() = fit(page) * zoom

    fun bounds(page: Int): RectF {
        val (pageWidth, pageHeight) = pages[page]
        val scale = fit(page) * zoom
        val spread = spread(page)
        val spreadHeight = heightOf(spread) * scale
        val isShown = page in shownPages
        val spreadTop = if (isShown) top else max((height - spreadHeight) / 2, 0f)
        val pageLeft = (if (isShown) left else leftOf(page)) + widthOf(spread.first..<page) * scale
        val pageTop = spreadTop + (spreadHeight - pageHeight * scale) / 2
        return RectF(pageLeft, pageTop, pageLeft + pageWidth * scale, pageTop + pageHeight * scale)
    }

    /** What [left] would be for a page that isn't shown, if it were turned to from where it is now. */
    fun leftOf(page: Int): Float {
        // The middle of its space, which is as far as the zoom makes it
        val middle = left + widthOf(shownPages) * scale / 2 + turnsTo(page) * width * zoom
        return middle - widthOf(spread(page)) * fit(page) * zoom / 2
    }

    fun toScreen(page: Int) = Matrix().apply {
        val bounds = bounds(page)
        val scale = fit(page) * zoom
        setScale(scale, scale)
        postTranslate(bounds.left, bounds.top)
    }

    /** The position on the current page of a point of the screen. */
    fun pointOnPage(x: Float, y: Float) = bounds(page).let { Pair((x - it.left) / scale, (y - it.top) / scale) }

    /** Shows [page] from the top, at the same horizontal position and zoom. */
    fun jumpTo(page: Int, fromBottom: Boolean = false) {
        if (!isReady) {
            this.page = page.coerceAtLeast(0)
            return
        }
        val target = page.coerceIn(pages.indices)
        if (target in shownPages) {
            this.page = target
        } else {
            val offset = left - centeredLeft(this.page)
            this.page = target
            left = centeredLeft(target) + offset
            top = if (fromBottom) -Float.MAX_VALUE else Float.MAX_VALUE
        }
        clamp()
    }

    fun moveTo(left: Float, top: Float) {
        this.left = left
        this.top = top
    }

    /** Drags the page. If [turning], the pages next to it can come into view. */
    fun pan(x: Float, y: Float, turning: Boolean) {
        left += x
        top += y
        clamp(if (turning) width else 0f)
    }

    /** Zooms around a point of the screen. */
    fun zoomTo(zoom: Float, x: Float, y: Float) {
        val next = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        left = x - (x - left) * next / this.zoom
        top = y - (y - top) * next / this.zoom
        this.zoom = next
        clamp()
    }

    /** How far the page is dragged past its edge. Positive to the right. */
    val overscroll get() = left - left.coerceIn(horizontalLimits())

    /**
     * The page to turn to at the end of a drag, which can be the same.
     * [velocity] is null if it wasn't fast.
     */
    fun pageAfterDrag(velocity: Float?): Int {
        val overscroll = overscroll
        if (abs(overscroll) < 0.5f) return page
        val turns = if (velocity != null) velocity * overscroll > 0 else abs(overscroll) > width * TURN_DISTANCE
        return (if (overscroll > 0) previousPage else nextPage).takeIf { turns } ?: page
    }

    /** Whether there is more of the page past the edge of the screen. */
    fun canPan(x: Float, y: Float): Boolean {
        val horizontal = horizontalLimits()
        val vertical = verticalLimits()
        return x > 0 && left < horizontal.endInclusive - 0.5f || x < 0 && left > horizontal.start + 0.5f ||
            y > 0 && top < vertical.endInclusive - 0.5f || y < 0 && top > vertical.start + 0.5f
    }

    fun horizontalLimits() = limits(widthOf(shownPages) * scale, width)
    fun verticalLimits() = limits(heightOf(shownPages) * scale, height)

    private fun centeredLeft(page: Int) = (width - widthOf(spread(page)) * fit(page) * zoom) / 2

    private fun clamp(overscroll: Float = 0f) {
        if (!isReady) return
        val horizontal = horizontalLimits()
        val previous = if (previousPage != null) overscroll else 0f
        val next = if (nextPage != null) overscroll else 0f
        left = left.coerceIn(horizontal.start - next, horizontal.endInclusive + previous)
        top = top.coerceIn(verticalLimits())
    }

    private fun limits(length: Float, space: Float): ClosedFloatingPointRange<Float> {
        val spare = space - length
        return if (spare >= 0) spare / 2..spare / 2 else spare..0f
    }
}
