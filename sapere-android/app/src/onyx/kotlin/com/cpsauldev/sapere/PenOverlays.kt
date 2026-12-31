package com.cpsauldev.sapere

import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.View
import com.cpsauldev.sapere.core.Pen
import com.onyx.android.sdk.api.device.epd.EpdController
import com.onyx.android.sdk.api.device.epd.UpdateMode
import com.onyx.android.sdk.data.note.TouchPoint
import com.onyx.android.sdk.pen.RawInputCallback
import com.onyx.android.sdk.pen.TouchHelper
import com.onyx.android.sdk.pen.data.TouchPointList
import com.onyx.android.sdk.rx.RxManager
import org.lsposed.hiddenapibypass.HiddenApiBypass

private const val TAG = "PenOverlay"

/** Whether [createPenOverlay] has one for this device. */
val hasMakerPen get() = Build.BRAND.lowercase() == "onyx"

/** The one of Onyx on its devices, or null on the rest. */
fun createPenOverlay(view: View): PenOverlay? {
    if (!hasMakerPen) return null
    return try {
        // The library needs both on the newest devices
        RxManager.Builder.initAppContext(view.context.applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HiddenApiBypass.addHiddenApiExemptions("")
        OnyxPenOverlay(view)
    } catch (e: Exception) {
        Log.w(TAG, "The Onyx pen isn't available", e)
        null
    } catch (e: LinkageError) {
        Log.w(TAG, "The Onyx pen isn't available", e)
        null
    }
}

private class OnyxPenOverlay(private val view: View) : PenOverlay {
    private val helper = TouchHelper.create(view, NoCallback)
    private var isEnabled = false

    init {
        helper.openRawDrawing()
        helper.setRawDrawingEnabled(false)
    }

    override fun setArea(area: Rect, covered: List<Rect>) {
        helper.setLimitRect(area, covered)
        // It only takes the new area when it starts
        helper.setRawDrawingEnabled(false)
        helper.setRawDrawingEnabled(isEnabled)
    }

    override fun setInk(pen: Pen?, color: Int, size: Float) {
        val style = when (pen) {
            Pen.Fountain -> TouchHelper.STROKE_STYLE_NEO_BRUSH
            Pen.Ballpoint -> TouchHelper.STROKE_STYLE_PENCIL
            Pen.Pencil -> TouchHelper.STROKE_STYLE_CHARCOAL
            Pen.Highlighter -> TouchHelper.STROKE_STYLE_MARKER
            else -> null
        }
        isEnabled = style != null
        if (style != null) {
            helper.setStrokeStyle(style)
            helper.setStrokeWidth(size)
            helper.setStrokeColor(vivid(color))
        }
        helper.setRawDrawingEnabled(isEnabled)
    }

    override fun clear() {
        helper.setRawDrawingEnabled(false)
        EpdController.invalidate(view, UpdateMode.GC)
        helper.setRawDrawingEnabled(isEnabled)
    }

    override fun close() = helper.closeRawDrawing()

    /** The screen shows other colors as white or black. */
    private fun vivid(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[1] = if (hsv[1] < 0.05f) 0f else 1f
        hsv[2] = if (hsv[2] < 0.2f) 0f else 1f
        return Color.HSVToColor(hsv)
    }
}

/** The view already gets the touches from Android. */
private object NoCallback : RawInputCallback() {
    override fun onBeginRawDrawing(isShortcut: Boolean, point: TouchPoint) = Unit
    override fun onEndRawDrawing(isOutside: Boolean, point: TouchPoint) = Unit
    override fun onRawDrawingTouchPointMoveReceived(point: TouchPoint) = Unit
    override fun onRawDrawingTouchPointListReceived(points: TouchPointList) = Unit
    override fun onBeginRawErasing(isShortcut: Boolean, point: TouchPoint) = Unit
    override fun onEndRawErasing(isOutside: Boolean, point: TouchPoint) = Unit
    override fun onRawErasingTouchPointMoveReceived(point: TouchPoint) = Unit
    override fun onRawErasingTouchPointListReceived(points: TouchPointList) = Unit
}
