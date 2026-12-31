package com.cpsauldev.sapere.books

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import com.cpsauldev.sapere.core.PagePainter
import kotlin.math.abs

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
            }
            MotionEvent.ACTION_MOVE -> {
                val x = abs(event.x - startX)
                // After holding the finger down, it selects text
                val isQuick = event.eventTime - startTime < ViewConfiguration.getLongPressTimeout()
                return holdsPages && isQuick && !isSelecting() && event.pointerCount == 1 && x > slop && x > abs(event.y - startY)
            }
        }
        return false
    }

    // The pages also react to a tap, which doesn't come here
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!holdsPages) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && abs(event.x - startX) > 2 * slop) onSwipe(event.x < startX)
        return true
    }

    // The web view asks for it as soon as it's touched
    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
        if (!holdsPages) super.requestDisallowInterceptTouchEvent(disallow)
    }
}
