package com.cpsauldev.sapere.books

/** The other formats of the Rust core, which become EPUB. */
object NativeBooks {
    const val CONVERTED = 0
    const val ALREADY_EPUB = 1
    const val PROTECTED = 2

    init {
        System.loadLibrary("sapere_android")
    }

    /**
     * Writes a book in another format as an EPUB, and returns one of the
     * constants. [name] is the one of the file. Throws an IOException if it
     * can't be read.
     */
    @JvmStatic external fun convert(input: String, name: String, output: String): Int
}
