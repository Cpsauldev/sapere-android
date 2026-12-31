package com.cpsauldev.sapere

import android.graphics.Rect
import com.cpsauldev.sapere.core.Pen

/**
 * Draws what the pen writes straight on the screen, faster than the app can.
 *
 * It's only for what is being written. The app still gets every touch.
 */
interface PenOverlay {
    /** Whether what it has drawn stays on the screen until [clear]. */
    val leavesInk get() = true

    /** Whether it's drawing the current stroke, so that the app doesn't have to. */
    val isDrawing get() = true

    /** Whether it can draw with [pen]. If not, the app does. */
    fun canDraw(pen: Pen) = pen != Pen.Shape && pen != Pen.Laser

    /** The part of the view where it draws, except the parts that are [covered] by buttons. */
    fun setArea(area: Rect, covered: List<Rect>)

    /** How the next stroke looks, or null to not draw. [size] is in pixels. */
    fun setInk(pen: Pen?, color: Int, size: Float)

    /** Removes what it has drawn, which flashes the screen. */
    fun clear()

    fun close()
}
