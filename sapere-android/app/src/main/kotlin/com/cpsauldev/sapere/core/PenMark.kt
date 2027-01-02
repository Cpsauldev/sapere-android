package com.cpsauldev.sapere.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/** What the person means with a line of the pen on a book. */
enum class PenMark { Along, Around }

/** How far a line around something can be from closing, compared to its size. */
private const val LOOP_GAP = 0.4f

/** A line around something turns the whole way, more or less. */
private const val LOOP_TURN = 1.3 * PI

/** Smaller, a line that comes and goes over some words could be one around them. */
private const val MIN_LOOP_SIDE = 16f

/** Whether a line goes over words or around something. [points] has the x and y of each one, and [density] the pixels in a dp. */
fun penMark(points: FloatArray, density: Float): PenMark {
    val x = points.filterIndexed { index, _ -> index % 2 == 0 }
    val y = points.filterIndexed { index, _ -> index % 2 == 1 }
    if (x.size < 3) return PenMark.Along
    val width = x.max() - x.min()
    val height = y.max() - y.min()
    if (min(width, height) < MIN_LOOP_SIDE * density) return PenMark.Along
    // The hand often goes on a bit after closing it
    val half = x.size / 2
    fun gap(from: Int, to: IntRange) = to.minOf { hypot(x[it] - x[from], y[it] - y[from]) }
    if (min(gap(0, half..x.lastIndex), gap(x.lastIndex, 0..half)) > LOOP_GAP * hypot(width, height)) return PenMark.Along

    // Far enough from each other, the hand doesn't shake
    val step = hypot(width, height) / 12
    val kept = mutableListOf(0)
    for (i in x.indices) if (hypot(x[i] - x[kept.last()], y[i] - y[kept.last()]) >= step) kept += i
    val directions = kept.zipWithNext { a, b -> atan2(y[b] - y[a], x[b] - x[a]).toDouble() }
    val turned = directions.zipWithNext { a, b ->
        val turn = b - a
        if (turn > PI) turn - 2 * PI else if (turn < -PI) turn + 2 * PI else turn
    }.sum()
    return if (abs(turned) >= LOOP_TURN) PenMark.Around else PenMark.Along
}
