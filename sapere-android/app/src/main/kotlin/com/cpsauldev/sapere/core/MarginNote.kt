package com.cpsauldev.sapere.core

import android.graphics.PointF
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject

/** What the reading assistant can do with a passage. The names are the ones in the file. */
enum class ReadingTask(val id: String) {
    Explain("explain"),
    Translate("translate"),
    Summarize("summarize"),

    /** Writes a formula clearly and solves it for each of its variables. */
    Formula("formula"),
}

/** An answer of the reading assistant, kept in the margin next to the [passage] that it's about. */
data class MarginNote(val task: ReadingTask, val text: String, val passage: RectF) {
    fun toJson(): JSONObject = JSONObject()
        .put("t", task.id).put("c", text)
        .put("x", passage.left.toDouble()).put("y", passage.top.toDouble())
        .put("w", passage.width().toDouble()).put("h", passage.height().toDouble())

    companion object {
        /** The side of the button that opens one, on the page. */
        const val BUTTON_SIZE = 64f
        private const val SPACING = 4f

        /** Null if a newer app wrote it. */
        fun read(json: JSONObject): MarginNote? {
            val task = ReadingTask.entries.find { it.id == json.optString("t") } ?: return null
            fun number(name: String) = json.optDouble(name, 0.0).toFloat()
            val left = number("x")
            val top = number("y")
            return MarginNote(task, json.optString("c"), RectF(left, top, left + number("w"), top + number("h")))
        }

        /**
         * The top left corner of each button: at the right of the page next to
         * the passage, or below the previous one if there isn't enough space.
         */
        fun places(notes: List<MarginNote>, width: Float, height: Float): List<PointF> {
            val places = MutableList(notes.size) { PointF() }
            val lowest = (height - BUTTON_SIZE - SPACING).coerceAtLeast(0f)
            var free = 0f
            for (index in notes.indices.sortedBy { notes[it].passage.top }) {
                val top = maxOf(free, notes[index].passage.top)
                places[index] = PointF(width - BUTTON_SIZE - SPACING, minOf(top, lowest))
                free = top + BUTTON_SIZE + SPACING
            }
            return places
        }
    }
}

/** The ones that this app doesn't know are left out here, but stay in the file. */
internal fun readMarginNotes(json: JSONArray?): List<MarginNote> =
    List(json?.length() ?: 0) { MarginNote.read(json!!.getJSONObject(it)) }.filterNotNull()
