package com.cpsauldev.sapere.editor

import com.cpsauldev.sapere.core.Pen

val INK_COLORS = listOf(
    0xFF000000, 0xFF5F6368, 0xFF1A5FB4, 0xFFC01C28, 0xFF26A269, 0xFFE66100, 0xFF813D9C,
).map { it.toInt() }

private val GRAYS = listOf(0xFF000000, 0xFF424242, 0xFF9E9E9E, 0xFFEEEEEE, 0xFFFFFFFF).map { it.toInt() }

val HIGHLIGHTER_COLORS = listOf(0x64FFEB3B, 0x648BC34A, 0x6403A9F4, 0x64FF80AB, 0x64FF9800)

/** Electronic ink with colors makes bright ones pale. */
private val EINK_HIGHLIGHTER_COLORS = listOf(0x64C9A227, 0x645E8C4A, 0x643F7CAC, 0x64B5566E, 0x64C0703A)
private val GRAY_HIGHLIGHTER_COLORS = listOf(0x64707070, 0x64383838)

/** Opacity of what the highlighter paints, out of 255. */
const val HIGHLIGHTER_OPACITY = 0x64

/** [pen] is null for what doesn't leave a stroke. */
enum class Tool(val pen: Pen?, val defaultSize: Float, val sizes: ClosedFloatingPointRange<Float> = 1f..25f) {
    FountainPen(Pen.Fountain, 5f),
    BallpointPen(Pen.Ballpoint, 5f),
    Pencil(Pen.Pencil, 5f),
    ShapePen(Pen.Shape, 5f),
    Highlighter(Pen.Highlighter, 50f, 10f..100f),
    Eraser(null, 10f),
    Select(null, 0f),
    Text(null, 0f),
    Laser(Pen.Laser, 10f);

    companion object {
        /** They share a button, which has the one that was used last. */
        val PENS = listOf(FountainPen, BallpointPen, Pencil, ShapePen)

        /** The laser pointer is an animation, which electronic ink can't show. */
        fun available(isEink: Boolean) = if (isEink) entries - Laser else entries
    }

    /** Whether its color and size can be chosen. */
    val isPen get() = pen != null && this != Laser

    /** Whether pressing its button again shows something to choose. */
    val hasOptions get() = isPen || this == Eraser

    fun colors(isGray: Boolean, isEink: Boolean = isGray) = when {
        this == Highlighter && isGray -> GRAY_HIGHLIGHTER_COLORS
        isGray -> GRAYS
        this == Highlighter && isEink -> EINK_HIGHLIGHTER_COLORS
        this == Highlighter -> HIGHLIGHTER_COLORS
        else -> INK_COLORS
    }
}
