package com.cpsauldev.sapere

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Rect
import android.util.Log
import android.view.View
import androidx.core.graphics.ColorUtils
import com.cpsauldev.sapere.core.Pen

private const val TAG = "LenovoPenOverlay"

/** The values that the system of Lenovo uses. */
private const val TOUCHES_ALSO_FOR_THE_VIEW = 2
private const val TOUCHES_ONLY_FOR_THE_VIEW = 4
private const val PRESSURE_PEN = 2

/** The one of the Lenovo Smart Paper, or null on the rest. */
fun createLenovoPenOverlay(view: View): PenOverlay? {
    if (!Eink.hasInkingMode) return null
    return try {
        LenovoPenOverlay(view)
    } catch (e: ReflectiveOperationException) {
        Log.w(TAG, "The Lenovo pen isn't available", e)
        null
    }
}

/**
 * The system of Lenovo adds a way of drawing with the pen to every view, which
 * is the one that its own notes app uses. It isn't part of Android.
 *
 * Its thread gets the touches first, draws them, and then gives them to the view.
 */
private class LenovoPenOverlay(private val view: View) : PenOverlay {
    @SuppressLint("PrivateApi")
    private val type = Class.forName("android.view.EinkPWInterface")
    private val pen: Any = View::class.java.getMethod("getPWInterFace").invoke(view)
        ?: throw NoSuchMethodException("getPWInterFace")

    /** What it draws goes when the pen is lifted, because the view already has the stroke. */
    override val leavesInk = false

    /** Not until it's ready, some time after the view appears. */
    override val isDrawing get() = call("isCurrentWriting") == true

    init {
        val boolean = Boolean::class.javaPrimitiveType!!
        invoke("enableTouchDispatch", Int::class.javaPrimitiveType!! to TOUCHES_ONLY_FOR_THE_VIEW)
        invoke("setUserRepaint", boolean to true)
        invoke("setPWBitmapInVisible", boolean to true)
        invoke("disablePenErase", boolean to true)
    }

    /** It always draws in the whole view, except in what is covered. */
    override fun setArea(area: Rect, covered: List<Rect>) {
        call("clearUnWriteRectList")
        for (button in covered) call("addUnWriteRect", Rect::class.java to button)
    }

    /** The highlighter would hide what is under it. */
    override fun canDraw(pen: Pen) = pen == Pen.Fountain || pen == Pen.Ballpoint || pen == Pen.Pencil

    override fun setInk(pen: Pen?, color: Int, size: Float) {
        val int = Int::class.javaPrimitiveType!!
        if (pen != null) {
            // The only one that the system has. The others are part of Lenovo's app.
            call("setPenType", int to PRESSURE_PEN)
            call("setPenColor", int to if (ColorUtils.calculateLuminance(color) < 0.5) Color.BLACK else color)
            call("setPenStdWidth", Float::class.javaPrimitiveType!! to size)
        }
        call("enableTouchDispatch", int to if (pen != null) TOUCHES_ALSO_FOR_THE_VIEW else TOUCHES_ONLY_FOR_THE_VIEW)
    }

    override fun clear() = Eink.refresh(view.context)

    override fun close() {
        call("enableTouchDispatch", Int::class.javaPrimitiveType!! to TOUCHES_ONLY_FOR_THE_VIEW)
    }

    private fun invoke(name: String, vararg arguments: Pair<Class<*>, Any>): Any? =
        type.getMethod(name, *arguments.map { it.first }.toTypedArray())
            .invoke(pen, *arguments.map { it.second }.toTypedArray())

    /** Writing goes on without it if another version of the system is different. */
    private fun call(name: String, vararg arguments: Pair<Class<*>, Any>) = try {
        invoke(name, *arguments)
    } catch (e: ReflectiveOperationException) {
        Log.w(TAG, "$name failed", e)
        null
    }
}
