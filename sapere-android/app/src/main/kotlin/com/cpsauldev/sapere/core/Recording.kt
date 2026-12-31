package com.cpsauldev.sapere.core

import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import java.io.File
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** Audio that goes with a note. */
data class Recording(
    /** The number of its file, which is saved like the images. */
    val asset: Int,
    /** Empty if the person hasn't given it one. */
    val name: String,
    /** In milliseconds. */
    val duration: Long,
    val date: Long,
    /** The page that was on screen. Null if it has been deleted. */
    val page: Int?,
) {
    fun toJson(): JSONObject =
        JSONObject().put("a", asset).put("n", name).put("d", duration).put("t", date).putOpt("p", page)

    companion object {
        fun read(json: JSONObject) = Recording(
            json.getInt("a"),
            json.optString("n"),
            json.optLong("d"),
            json.optLong("t"),
            if (json.has("p")) json.getInt("p") else null,
        )
    }
}

internal fun readRecordings(json: JSONArray): List<Recording> = List(json.length()) { Recording.read(json.getJSONObject(it)) }

/** The length in milliseconds. Throws an IOException if it isn't audio. */
fun measureAudio(file: File): Long = measureAudio { setDataSource(file.path) }

fun measureAudio(contents: ByteArray): Long = measureAudio { setDataSource(ByteSource(contents)) }

private fun measureAudio(open: MediaMetadataRetriever.() -> Unit): Long {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.open()
        if (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null) throw IOException("No audio")
        return retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
    } catch (error: RuntimeException) {
        throw IOException("Android can't read the audio", error)
    } finally {
        retriever.release()
    }
}

/** Audio of a protected note, which is never on the storage without encryption. */
class ByteSource(private val contents: ByteArray) : MediaDataSource() {
    override fun getSize() = contents.size.toLong()

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= contents.size) return -1
        val count = minOf(size, contents.size - position.toInt())
        contents.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }

    override fun close() {}
}
