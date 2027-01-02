package com.cpsauldev.sapere.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import com.caverock.androidsvg.SVG
import com.caverock.androidsvg.SVGParseException
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.json.JSONObject

/** Larger pictures are read at a lower resolution. */
private const val MAX_PICTURE_SIDE = 3000

/** Kilobytes of pictures to keep in memory. */
private const val PICTURE_CACHE = 96 * 1024

/** An image, a drawing, or a page of a PDF on a page of a note. */
class NoteImage(json: JSONObject) {
    val id = json.optLong("id", -1)

    /** Which of the files next to the note it's in. */
    val asset = json.optInt("a", -1)
    val isPdf = json.optString("e") == ".pdf"
    val isSvg = json.optString("e") == ".svg"
    val pdfPage = json.optInt("pdfi")

    /**
     * Whether its colors change in the dark theme, which only happens if the person asks for it.
     * `v` isn't that: it's true in the images that nobody has changed.
     */
    val isInvertible = json.optBoolean("inv")

    /** The place on the page. A background image fills the page instead. */
    val bounds: RectF = run {
        val x = json.optDouble("x", 0.0).toFloat()
        val y = json.optDouble("y", 0.0).toFloat()
        RectF(x, y, x + json.optDouble("w", 0.0).toFloat(), y + json.optDouble("h", 0.0).toFloat())
    }
    /** Where it's from, if it was cut out of a book. */
    val link = json.optJSONObject("bl")?.let(BookLink::read)
    private val fit = Fit.entries.getOrElse(json.optInt("f", 1)) { Fit.Contain }

    /** Where an image of this size goes if it's the background of a page. */
    fun backgroundBounds(width: Float, height: Float, page: RectF): RectF {
        if (width <= 0 || height <= 0) return page
        val horizontal = page.width() / width
        val vertical = page.height() / height
        val (scaleX, scaleY) = when (if (isPdf) Fit.Contain else fit) {
            Fit.Fill -> horizontal to vertical
            Fit.Contain -> min(horizontal, vertical).let { it to it }
            Fit.Cover -> max(horizontal, vertical).let { it to it }
            Fit.Width -> horizontal to horizontal
            Fit.Height -> vertical to vertical
            Fit.None -> 1f to 1f
            Fit.ScaleDown -> minOf(horizontal, vertical, 1f).let { it to it }
        }
        val halfWidth = width * scaleX / 2
        val halfHeight = height * scaleY / 2
        return RectF(
            page.centerX() - halfWidth, page.centerY() - halfHeight,
            page.centerX() + halfWidth, page.centerY() + halfHeight,
        )
    }
}

/** The order in which Flutter has them, because the file has the index. */
private enum class Fit { Fill, Contain, Cover, Width, Height, None, ScaleDown }

/**
 * The images of a note, which are in files next to it: `Name.sbn2.0`, `Name.sbn2.1`...
 *
 * Paints from one thread at a time. A damaged or missing image isn't painted.
 */
