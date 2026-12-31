package com.cpsauldev.sapere.books

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import kotlinx.coroutines.delay

// How the books arrive at their list. Nothing here moves on electronic ink.

/** Between a book and the next one, in milliseconds. */
private const val APPEARING_DELAY = 55L

/** The ones after this one appear together. */
private const val APPEARING_COUNT = 8

/** How much of a cover is seen before its book is here. */
private const val COVER_ALPHA = 0.28f

/** On each side, for the button to add books and as much on the other side. */
private val STATUS_MARGIN = 88.dp

@Composable
internal fun isEink() = Settings.of(LocalContext.current).isEink

private val placement = spring(stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)

/** Where an item was the last time. */
private class Place(var index: Int, var columns: Int, var jumps: Int = 0)

/**
 * Makes space for others without a jump. A book that changes to another row
 * and column fades in there, instead of crossing over the others.
 */
@Composable
internal fun Modifier.moving(scope: LazyGridItemScope, index: Int = 0, columns: Int = 1): Modifier {
    if (isEink()) return this
    val place = remember { Place(index, columns) }
    val jumps = place.columns == columns && index / columns.coerceAtLeast(1) != place.index / columns.coerceAtLeast(1) &&
        index % columns.coerceAtLeast(1) != place.index % columns.coerceAtLeast(1)
    if (jumps) place.jumps++
    place.index = index
    place.columns = columns
    val count = place.jumps
    val alpha = remember(count) { Animatable(if (count == 0) 1f else 0f) }
    LaunchedEffect(alpha) { alpha.animateTo(1f, tween(300)) }
    return with(scope) { animateItem(placementSpec = if (jumps) null else placement) }.graphicsLayer { this.alpha = alpha.value }
}

/** One after another, the first time that they're on the screen. */
@Composable
internal fun Modifier.appearing(arriving: ArrivingBook?, index: Int): Modifier {
    if (isEink()) return this
    val shown = remember { Animatable(if (arriving?.isShown == false) 0f else 1f) }
    LaunchedEffect(shown) {
        if (arriving == null || arriving.isShown) return@LaunchedEffect
        arriving.isShown = true
        delay(APPEARING_DELAY * index.coerceAtMost(APPEARING_COUNT))
        shown.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 300f))
    }
    return graphicsLayer {
        alpha = (shown.value * 1.4f).coerceIn(0f, 1f)
        scaleX = 0.8f + 0.2f * shown.value
        scaleY = scaleX
    }
}

/** Grows for a moment when the book is here. */
@Composable
internal fun Modifier.landing(isArriving: Boolean): Modifier {
    if (isEink()) return this
    val size = remember { Animatable(1f) }
    val start = remember { isArriving }
    LaunchedEffect(isArriving) {
        if (isArriving || !start) return@LaunchedEffect
        size.animateTo(1.07f, tween(140))
        size.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 400f))
    }
    return graphicsLayer {
        scaleX = size.value
        scaleY = size.value
    }
}

/** The place of a book that isn't here yet. */
@Composable
internal fun Modifier.waiting(isWaiting: Boolean): Modifier {
    if (!isWaiting || isEink()) return this
    val color = MaterialTheme.colorScheme.surface
    val shade by rememberInfiniteTransition().animateFloat(0f, 0.4f, infiniteRepeatable(tween(750), RepeatMode.Reverse))
    return drawWithContent {
        drawRect(color, alpha = shade)
        drawContent()
    }
}

/** The cover gets its colors from the bottom to the top as the book arrives. */
@Composable
internal fun Modifier.filling(arriving: ArrivingBook?): Modifier {
    if (isEink()) return this
    val progress by animateFloatAsState(if (arriving == null) 1f else arriving.progress, tween(250))
    val shown = remember { Animatable(0f) }
    LaunchedEffect(shown) { shown.animateTo(1f, tween(300)) }
    return graphicsLayer { alpha = shown.value }.drawWithContent {
        val top = size.height * (1 - progress)
        if (top > 0) clipRect(bottom = top) {
            val content = this@drawWithContent
            drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, top), Paint().apply { alpha = COVER_ALPHA })
            content.drawContent()
            drawContext.canvas.restore()
        }
        clipRect(top = top) { this@drawWithContent.drawContent() }
    }
}

/** How many books are here of the ones that are arriving, next to the button to add more. */
@Composable
internal fun ArrivalStatus(store: BookStore) {
    val isImport = store.imports.count != null
    val arrivals = if (isImport) store.imports else store.received
    val current = arrivals.count
    // It's still there while it goes away
    val last = remember { arrayOf(false to ArrivalCount(0, 1)) }
    if (current != null) last[0] = isImport to current
    val (isLastImport, count) = last[0]
    if (isEink()) {
        if (current != null) Status(isLastImport, count, null)
        return
    }
    val steps = count.done + arrivals.books.fold(0f) { sum, book -> sum + book.progress }
    val progress by animateFloatAsState((steps / count.total).coerceIn(0f, 1f))
    AnimatedVisibility(
        current != null,
        enter = fadeIn() + scaleIn(initialScale = 0.85f) + slideInVertically { it },
        exit = fadeOut() + scaleOut(targetScale = 0.85f) + slideOutVertically { it },
    ) { Status(isLastImport, count) { progress } }
}

/** [progress] is null on electronic ink, which only changes with each book. */
@Composable
private fun Status(isImport: Boolean, count: ArrivalCount, progress: (() -> Float)?) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.padding(horizontal = STATUS_MARGIN).padding(bottom = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
        shape = CircleShape,
        color = if (progress == null) colors.surface else colors.surfaceContainerHigh,
        shadowElevation = if (progress == null) 0.dp else 6.dp,
        border = if (progress == null) BorderStroke(2.dp, colors.outline) else null,
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 14.dp, end = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (count.isFinished) {
                Icon(painterResource(R.drawable.ic_check), null, tint = colors.primary)
            } else if (progress != null) {
                CircularProgressIndicator(progress, Modifier.size(24.dp), strokeWidth = 3.dp, trackColor = colors.outlineVariant)
            }
            Text(
                when {
                    count.isFinished ->
                        pluralStringResource(if (isImport) R.plurals.books_added else R.plurals.books_received, count.total, count.total)
                    // The one that is arriving now
                    else -> stringResource(if (isImport) R.string.adding_books else R.string.receiving_books, count.done + 1, count.total)
                },
                style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
