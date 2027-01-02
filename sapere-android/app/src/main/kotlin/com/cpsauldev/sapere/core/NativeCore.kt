package com.cpsauldev.sapere.core

/** The functions in `rust/sapere_android`. Use [Note] instead. */
internal object NativeCore {
    init {
        System.loadLibrary("sapere_android")
    }

    @JvmStatic external fun create(): Long
    @JvmStatic external fun open(contents: ByteArray, isJson: Boolean): Long
    @JvmStatic external fun close(handle: Long)
    @JvmStatic external fun write(handle: Long, currentPage: Int): ByteArray

    @JvmStatic external fun info(handle: Long): LongArray
    @JvmStatic external fun pattern(handle: Long): String
    @JvmStatic external fun content(handle: Long, page: Int): String
    @JvmStatic external fun inlineAsset(handle: Long, index: Int): ByteArray
    @JvmStatic external fun pageSize(handle: Long, page: Int): FloatArray

    @JvmStatic external fun strokeIds(handle: Long, page: Int): LongArray
    @JvmStatic external fun stroke(handle: Long, page: Int, index: Int): FloatArray
    @JvmStatic external fun strokeColor(handle: Long, page: Int, index: Int): Int
    @JvmStatic external fun outline(pen: Int, size: Float, points: FloatArray): FloatArray
    @JvmStatic external fun shape(size: Float, points: FloatArray): FloatArray

    @JvmStatic
    external fun addStroke(
        handle: Long, page: Int, pen: Int, color: Int, size: Float, points: FloatArray, straighten: Boolean,
    )
    @JvmStatic external fun erase(handle: Long, page: Int, x: Float, y: Float, reach: Float): Boolean
    @JvmStatic external fun finishErasing(handle: Long)
    @JvmStatic external fun history(handle: Long): Int
    @JvmStatic external fun undo(handle: Long, currentPage: Int): Int
    @JvmStatic external fun redo(handle: Long, currentPage: Int): Int
    @JvmStatic external fun revision(handle: Long, page: Int): Long

    // A selection is the number of strokes, their ids, and the ids of the images
    @JvmStatic external fun select(handle: Long, page: Int, lasso: FloatArray): LongArray
    @JvmStatic external fun selectAt(handle: Long, page: Int, x: Float, y: Float, reach: Float): LongArray
    @JvmStatic external fun selectionBounds(handle: Long, page: Int, selection: LongArray): FloatArray
    @JvmStatic
    external fun transform(
        handle: Long, page: Int, selection: LongArray, toPage: Int, scale: Float, x: Float, y: Float,
    ): LongArray
    @JvmStatic external fun deleteSelection(handle: Long, page: Int, selection: LongArray)
    @JvmStatic external fun recolor(handle: Long, page: Int, selection: LongArray, color: Int): LongArray
    @JvmStatic external fun copy(handle: Long, page: Int, selection: LongArray): ByteArray
    @JvmStatic
    external fun paste(handle: Long, page: Int, copy: ByteArray, x: Float, y: Float, assets: LongArray): LongArray

    @JvmStatic external fun addImage(handle: Long, page: Int, image: String): LongArray
    @JvmStatic external fun setInvertible(handle: Long, page: Int, id: Long, isInvertible: Boolean)
    @JvmStatic external fun setBackgroundImage(handle: Long, page: Int, id: Long)
    @JvmStatic external fun usedAssets(handle: Long): LongArray
    @JvmStatic external fun setText(handle: Long, page: Int, text: String, isSameEdit: Boolean)

    @JvmStatic external fun setMarginNotes(handle: Long, page: Int, notes: String)

    @JvmStatic external fun headings(handle: Long): String
    @JvmStatic external fun setHeading(handle: Long, page: Int, heading: String?)

    @JvmStatic external fun setPagePattern(handle: Long, page: Int, pattern: String?)

    @JvmStatic external fun insertPage(handle: Long, page: Int, isSameEdit: Boolean)
    @JvmStatic external fun fillHeight(handle: Long, ratio: Float)
    @JvmStatic external fun fitScreen(handle: Long, ratio: Float, textHeight: Float)
    @JvmStatic external fun duplicatePage(handle: Long, page: Int)
    @JvmStatic external fun deletePage(handle: Long, page: Int)
    @JvmStatic external fun clearPage(handle: Long, page: Int)
    @JvmStatic external fun movePage(handle: Long, page: Int, to: Int)
    @JvmStatic external fun insertPdf(handle: Long, asset: Long, sizes: FloatArray): Int
    @JvmStatic
    external fun setPaper(
        handle: Long, pattern: String, color: Int, hasColor: Boolean, lineHeight: Int, lineThickness: Int,
    )

    @JvmStatic external fun cover(handle: Long): String?
    @JvmStatic external fun setCover(handle: Long, cover: String?)

    @JvmStatic external fun recordings(handle: Long): String
    @JvmStatic external fun setRecordings(handle: Long, recordings: String)

    @JvmStatic external fun themeColors(seed: Int, isDark: Boolean): IntArray

    // Protected files. An envelope is the first bytes of one, and has its key.

    /** The envelope of a new key, followed by the key. */
    @JvmStatic external fun createKey(password: ByteArray): ByteArray

    /** The envelope of the same key with another password. */
    @JvmStatic external fun changePassword(envelope: ByteArray, key: ByteArray, password: ByteArray): ByteArray

    /** The key of an envelope, or null if the password is wrong. */
    @JvmStatic external fun unlock(envelope: ByteArray, password: ByteArray): ByteArray?
    @JvmStatic external fun encrypt(contents: ByteArray, envelope: ByteArray, key: ByteArray): ByteArray
    @JvmStatic external fun decrypt(file: ByteArray, key: ByteArray): ByteArray
}