class NoteAssets(
    private val note: Note,
    /** A PDF can be large, so it's read from its file if this returns it. */
    private val plainFile: (number: Int) -> File?,
    private val readAsset: (number: Int) -> ByteArray,
) : Closeable {
    private val pictures = object : LinkedHashMap<Int, Bitmap?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Int, Bitmap?>) =
            size > 1 && values.sumOf { it?.byteCount ?: 0 } / 1024 > PICTURE_CACHE
    }
    private val drawings = HashMap<Int, SVG?>()
    private val documents = HashMap<Int, PdfRenderer?>()
    private val texts = HashMap<Int, PdfText?>()

    /**
     * Paints on a canvas that already has the page's coordinates. [toPixels]
     * maps them to the pixels of its bitmap.
     */
    @Synchronized
    fun paint(canvas: Canvas, image: NoteImage, page: RectF, isBackground: Boolean, toPixels: Matrix, invert: Boolean) {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        if (invert && image.isInvertible) paint.colorFilter = inversion
        // What is transparent was made for light paper
        val needsPaper = invert && !image.isInvertible
        when {
            image.isPdf -> paintPdf(canvas, image, page, isBackground, toPixels, paint, needsPaper)
            image.isSvg -> paintSvg(canvas, image, page, isBackground, paint, needsPaper)
            else -> {
                val picture = pictures.getOrPut(image.asset) { orNull { readPicture(read(image.asset)) } } ?: return
                val bounds = if (isBackground) {
                    image.backgroundBounds(picture.width.toFloat(), picture.height.toFloat(), page)
                } else {
                    image.bounds
                }
                if (needsPaper && picture.hasAlpha()) canvas.drawRect(bounds, whitePaper)
                canvas.drawBitmap(picture, null, bounds, paint)
            }
        }
    }

    private fun paintSvg(
        canvas: Canvas, image: NoteImage, page: RectF, isBackground: Boolean, paint: Paint, needsPaper: Boolean,
    ) {
        val drawing = drawings.getOrPut(image.asset) { orNull { readDrawing(read(image.asset)) } } ?: return
        val bounds = if (isBackground) {
            image.backgroundBounds(drawing.documentWidth, drawing.documentHeight, page)
        } else {
            image.bounds
        }
        if (needsPaper) canvas.drawRect(bounds, whitePaper)
        canvas.withSave {
            saveLayer(bounds, paint)
            translate(bounds.left, bounds.top)
            scale(bounds.width() / drawing.documentWidth, bounds.height() / drawing.documentHeight)
            drawing.renderToCanvas(this)
            restore()
        }
    }

    private fun paintPdf(
        canvas: Canvas, image: NoteImage, page: RectF, isBackground: Boolean, toPixels: Matrix, paint: Paint,
        needsPaper: Boolean,
    ) {
        val document = documents.getOrPut(image.asset) { orNull { openPdf(image.asset) } } ?: return
        if (image.pdfPage !in 0 until document.pageCount) return
        document.openPage(image.pdfPage).use { pdf ->
            val bounds = if (isBackground) {
                image.backgroundBounds(pdf.width.toFloat(), pdf.height.toFloat(), page)
            } else {
                image.bounds
            }
            // Only the part that is on the bitmap, at its resolution
            val visible = RectF(canvas.clipBounds)
            if (!visible.intersect(bounds)) return
            if (needsPaper) canvas.drawRect(bounds, whitePaper)
            toPixels.mapRect(visible)
            val area = android.graphics.Rect().also(visible::roundOut)
            val bitmap = createBitmap(max(area.width(), 1), max(area.height(), 1))
            val matrix = Matrix().apply {
                setScale(bounds.width() / pdf.width, bounds.height() / pdf.height)
                postTranslate(bounds.left, bounds.top)
                postConcat(toPixels)
                postTranslate(-area.left.toFloat(), -area.top.toFloat())
            }
            pdf.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            val toPage = Matrix()
            if (!toPixels.invert(toPage)) return
            canvas.withSave {
                concat(toPage)
                drawBitmap(bitmap, area.left.toFloat(), area.top.toFloat(), paint)
            }
            bitmap.recycle()
        }
    }

    /** The text of the PDF behind a page. Null if there isn't one, or it can't be read. */
    fun text(page: PageContent): PageText? {
        val image = page.backgroundImage?.takeIf { it.isPdf } ?: return null
        // Not the same lock as painting, which would have to wait
        return synchronized(texts) {
            orNull {
                val document = texts.getOrPut(image.asset) {
                    try {
                        orNull { plainFile(image.asset)?.let(PdfText::open) ?: PdfText.open(read(image.asset)) }
                    } catch (_: LinkageError) {
                        // The library isn't there for this processor
                        null
                    }
                }
                if (document == null || image.pdfPage !in 0 until document.pageCount) return@orNull null
                document.read(image.pdfPage) { width, height ->
                    image.backgroundBounds(width, height, RectF(0f, 0f, page.width, page.height))
                }
            }
        }?.takeIf { text -> text.text.any { !it.isWhitespace() } }
    }

    private fun openPdf(asset: Int): PdfRenderer {
        val file = plainFile(asset) ?: return openPdf(read(asset))
        return openPdf(file)
    }

    /** The file of an image, or null if it can't be read. */
    fun contents(asset: Int): ByteArray? = orNull { read(asset) }

    private fun read(asset: Int): ByteArray =
        if (asset in 0 until note.inlineAssetCount) note.inlineAsset(asset) else readAsset(asset)

    @Synchronized
    override fun close() {
        documents.values.forEach { it?.close() }
        documents.clear()
        synchronized(texts) {
            texts.values.forEach { it?.close() }
            texts.clear()
        }
        drawings.clear()
        pictures.clear()
    }

    private companion object {
        val whitePaper = Paint().apply { color = Color.WHITE }

        /** Inverts the lightness and keeps the hue. White becomes the color of dark paper. */
        val inversion = ColorMatrixColorFilter(
            ColorMatrix(
                FloatArray(20).also { matrix ->
                    val luma = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
                    val range = (255f - DARKEST) / 255
                    for (row in 0..2) {
                        for (column in 0..2) {
                            matrix[5 * row + column] = range * (-2 * luma[column] + if (row == column) 1 else 0)
                        }
                        matrix[5 * row + 4] = 255f
                    }
                    matrix[18] = 1f
                },
            ),
        )
    }
}

