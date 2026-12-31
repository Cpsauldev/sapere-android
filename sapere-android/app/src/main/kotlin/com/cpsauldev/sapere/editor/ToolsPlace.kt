package com.cpsauldev.sapere.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.Settings
import com.cpsauldev.sapere.core.Note

val TOOLS_BUTTON_SIZE = 56.dp

/** Between the tools and the edges of the page. */
val TOOLS_EDGE = 8.dp

/** Of each button of the bar. */
val BUTTON_HEIGHT = 40.dp
val BAR_PADDING = 4.dp

val PAGE_BAR_HEIGHT = 40.dp
private val PAGE_BAR_WIDTH = 156.dp

/** The height of the bar over and under the round button. A part that isn't there has none. */
private data class BarShape(val above: Dp, val below: Dp)

/**
 * Where the round button and its bar are inside [area]. They move together. How the bar is
 * placed around the button is decided when it opens, so that moving it doesn't change it.
 */
class ToolsPlace private constructor(
    private val settings: Settings,
    private val area: IntSize,
    private val density: Density,
    /** Null if the bar is folded. */
    private val shape: BarShape?,
) {
    private val space = density.run {
        val size = (TOOLS_BUTTON_SIZE + TOOLS_EDGE * 2).toPx()
        Offset((area.width - size).coerceAtLeast(1f), (area.height - size).coerceAtLeast(1f))
    }
    private val saved get() = Offset(settings.toolsX * space.x, settings.toolsY * space.y)
    private var dragged by mutableStateOf<Offset?>(null)

    /** The space at the left of the button and over it, without [TOOLS_EDGE]. In pixels. */
    // Electronic ink can't follow the finger, so there it jumps when it's released
    val position get() = dragged.takeIf { !settings.isEink } ?: saved

    val left get() = density.run { position.x.toDp() }
    val above get() = density.run { position.y.toDp() }
    val below get() = density.run { (space.y - position.y).toDp() }
    val isAtLeft get() = position.x < space.x / 2

    /** From the nearest side of the page to the button. */
    val aside get() = density.run { minOf(position.x, space.x - position.x).toDp() }

    val barAbove get() = shape?.above ?: 0.dp
    val barBelow get() = shape?.below ?: 0.dp

    /** The left and the width of the bar of the pages: in the middle, or as near as the tools allow. */
    fun pageBar(): Pair<Dp, Dp> {
        val end = density.run { area.width.toDp() } - TOOLS_EDGE
        val middle = (end + TOOLS_EDGE - PAGE_BAR_WIDTH) / 2
        // With their margins
        val toolsStart = left
        val toolsEnd = left + TOOLS_BUTTON_SIZE + TOOLS_EDGE * 2
        val isFree = below - barBelow >= PAGE_BAR_HEIGHT + TOOLS_EDGE || toolsEnd <= middle || toolsStart >= middle + PAGE_BAR_WIDTH
        return when {
            isFree -> middle to PAGE_BAR_WIDTH
            isAtLeft -> toolsEnd to minOf(PAGE_BAR_WIDTH, end - toolsEnd)
            else -> minOf(PAGE_BAR_WIDTH, toolsStart - TOOLS_EDGE).let { toolsStart - it to it }
        }
    }

    fun startDrag() {
        dragged = saved
    }

    /** The whole bar stays on the page. */
    fun drag(amount: Offset) {
        val top = density.run { barAbove.toPx() }.coerceAtMost(space.y)
        val bottom = (space.y - density.run { barBelow.toPx() }).coerceAtLeast(top)
        dragged = dragged?.plus(amount)?.run { Offset(x.coerceIn(0f, space.x), y.coerceIn(top, bottom)) }
    }

    fun endDrag(isMoved: Boolean) {
        val end = dragged
        dragged = null
        if (!isMoved || end == null) return
        settings.toolsX = end.x / space.x
        settings.toolsY = end.y / space.y
    }

    companion object {
        /** [first] and [last] are how many buttons there are before and after the place where the bar can be divided. */
        @Composable
        fun remember(settings: Settings, note: Note, area: IntSize, isOpen: Boolean, first: Int, last: Int): ToolsPlace {
            val density = LocalDensity.current
            return remember(settings, note, area, density, first, last, isOpen) {
                val folded = ToolsPlace(settings, area, density, shape = null)
                if (isOpen) ToolsPlace(settings, area, density, shape(folded.above, folded.below, first, last)) else folded
            }
        }

        private fun shape(above: Dp, below: Dp, first: Int, last: Int): BarShape {
            val firstHeight = BUTTON_HEIGHT * first + BAR_PADDING * 2
            val lastHeight = if (last == 0) 0.dp else BUTTON_HEIGHT * last + BAR_PADDING * 2
            val height = firstHeight + lastHeight
            // The position is saved as a fraction, which isn't exact
            fun Dp.fits(space: Dp) = this <= space + 0.5.dp
            return when {
                height.fits(above) -> BarShape(height, 0.dp)
                height.fits(below) -> BarShape(0.dp, height)
                firstHeight.fits(above) && lastHeight.fits(below) -> BarShape(firstHeight, lastHeight)
                // It scrolls
                above >= below -> BarShape(above, 0.dp)
                else -> BarShape(0.dp, below)
            }
        }
    }
}
