package com.cpsauldev.sapere.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.PageContent
import com.cpsauldev.sapere.core.PagePainter
import com.cpsauldev.sapere.core.Selection
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A page, or part of it, as it was at some [revision]. */
class Picture(
    val page: Int,
    val area: RectF,
    val scale: Float,
    val revision: Long,
    val hidden: Hidden?,
    val content: PageContent,
    val bitmap: Bitmap,
)

/** What isn't painted with the rest of a page, because it's being moved or edited over it. */
class Hidden(val page: Int, private val selection: Selection? = null, private val hasText: Boolean = false) {
    fun remove(content: PageContent): PageContent {
        val rest = if (selection != null) content.without(selection) else content
        return if (hasText) rest.withoutText() else rest
    }
}

/**
 * Paints pages in the background. Meanwhile the previous picture stays on
 * screen, so writing never waits for a page with a lot in it.
 *
 * Everything here runs on the main thread, except the painting.
 */
class PageRenderer(
    scope: CoroutineScope,
    private val note: Note,
    private val painter: PagePainter,
    private val onPainted: () -> Unit,
) {
    private val pages = HashMap<Int, Picture>()
    private val details = HashMap<Int, Picture>()

    /** Applies to the next request. */
    var hidden: Hidden? = null

    private class Request(val page: Int, val area: RectF, val scale: Float, val isDetail: Boolean)

    private var wanted = listOf<Request>()
    private val changes = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (change in changes) {
                while (!note.isClosed) {
                    val request = wanted.firstOrNull { !isDone(it) } ?: break
                    paint(request)
                }
            }
        }
    }

    fun picture(page: Int): Picture? = pages[page]

    /** The zoomed in part of the page. */
    fun detail(page: Int): Picture? = details[page]

    /** Asks for whole pages at their size without zoom, the most urgent first, and for parts of some of them. */
    fun request(pages: List<Int>, camera: Camera, detailAreas: Map<Int, RectF>) {
        wanted = buildList {
            for ((page, area) in detailAreas) add(Request(page, area, camera.fit(page) * camera.zoom, isDetail = true))
            for (page in pages) {
                val (width, height) = camera.pages[page]
                add(Request(page, RectF(0f, 0f, width, height), camera.fit(page), isDetail = false))
            }
        }
        this.pages.keys.retainAll(pages.toSet())
        if (detailAreas.isEmpty() && camera.zoom == MIN_ZOOM) details.clear()
        // The previous one of a page stays while it moves, but not once others are shown
        details.keys.retainAll(camera.shownPages.toSet())
        changes.trySend(Unit)
    }

    private fun isDone(request: Request): Boolean {
        val picture = pictures(request)[request.page] ?: return false
        return picture.revision == note.revision(request.page) &&
            picture.hidden == hiddenOn(request.page) &&
            picture.scale == request.scale && picture.area == request.area
    }

    private fun pictures(request: Request) = if (request.isDetail) details else pages

    private fun hiddenOn(page: Int) = hidden?.takeIf { it.page == page }

    private suspend fun paint(request: Request) {
        val revision = note.revision(request.page)
        val hidden = hiddenOn(request.page)
        val previous = pictures(request)[request.page]?.takeIf {
            it.area == request.area && it.scale == request.scale && it.hidden == null && hidden == null
        }
        val (content, bitmap) = withContext(painting) {
            val content = try {
                note.page(request.page).let { hidden?.remove(it) ?: it }
            } catch (_: IllegalStateException) {
                // Closed in the meantime
                return@withContext null
            }
            val toPixels = Matrix().apply {
                setTranslate(-request.area.left, -request.area.top)
                postScale(request.scale, request.scale)
            }
            // While writing, only the last stroke is missing. The previous picture is on screen, so it can't change.
            val added = previous?.let { content.strokesAfter(it.content) }
            if (added != null) {
                val copy = previous.bitmap.copy(Bitmap.Config.ARGB_8888, true)
                painter.paintMore(Canvas(copy), content, added, toPixels)
                return@withContext content to copy
            }
            val bitmap = createBitmap(
                ceil(request.area.width() * request.scale).toInt().coerceAtLeast(1),
                ceil(request.area.height() * request.scale).toInt().coerceAtLeast(1),
            )
            painter.paint(Canvas(bitmap), content, toPixels)
            content to bitmap
        } ?: return
        val picture = Picture(request.page, request.area, request.scale, revision, hidden, content, bitmap)
        pictures(request)[request.page] = picture
        onPainted()
    }

    private companion object {
        /** One page at a time: the images can't be read from several threads. */
        val painting = Dispatchers.Default.limitedParallelism(1)
    }
}
