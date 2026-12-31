package com.cpsauldev.sapere.books

import androidx.annotation.Keep

/** The voices of the Rust core. They throw an IOException if something fails. */
object NativeSpeech {
    init {
        System.loadLibrary("sapere_android")
    }

    /** Gets each part of a sound as soon as it's made. It returns false to stop. The core knows it by its name. */
    @Keep
    fun interface Sink {
        fun add(sound: ShortArray): Boolean
    }

    /** Opens the file of a model. It takes memory until [close]. */
    @JvmStatic external fun open(path: String): Long

    /** Nothing can be using it. */
    @JvmStatic external fun close(handle: Long)

    /** How many samples there are in a second of its sound. */
    @JvmStatic external fun sampleRate(handle: Long): Int

    /** Reads a short text. The [voice] is the path of a file for Pocket TTS, and a number for Piper. */
    @JvmStatic external fun speak(handle: Long, text: String, language: String, voice: String, volume: Float, sink: Sink)

    /** Where each part of a paragraph ends, to say them one after the other. */
    @JvmStatic external fun split(text: String, language: String): IntArray
}
