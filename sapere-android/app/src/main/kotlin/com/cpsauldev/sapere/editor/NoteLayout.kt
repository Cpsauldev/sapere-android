package com.cpsauldev.sapere.editor

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cpsauldev.sapere.core.Note
import com.cpsauldev.sapere.core.NoteFonts
import com.cpsauldev.sapere.core.NoteTextStyle
import com.cpsauldev.sapere.core.PagePainter
import org.json.JSONArray

/** The pages of a note, with a text field over the current one while typing. */
@SuppressLint("ViewConstructor")
class NoteLayout(
    context: Context,
    private val note: Note,
    val pages: NoteView,
    private val fonts: NoteFonts,
    private val invert: Boolean,
    private val isGray: Boolean = false,
) : FrameLayout(context) {
    /** The text of a page changed. It has its Quill operations. */
    var onTextChange: (page: Int, text: JSONArray) -> Unit = { _, _ -> }
    var onFormatChange: (Map<String, Any>) -> Unit = {}

    var input by mutableStateOf<TextInput?>(null)
        private set
    private var page = -1

    /** The pages that are on screen, which are two on a wide one. */
    var shownPages by mutableStateOf(pages.camera.page..pages.camera.page)
        private set

    /** Whether it makes sense to choose between one page and two. */
    var fitsPairs by mutableStateOf(false)
        private set

    /** What [input] shows, to know when something else changes it. */
    private var shown: String? = null
    private var lineHeight = 0f
    private var isInverted = false

    init {
        // The pages have the same place in every language
        layoutDirection = LAYOUT_DIRECTION_LTR
        addView(pages, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pages.onMove = ::moved
        pages.onTapPage = {
            input?.apply {
                setSelection(length())
                requestFocus()
                keyboard.showSoftInput(this, 0)
            }
        }
    }

    /** The note or the tool changed. */
    fun update() {
        pages.update()
        updateShown()
        val isTyping = pages.tool == Tool.Text && !note.isReadOnly
        if (!isTyping) return stopTyping()

        val current = pages.camera.page
        val invert = invert && !note.keepsColors(current)
        if (input != null && (note.background.lineHeight != lineHeight || invert != isInverted)) stopTyping()
        isInverted = invert
        val text = note.text(current)
        if (input == null || current != page || text?.toString() != shown) {
            startTyping(current, text)
        }
        place()
    }

    private fun startTyping(page: Int, text: JSONArray?) {
        this.page = page
        lineHeight = note.background.lineHeight
        val isNew = input == null
        val input = input ?: TextInput(context, NoteTextStyle(lineHeight, fonts, isInverted)).also {
            it.pivotX = 0f
            it.pivotY = 0f
            it.onFormatChange = { format -> onFormatChange(format) }
            it.onCursorMove = { post(::showCursor) }
            it.onTextChange = { operations ->
                onTextChange(this.page, operations)
                shown = note.text(this.page)?.toString()
            }
            addView(it)
            it.tint(pages.accentColor)
            // The text can have colors
            if (isGray) it.setLayerType(LAYER_TYPE_HARDWARE, PagePainter.IN_GRAYS)
            input = it
        }
        val cursor = input.selectionEnd
        input.setPageSize(note.pageWidth(page), note.pageHeight(page))
        input.load(text)
        if (!isNew) input.setSelection(cursor.coerceIn(0, input.length()))
        shown = text?.toString()
        if (isNew) {
            input.requestFocus()
            input.post { keyboard.showSoftInput(input, 0) }
        }
    }

    private fun stopTyping() {
        val input = input ?: return
        this.input = null
        page = -1
        shown = null
        keyboard.hideSoftInputFromWindow(windowToken, 0)
        removeView(input)
    }

    private val keyboard get() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun moved() {
        updateShown()
        place()
    }

    private fun updateShown() {
        shownPages = pages.camera.shownPages
        fitsPairs = pages.camera.fitsPairs
    }

    /** Keeps the text over its page. */
    private fun place() {
        val input = input ?: return
        if (!pages.camera.isReady || page !in pages.camera.pages.indices) return
        val bounds = pages.camera.bounds(page)
        input.scaleX = pages.camera.scale
        input.scaleY = pages.camera.scale
        input.translationX = bounds.left
        input.translationY = bounds.top
        input.visibility = if (page == pages.camera.page) View.VISIBLE else View.INVISIBLE
    }

    private fun showCursor() {
        val (top, bottom) = input?.cursorLine() ?: return
        if (page == pages.camera.page) pages.reveal(top, bottom)
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        // The keyboard may have covered the cursor
        post(::showCursor)
    }

    fun release() = pages.release()
}