/** Damaged files make the decoders fail in many ways. */
private fun <T> orNull(read: () -> T): T? = try {
    read()
} catch (_: IOException) {
    null
} catch (_: SVGParseException) {
    null
} catch (_: SecurityException) {
    // A PDF with a password
    null
} catch (_: IllegalStateException) {
    // The note was closed
    null
}

/** An image that isn't on a page. Null if it can't be read. */
fun openPicture(contents: ByteArray): Bitmap? = orNull { readPicture(contents) }

/** The width and height of an image, or null if it can't be read. */
fun measureImage(contents: ByteArray, isSvg: Boolean): Pair<Float, Float>? = orNull {
    if (isSvg) return@orNull readDrawing(contents).let { it.documentWidth to it.documentHeight }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(contents, 0, contents.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Not an image")
    val isOnItsSide = orientation(contents) >= ExifInterface.ORIENTATION_TRANSPOSE
    val size = options.outWidth.toFloat() to options.outHeight.toFloat()
    if (isOnItsSide) size.second to size.first else size
}

/** The width and height of each page of a PDF. Throws an IOException if it can't be read. */
fun measurePdf(contents: ByteArray): FloatArray = measurePdf { openPdf(contents) }

fun measurePdf(file: File): FloatArray = measurePdf { openPdf(file) }

private fun measurePdf(open: () -> PdfRenderer): FloatArray = try {
    open().use { document ->
        FloatArray(2 * document.pageCount).also { sizes ->
            for (index in 0 until document.pageCount) {
                document.openPage(index).use {
                    sizes[2 * index] = it.width.toFloat()
                    sizes[2 * index + 1] = it.height.toFloat()
                }
            }
        }
    }
} catch (error: SecurityException) {
    throw IOException("The PDF has a password", error)
}

private fun openPdf(contents: ByteArray): PdfRenderer {
    val descriptor = inMemory(contents) ?: File.createTempFile("asset", ".pdf").let { file ->
        file.writeBytes(contents)
        // Its contents stay until the descriptor is closed
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).also { file.delete() }
    }
    return openPdf(descriptor)
}

private fun openPdf(file: File) = openPdf(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))

private fun openPdf(descriptor: ParcelFileDescriptor): PdfRenderer = try {
    PdfRenderer(descriptor)
} catch (error: Exception) {
    descriptor.close()
    throw error
}

/** A file that isn't written to the storage, because the note may be protected. Null if Android can't do it. */
private fun inMemory(contents: ByteArray): ParcelFileDescriptor? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
    return try {
        val file = Os.memfd_create("pdf", 0)
        try {
            FileOutputStream(file).write(contents)
            ParcelFileDescriptor.dup(file)
        } finally {
            Os.close(file)
        }
    } catch (_: ErrnoException) {
        null
    }
}

private fun readDrawing(contents: ByteArray): SVG {
    val drawing = SVG.getFromInputStream(ByteArrayInputStream(contents))
    if (drawing.documentWidth <= 0 || drawing.documentHeight <= 0) {
        val box = drawing.documentViewBox ?: RectF(0f, 0f, 100f, 100f)
        drawing.documentWidth = box.width()
        drawing.documentHeight = box.height()
    }
    return drawing
}

private fun readPicture(contents: ByteArray): Bitmap {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(contents))) { decoder, info, _ ->
            // Bitmaps are painted on other bitmaps, which the GPU can't do
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = MAX_PICTURE_SIDE.toFloat() / max(info.size.width, info.size.height)
            if (scale < 1) {
                decoder.setTargetSize(
                    max((info.size.width * scale).roundToInt(), 1),
                    max((info.size.height * scale).roundToInt(), 1),
                )
            }
        }
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(contents, 0, contents.size, options)
    options.inJustDecodeBounds = false
    options.inSampleSize = max(max(options.outWidth, options.outHeight) / MAX_PICTURE_SIDE, 1)
    val picture = BitmapFactory.decodeByteArray(contents, 0, contents.size, options)
        ?: throw IOException("Not an image")
    return upright(picture, contents)
}

/** Turns a photo as the camera was held. */
private fun upright(picture: Bitmap, contents: ByteArray): Bitmap {
    val turn = Matrix().apply {
        when (orientation(contents)) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
        }
    }
    if (turn.isIdentity) return picture
    return Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, turn, true)
}

private fun orientation(contents: ByteArray) = try {
    ExifInterface(ByteArrayInputStream(contents))
        .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
} catch (_: IOException) {
    ExifInterface.ORIENTATION_NORMAL
}
