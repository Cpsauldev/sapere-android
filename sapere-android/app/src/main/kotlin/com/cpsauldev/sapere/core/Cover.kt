package com.cpsauldev.sapere.core

import org.json.JSONException
import org.json.JSONObject

enum class CoverDesign { Plain, Band, Stripes, Dots, Squares, Waves, Triangles, Leaves, Photo }

/** The cover of a notebook. Saved in the note, so it goes with it to other devices. */
data class Cover(
    val design: CoverDesign,
    val color: Int,
    val showsTitle: Boolean = true,
    /** The number of the image file of a [CoverDesign.Photo]. */
    val photo: Int? = null,
) {
    override fun toString(): String =
        JSONObject().put("d", design.name).put("k", color).put("t", showsTitle).put("a", photo).toString()

    companion object {
        /** Null if a newer app made it. */
        fun parse(text: String): Cover? = try {
            val json = JSONObject(text)
            CoverDesign.entries.find { it.name == json.optString("d") }?.let {
                Cover(it, json.getInt("k"), json.optBoolean("t", true), if (json.has("a")) json.getInt("a") else null)
            }
        } catch (_: JSONException) {
            null
        }
    }
}
