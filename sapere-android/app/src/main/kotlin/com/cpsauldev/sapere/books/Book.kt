package com.cpsauldev.sapere.books

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class BookType(val extension: String) { Epub("epub"), Pdf("pdf") }

/** Something that the person highlighted in a book. [place] is a locator of Readium, as JSON. */
data class Annotation(
    val id: String,
    val place: String,
    val quote: String,
    val color: Int,
    val isUnderline: Boolean = false,
    val note: String = "",
    /** It has a handwritten note, in a file with the name of [id]. */
    val hasDrawing: Boolean = false,
    /** The chapter. */
    val chapter: String = "",
    /** From 0 to 1, in the whole book. */
    val progress: Float = 0f,
)

data class Bookmark(val place: String, val chapter: String, val progress: Float)

/** A book of the person, and what they've done in it. */
data class Book(
    /** The name of its folder. */
    val id: String,
    val type: BookType,
    val title: String,
    val author: String = "",
    /** Empty if it isn't in one. */
    val shelf: String = "",
    val addedAt: Long = 0,
    /** 0 if it hasn't been opened yet. */
    val openedAt: Long = 0,
    /** Where the person is: a locator of Readium in an EPUB, or the number of the page in a PDF. */
    val place: String = "",
    val chapter: String = "",
    /** From 0 to 1. */
    val progress: Float = 0f,
    val isFinished: Boolean = false,
    val annotations: List<Annotation> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
    /** The one to read it aloud, or empty for the one that the book says. */
    val spokenLanguage: String = "",
    /** When the person got to [place]. 0 if it's from before it was saved. */
    val placedAt: Long = 0,
    /** Identifies the text of the book, to know if two devices have the same one. Empty until it's needed. */
    val content: String = "",
) {
    /** The books are in the order of this. */
    val usedAt get() = maxOf(openedAt, addedAt)

    /** Whether the person has only read since it was like [other]. */
    fun isSameExceptPlace(other: Book) = other == copy(
        openedAt = other.openedAt, place = other.place, chapter = other.chapter, progress = other.progress, placedAt = other.placedAt,
    )

    fun toJson(): JSONObject = JSONObject()
        .put("type", type.extension).put("title", title).put("author", author).put("shelf", shelf)
        .put("added", addedAt).put("opened", openedAt)
        .put("place", place).put("chapter", chapter).put("progress", progress.toDouble()).put("finished", isFinished)
        .put("spoken", spokenLanguage).put("placed", placedAt).put("content", content)
        .put(
            "annotations",
            JSONArray(
                annotations.map {
                    JSONObject()
                        .put("id", it.id).put("place", it.place).put("quote", it.quote).put("color", it.color)
                        .put("underline", it.isUnderline).put("note", it.note).put("drawing", it.hasDrawing)
                        .put("chapter", it.chapter).put("progress", it.progress.toDouble())
                },
            ),
        )
        .put(
            "bookmarks",
            JSONArray(
                bookmarks.map {
                    JSONObject().put("place", it.place).put("chapter", it.chapter).put("progress", it.progress.toDouble())
                },
            ),
        )

    companion object {
        /** Throws a [JSONException] if it isn't one. */
        fun read(id: String, json: JSONObject) = Book(
            id,
            BookType.entries.find { it.extension == json.getString("type") } ?: throw JSONException("Unknown type"),
            json.getString("title"),
            json.optString("author"),
            json.optString("shelf"),
            json.optLong("added"),
            json.optLong("opened"),
            json.optString("place"),
            json.optString("chapter"),
            json.optDouble("progress", 0.0).toFloat(),
            json.optBoolean("finished"),
            json.optJSONArray("annotations").map {
                Annotation(
                    it.getString("id"), it.getString("place"), it.optString("quote"), it.optInt("color"),
                    it.optBoolean("underline"), it.optString("note"), it.optBoolean("drawing"),
                    it.optString("chapter"), it.optDouble("progress", 0.0).toFloat(),
                )
            },
            json.optJSONArray("bookmarks").map {
                Bookmark(it.getString("place"), it.optString("chapter"), it.optDouble("progress", 0.0).toFloat())
            },
            json.optString("spoken"),
            json.optLong("placed"),
            json.optString("content"),
        )

        private fun <T> JSONArray?.map(read: (JSONObject) -> T): List<T> =
            List(this?.length() ?: 0) { read(this!!.getJSONObject(it)) }
    }
}
