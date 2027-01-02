package com.cpsauldev.sapere.core

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.ColorUtils
import kotlin.math.min
import org.json.JSONObject

/** Where a picture was cut out of a book. It's in the image, so it goes wherever the image goes. */
data class BookLink(
    /** The identifier of the book on the device where this was made. */
    val book: String,
    /** Identifies its text, because other devices can have the book with another identifier. */
    val content: String,
    /** What the person reads under the picture. */
    val label: String,
    /** A locator of Readium in an EPUB, or the number of the page in a PDF, like in the book itself. */
    val place: String,
    /** What was cut out of the page. Only in a PDF, because the pages of an EPUB change with the size of the text. */
    val area: RectF? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("b", book).put("c", content).put("l", label).put("p", place)
        .apply {
            if (area == null) return@apply
            put("x", area.left.toDouble()).put("y", area.top.toDouble())
            put("w", area.width().toDouble()).put("h", area.height().toDouble())
        }

    companion object {
        fun read(json: JSONObject): BookLink {
            fun number(name: String) = json.optDouble(name, 0.0).toFloat()
            val area = RectF(number("x"), number("y"), number("x") + number("w"), number("y") + number("h"))
            return BookLink(
                json.optString("b"), json.optString("c"), json.optString("l"), json.optString("p"),
                area.takeUnless { it.isEmpty },
            )
        }
    }
}

/** A part of a book to put in a note. */
class Clipping(
    /** A PNG. */
    val picture: ByteArray,
    /** How much of the width of the page it takes in the book, from 0 to 1. */
    val share: Float,
    val link: BookLink?,
)

// In the units of the page
private const val LINK_GAP = 10f
private const val LINK_HEIGHT = 50f
private const val LINK_PADDING = 18f
private const val LINK_TEXT = 25f
private const val LINK_ICON = 32f
private const val MIN_LINK_WIDTH = 320f
private const val LINK_COLOR = 0xFF4B5C92.toInt()

private const val CLIPPING_SHARE = 0.85f
private const val MIN_CLIPPING_SHARE = 0.3f

/** The part of the height of a page that a picture can take. */
private const val MAX_CLIPPING_HEIGHT = 0.7f
private const val CLIPPING_GAP = 40f

private val linkText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = LINK_TEXT }

private fun BookLink.shownLabel(image: RectF): String {
    val space = maxOf(image.width(), MIN_LINK_WIDTH) - 2 * LINK_PADDING - LINK_ICON
    // The end says where in the book it is
    return TextUtils.ellipsize(label, linkText, space, TextUtils.TruncateAt.MIDDLE).toString()
}

/** Where the link of an image is: under it. Null if it has none. */
fun NoteImage.linkBounds(): RectF? {
    val link = link ?: return null
    val width = linkText.measureText(link.shownLabel(bounds)) + 2 * LINK_PADDING + LINK_ICON
    val top = bounds.bottom + LINK_GAP
    return RectF(bounds.left, top, bounds.left + width, top + LINK_HEIGHT)
}

internal fun paintLink(canvas: Canvas, image: NoteImage, invert: Boolean) {
    val bounds = image.linkBounds() ?: return
    val color = PagePainter.inverted(LINK_COLOR, invert)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = PagePainter.inverted(PAPER, invert) }
    val round = bounds.height() / 2
    canvas.drawRoundRect(bounds, round, round, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1.5f
    paint.color = ColorUtils.setAlphaComponent(color, 0x80)
    canvas.drawRoundRect(bounds, round, round, paint)

    // Two links of a chain
    paint.color = color
    paint.strokeWidth = 2.5f
    val left = bounds.left + LINK_PADDING
    val middle = bounds.centerY()
    for (start in listOf(left, left + 9f)) canvas.drawRoundRect(start, middle - 6, start + 15, middle + 6, 6f, 6f, paint)

    val text = TextPaint(linkText).apply { this.color = color }
    val baseline = middle - (text.ascent() + text.descent()) / 2
    canvas.drawText(image.link!!.shownLabel(image.bounds), left + LINK_ICON, baseline, text)
}

/** How far down something is on a page. */
private fun Note.usedHeight(page: Int, fonts: NoteFonts): Float {
    val content = page(page)
    val all = Selection(content.strokes.map { it.id }.toSet(), content.images.map { it.id }.toSet())
    val links = content.images.mapNotNull { it.linkBounds()?.bottom }
    val hasText = content.text.any { line -> line.runs.any { it.text.isNotBlank() } }
    val text = if (hasText) NoteTextStyle(content.background.lineHeight, fonts, invert = false).height(content.text, content.width) else 0f
    return maxOf(bounds(page, all)?.bottom ?: 0f, links.maxOrNull() ?: 0f, text)
}

/**
 * Puts a picture of a book, which is in the file number [asset], after what there is on a page, or
 * on a new page if it doesn't fit there. Returns where it is.
 */
fun Note.addClipping(after: Int, asset: Int, clipping: Clipping, fonts: NoteFonts): Pair<Int, Selection>? {
    val (width, height) = measureImage(clipping.picture, isSvg = false) ?: return null

    fun size(page: Int): Float {
        val wanted = pageWidth(page) * CLIPPING_SHARE * clipping.share.coerceIn(MIN_CLIPPING_SHARE, 1f)
        return min(wanted / width, pageHeight(page) * MAX_CLIPPING_HEIGHT / height)
    }
    val link = if (clipping.link == null) 0f else LINK_GAP + LINK_HEIGHT
    var page = after.coerceIn(0, pageCount - 1)
    val lineHeight = background.lineHeight
    // Under the first line, where titles usually are
    var top = maxOf(2 * lineHeight, usedHeight(page, fonts)) + CLIPPING_GAP
    if (hasBackgroundImage(page) || top + height * size(page) + link > pageHeight(page)) {
        page++
        if (page >= pageCount || !page(page).isBlank) insertPage(page)
        top = 2 * lineHeight + CLIPPING_GAP
    }
    val scale = size(page)
    val left = (pageWidth(page) * (1 - CLIPPING_SHARE) / 2).coerceAtLeast(2 * lineHeight + 8)
        .coerceAtMost(pageWidth(page) - width * scale)
    val bounds = RectF(left, top, left + width * scale, top + height * scale)
    return page to addImage(page, asset, ".png", width, height, bounds, clipping.link)
}
