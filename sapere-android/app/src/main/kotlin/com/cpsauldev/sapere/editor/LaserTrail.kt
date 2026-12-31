package com.cpsauldev.sapere.editor

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.Pen

private const val LASER_COLOR = 0xFFF44336.toInt()
private const val FADE_DELAY = 2000L

/** A line of the laser pointer, which disappears at the speed at which it was drawn. */
class LaserTrail(val page: Int, private val points: FloatArray, private val times: LongArray) {
    private var fadesAt = times.last() + FADE_DELAY

    /** Nothing disappears while the person is still pointing. */
    fun postpone(now: Long) {
        fadesAt = maxOf(fadesAt, now + FADE_DELAY)
    }

    fun isGone(now: Long) = now - fadesAt >= times.last() - times.first()

    fun paint(canvas: Canvas, now: Long, paint: Paint) {
        val gone = times.count { it - times.first() < now - fadesAt }
        if (gone < times.size) paintLaser(canvas, points.copyOfRange(3 * gone, points.size), paint)
    }
}

/** A white line that glows. */
fun paintLaser(canvas: Canvas, points: FloatArray, paint: Paint) {
    val size = Tool.Laser.defaultSize
    paint.color = LASER_COLOR
    canvas.drawPath(Note.outline(Pen.Laser, size, points), paint)
    paint.color = Color.WHITE
    canvas.drawPath(Note.outline(Pen.Laser, size * 0.4f, points), paint)
}
