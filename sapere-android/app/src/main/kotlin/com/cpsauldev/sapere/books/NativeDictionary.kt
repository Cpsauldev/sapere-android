package com.cpsauldev.sapere.books

/** The dictionaries of the Rust core. They throw an IOException if a file is damaged. */
object NativeDictionary {
    init {
        System.loadLibrary("sapere_android")
    }

    /** Converts a StarDict dictionary, with its files uncompressed. Returns how many words it has. */
    @JvmStatic external fun convertStarDict(
        info: String, index: String, synonyms: String?, definitions: String, output: String,
    ): Int

    /** Converts a list with one definition in each line, as JSON. Returns how many words it has. */
    @JvmStatic external fun convertList(input: String, output: String): Int

    /** The word, the kind of text, and the text of each meaning, one after the other. */
    @JvmStatic external fun lookUp(file: String, word: String): Array<String>
}
