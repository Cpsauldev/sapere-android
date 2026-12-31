package com.cpsauldev.sapere.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.RectF

/**
 * What was last cut or copied, for any page of any note.
 *
 * It stays in memory, so other apps can't read it. The system's clipboard only
 * gets a [MARKER], which tells whether something else has been copied since.
 */
class NoteClipboard private constructor(
    val content: ByteArray,
    /** The image files, by the number that they had. */
    val assets: Map<Int, ByteArray>,
    private val bounds: RectF,
    private var timesPasted: Int,
) {
    /** How far to move the next copy, so that it's on the page and doesn't hide the previous one. */
    fun nextOffset(pageWidth: Float, pageHeight: Float): Pair<Float, Float> {
        fun offset(start: Float, length: Float, space: Float): Float {
            if (length >= space) return -start
            return (start + PASTE_OFFSET * timesPasted).coerceIn(0f, space - length) - start
        }
        val offset = Pair(
            offset(bounds.left, bounds.width(), pageWidth),
            offset(bounds.top, bounds.height(), pageHeight),
        )
        timesPasted++
        return offset
    }

    companion object {
        /** The invisible characters tell it from text that someone copied. */
        private const val MARKER = "\u200B\u2060Sapere\u2060\u200B"
        private const val PASTE_OFFSET = 25f

        private var last: NoteClipboard? = null

        fun copy(context: Context, content: ByteArray, assets: Map<Int, ByteArray>, bounds: RectF, isCut: Boolean) {
            last = NoteClipboard(content, assets, bounds, if (isCut) 0 else 1)
            system(context).setPrimaryClip(ClipData.newPlainText(null, MARKER))
        }

        /** Null if there's nothing, or something from another app. */
        fun current(context: Context): NoteClipboard? = last?.takeIf { textIn(system(context)) == MARKER }

        /** What another app copied. */
        fun fromOtherApps(context: Context): ClipData? =
            system(context).takeIf { textIn(it) != MARKER }?.primaryClip?.takeIf { it.itemCount > 0 }

        private fun textIn(clipboard: ClipboardManager) =
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

        private fun system(context: Context) = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }
}
