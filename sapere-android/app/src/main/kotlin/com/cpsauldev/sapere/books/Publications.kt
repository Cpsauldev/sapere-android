package com.cpsauldev.sapere.books

import android.content.Context
import java.io.File
import java.io.IOException
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.resource.TransformingContainer
import org.readium.r2.shared.util.resource.map
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

/** Opens EPUB books with Readium. */
class Publications private constructor(private val context: Context) {
    private val client = DefaultHttpClient()
    private val assets = AssetRetriever(context.contentResolver, client)
    private val opener = PublicationOpener(DefaultPublicationParser(context, client, assets, pdfFactory = null))

    /** What the app adds to the pages, so that they fit the screen and the theme. */
    private val pageHead by lazy { context.assets.open("book_page.html").use { it.readBytes() } }

    /** Throws an [IOException] if it can't be read. */
    suspend fun open(file: File): Publication {
        val asset = assets.retrieve(file).getOrElse { throw IOException("Couldn't read the book: ${it.message}") }
        return opener.open(asset, allowUserInteraction = false, onCreatePublication = { adaptPages() }).getOrElse {
            asset.close()
            throw IOException("Couldn't open the book: ${it.message}")
        }
    }

    private fun Publication.Builder.adaptPages() {
        val pages = manifest.readingOrder.filter { it.mediaType?.isHtml == true }.map { it.url() }.toSet()
        container = TransformingContainer(container) { url, resource ->
            if (url in pages) resource.map { Try.success(addToHead(it, pageHead)) } else resource
        }
    }

    companion object {
        private var instance: Publications? = null

        @Synchronized
        fun of(context: Context) = instance ?: Publications(context.applicationContext).also { instance = it }
    }
}

/** At the end of the head, after the styles of the book. A page without it stays as it is. */
internal fun addToHead(page: ByteArray, added: ByteArray): ByteArray {
    // One character for each byte, and the tag is the same in every encoding of books
    val end = page.toString(Charsets.ISO_8859_1).indexOf("</head", ignoreCase = true)
    if (end < 0) return page
    return page.copyOfRange(0, end) + added + page.copyOfRange(end, page.size)
}
