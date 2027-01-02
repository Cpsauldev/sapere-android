package com.cpsauldev.sapere.core

import android.graphics.RectF
import android.os.ParcelFileDescriptor
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfiumCore
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/** The places of the letters are whole numbers, so they're asked for on a larger page. */
private const val PRECISION = 16

/** The most that a finger or a pen can be from a letter, in heights of the letter. */
private const val REACH = 0.8f

/**
 * The text of a page of a PDF, in the order in which it's read. There's a box
 * for each letter, or null for the spaces and line breaks that aren't written
 * in the PDF.
 */
class PageText(val text: String, private val boxes: List<RectF?>) {
    /** Where the parts of a range are: one for each line. */
    fun lines(range: IntRange): List<RectF> {
        val lines = mutableListOf<RectF>()
        for (index in range) {
            val box = boxes[index] ?: continue
            val line = lines.lastOrNull()
            val overlap = if (line == null) 0f else min(line.bottom, box.bottom) - max(line.top, box.top)
            if (line != null && overlap > min(line.height(), box.height()) / 2) line.union(box) else lines += RectF(box)
        }
        return lines
    }

    /** The word that is there, or null. */
    fun wordAt(x: Float, y: Float): IntRange? {
        val index = nearest(x, y) ?: return null
        return wordAround(index)
    }

    /** The word that a letter is in, or null if it isn't a letter. */
    fun wordAround(index: Int): IntRange? {
        if (!text[index].isPartOfWord) return null
        var first = index
        var last = index
        while (first > 0 && text[first - 1].isPartOfWord) first--
        while (last < text.lastIndex && text[last + 1].isPartOfWord) last++
        return first..last
    }

    /** From the first letter in an area to the last one, or null if there aren't any. */
    fun inside(area: RectF): IntRange? {
        fun isInside(index: Int) = boxes[index]?.let { area.contains(it.centerX(), it.centerY()) } == true
        val first = text.indices.firstOrNull(::isInside) ?: return null
        return first..text.indices.last(::isInside)
    }

    /** What a line from one point to another goes over, or null if it doesn't start and end at the text. */
    fun between(startX: Float, startY: Float, endX: Float, endY: Float): IntRange? {
        val start = nearest(startX, startY) ?: return null
        val end = nearest(endX, endY) ?: return null
        return min(start, end)..max(start, end)
    }

    fun read(range: IntRange) = text.substring(range).replace(Regex("[\\r\\n]+"), "\n").trim()

    private fun nearest(x: Float, y: Float): Int? {
        var nearest: Int? = null
        var shortest = Float.MAX_VALUE
        boxes.forEachIndexed { index, box ->
            if (box == null) return@forEachIndexed
            val beside = max(max(box.left - x, x - box.right), 0f)
            val above = max(max(box.top - y, y - box.bottom), 0f)
            val reach = REACH * max(box.height(), box.width())
            // The line matters more than the letter
            val distance = beside + 4 * above
            if (beside <= reach && above <= reach && distance < shortest) {
                nearest = index
                shortest = distance
            }
        }
        return nearest
    }

    private val Char.isPartOfWord get() = isLetterOrDigit() || this in "'’-\u00AD" || Character.getType(this) == Character.NON_SPACING_MARK.toInt()
}

/** Reads the text of a PDF. Android can only do it since version 15. */
class PdfText private constructor(private val document: PdfDocument) : Closeable {
    val pageCount = document.getPageCount()

    /** Its boxes are in the coordinates of [bounds], which is where the page is. */
    fun read(page: Int, bounds: (width: Float, height: Float) -> RectF): PageText = (document.openPage(page) ?: throw IOException("There isn't a page $page")).use { pdf ->
        val width = pdf.getPageWidthPoint()
        val height = pdf.getPageHeightPoint()
        val place = bounds(width.toFloat(), height.toFloat())
        val scaleX = place.width() / (width * PRECISION)
        val scaleY = place.height() / (height * PRECISION)
        pdf.openTextPage().use { text ->
            val count = text.textPageCountChars()
            val letters = CharArray(max(count, 0)) { text.textPageGetUnicode(it) }
            val boxes = letters.indices.map { index ->
                val box = text.textPageGetCharBox(index)?.takeIf { it.width() != 0f && it.height() != 0f } ?: return@map null
                if (letters[index].isWhitespace()) return@map null
                val shown = pdf.mapRectToDevice(0, 0, width * PRECISION, height * PRECISION, 0, box)
                RectF(
                    place.left + min(shown.left, shown.right) * scaleX, place.top + min(shown.top, shown.bottom) * scaleY,
                    place.left + max(shown.left, shown.right) * scaleX, place.top + max(shown.top, shown.bottom) * scaleY,
                )
            }
            PageText(String(letters), boxes)
        }
    }

    override fun close() = document.close()

    companion object {
        private val core by lazy { PdfiumCore() }

        /** Throws an [IOException] if it can't be read. */
        fun open(file: File): PdfText =
            PdfText(core.newDocument(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)))

        fun open(contents: ByteArray): PdfText = PdfText(core.newDocument(contents))
    }
}
