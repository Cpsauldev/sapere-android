package com.cpsauldev.sapere

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.PagePainter
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/** Of the longest side, in pixels. */
private const val PICTURE_SIDE = 3000f

/** The pages of a PDF inside of a note are pictures with this many pixels for each point. */
private const val PDF_RESOLUTION = 2f

enum class ExportFormat(val extension: String, val type: String) {
    Pdf("pdf", "application/pdf"),
    Picture("png", "image/png"),

    /** The note with its images in one file, which can be imported again. */
    Archive("sba", "application/octet-stream"),
}

/** Makes files of other formats out of notes. */
class Exporter(private val store: NoteStore, private val fonts: NoteFonts, private val hasPageNumbers: Boolean) {
    /** [page] is the one to make a picture of. Throws an IOException if the note can't be read. */
    fun export(file: File, format: ExportFormat, page: Int, output: OutputStream) = store.open(file).use { note ->
        when (format) {
            ExportFormat.Archive -> writeArchive(file, note, output)
            else -> store.assetsOf(note) { file }.use { assets ->
                val painter = PagePainter(assets, fonts, invert = false, hasTexture = format != ExportFormat.Pdf)
                if (format == ExportFormat.Pdf) {
                    writePdf(note, painter, output)
                } else {
                    writePicture(note, painter, page.coerceIn(0, note.pageCount - 1), output)
                }
            }
        }
    }

    private fun writeArchive(file: File, note: Note, output: OutputStream) = ZipOutputStream(output).use { zip ->
        fun add(name: String, contents: ByteArray) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(contents)
        }
        add("main.$NOTE_EXTENSION", store.read(file))
        // Also the ones in between that aren't used, because the Flutter app stops at the first one that's missing
        for (number in 0..(note.usedAssets().maxOrNull() ?: -1)) {
            val asset = store.asset(file, number)
            if (asset.exists()) add("main.$NOTE_EXTENSION.$number", store.read(asset))
        }
    }

    private fun writePdf(note: Note, painter: PagePainter, output: OutputStream) {
        val document = PdfDocument()
        try {
            // The last page is blank to continue writing
            val last = note.pageCount - 1
            val count = if (last > 0 && note.pagePattern(last) == null && note.page(last).isBlank) last else note.pageCount
            for (index in 0 until count) {
                val content = note.page(index)
                val size = PdfDocument.PageInfo.Builder(content.width.roundToInt(), content.height.roundToInt(), index + 1)
                val page = document.startPage(size.create())
                val toPixels = Matrix().apply { setScale(PDF_RESOLUTION, PDF_RESOLUTION) }
                painter.paint(page.canvas, content, Matrix(), toPixels)
                if (hasPageNumbers) painter.paintPageNumber(page.canvas, content, index + 1, count)
                document.finishPage(page)
            }
            document.writeTo(output)
        } finally {
            document.close()
        }
    }

    private fun writePicture(note: Note, painter: PagePainter, page: Int, output: OutputStream) {
        val content = note.page(page)
        val scale = PICTURE_SIDE / max(content.width, content.height)
        val bitmap = createBitmap((content.width * scale).roundToInt(), (content.height * scale).roundToInt())
        val canvas = Canvas(bitmap)
        painter.paint(canvas, content, Matrix().apply { setScale(scale, scale) })
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        bitmap.recycle()
    }
}

private const val SHARED = "shared"

/** How long another app can need a file that was shared with it. */
private val SHARING_TIME = TimeUnit.DAYS.toMillis(1)

/** Deletes what was shared some time ago. It's outside of the notes, and it isn't encrypted. */
fun deleteShared(cache: File, now: Long = System.currentTimeMillis()) {
    val folder = File(cache, SHARED)
    if (now - folder.lastModified() > SHARING_TIME) folder.deleteRecursively()
}

/** Exports to files that other apps can read while they're shared. */
fun Exporter.exportToShare(
    context: Context, notes: List<File>, format: ExportFormat, page: Int, title: String?,
): List<File> {
    val folder = File(context.cacheDir, SHARED)
    folder.deleteRecursively()
    return notes.mapIndexed { index, note ->
        // Notes in different folders can have the same name
        val place = File(folder, "$index").apply { mkdirs() }
        File(place, "${title ?: note.nameWithoutExtension}.${format.extension}").also { file ->
            file.outputStream().buffered().use { export(note, format, page, it) }
        }
    }
}

fun share(context: Context, files: List<File>, format: ExportFormat) = share(context, files, format.type)

private fun share(context: Context, files: List<File>, type: String) {
    val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }
    val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        this.type = type
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.single())
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, null))
}

/** Shares [text] as a file, because it can be too long for a message. */
fun shareFile(context: Context, name: String, text: String) {
    val folder = File(context.cacheDir, SHARED)
    folder.deleteRecursively()
    folder.mkdirs()
    share(context, listOf(File(folder, name).apply { writeText(text) }), "text/plain")
}

/** Exports to the place that the person chose. */
fun Exporter.exportTo(context: Context, place: Uri, note: File, format: ExportFormat, page: Int) {
    val output = context.contentResolver.openOutputStream(place) ?: throw IOException("Couldn't write to $place")
    output.buffered().use { export(note, format, page, it) }
}
