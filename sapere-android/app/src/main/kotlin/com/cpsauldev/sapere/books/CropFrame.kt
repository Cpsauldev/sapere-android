package com.cpsauldev.sapere.books

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.editor.ActionButton
import kotlin.math.abs

private val REACH = 28.dp
private val MIN_SIDE = 32.dp
private val HANDLE = 8.dp

/** Under it there has to be space for the buttons. */
private val BUTTONS_SPACE = 96.dp

/** The sides of a frame that follow the finger. With all of them, it moves. */
internal class Grip(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean)

/** What someone takes when they touch there. The closest side wins, so that a small frame can still be made larger. */
internal fun Rect.gripAt(at: Offset, reach: Float): Grip? {
    if (!inflate(reach).contains(at)) return null
    val left = abs(at.x - left)
    val right = abs(at.x - right)
    val top = abs(at.y - top)
    val bottom = abs(at.y - bottom)
    val grip = Grip(
        left = left <= reach && left <= right, top = top <= reach && top <= bottom,
        right = right <= reach && right < left, bottom = bottom <= reach && bottom < top,
    )
    return if (grip.left || grip.top || grip.right || grip.bottom) grip else Grip(left = true, top = true, right = true, bottom = true)
}

internal fun Rect.moved(grip: Grip, by: Offset, limits: Rect, minSide: Float): Rect {
    if (grip.left && grip.right) {
        val x = by.x.coerceIn(limits.left - left, maxOf(limits.left - left, limits.right - right))
        val y = by.y.coerceIn(limits.top - top, maxOf(limits.top - top, limits.bottom - bottom))
        return translate(x, y)
    }
    fun low(value: Float, limit: Float, other: Float) = value.coerceIn(limit, maxOf(limit, other - minSide))
    fun high(value: Float, limit: Float, other: Float) = value.coerceIn(minOf(limit, other + minSide), limit)
    return Rect(
        if (grip.left) low(left + by.x, limits.left, right) else left,
        if (grip.top) low(top + by.y, limits.top, bottom) else top,
        if (grip.right) high(right + by.x, limits.right, left) else right,
        if (grip.bottom) high(bottom + by.y, limits.bottom, top) else bottom,
    )
}

/**
 * A frame over a page of a book, to choose what to cut out of it. The functions get it in the
 * coordinates of this. It can't leave the [limits].
 */
@Composable
fun CropFrame(
    initial: Rect,
    limits: Rect,
    isEink: Boolean,
    onClose: () -> Unit,
    onAsk: (Rect) -> Unit,
    onCopy: (Rect) -> Unit,
    onSend: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    var frame by remember(initial) { mutableStateOf(initial.intersect(limits)) }
    val currentLimits by rememberUpdatedState(limits)
    val color = MaterialTheme.colorScheme.primary
    // Gray would be a pattern of dots there
    val cover = if (isEink) Color.White.copy(alpha = 0.7f) else Color.Black.copy(alpha = 0.5f)
    BackHandler(onBack = onClose)
    Box(modifier.fillMaxSize().testTag("crop")) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // The page under it doesn't move either
                    down.consume()
                    val grip = frame.gripAt(down.position, REACH.toPx()) ?: return@awaitEachGesture
                    drag(down.id) {
                        frame = frame.moved(grip, it.positionChange(), currentLimits, MIN_SIDE.toPx())
                        it.consume()
                    }
                }
            },
        ) {
            clipRect(frame.left, frame.top, frame.right, frame.bottom, ClipOp.Difference) { drawRect(cover) }
            drawRect(color, frame.topLeft, Size(frame.width, frame.height), style = Stroke(2.dp.toPx()))
            for (corner in listOf(frame.topLeft, frame.topRight, frame.bottomLeft, frame.bottomRight)) {
                drawCircle(Color.White, HANDLE.toPx() + 2.dp.toPx(), corner)
                drawCircle(color, HANDLE.toPx(), corner)
            }
        }
        val isLow = frame.bottom > limits.bottom - with(LocalDensity.current) { BUTTONS_SPACE.toPx() }
        Surface(
            Modifier.align(if (isLow) Alignment.TopCenter else Alignment.BottomCenter).padding(16.dp),
            CircleShape,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = if (isEink) 0.dp else 6.dp,
            border = if (isEink) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else null,
        ) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                ActionButton(R.drawable.ic_close, R.string.cancel, onClick = onClose)
                ActionButton(R.drawable.ic_ask_ai, R.string.ask_ai) { onAsk(frame) }
                ActionButton(R.drawable.ic_content_copy, R.string.copy) { onCopy(frame) }
                Button({ onSend(frame) }, Modifier.padding(start = 4.dp)) {
                    Icon(painterResource(R.drawable.ic_edit_document), null, Modifier.size(20.dp))
                    Text(stringResource(R.string.to_notebook), Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}
