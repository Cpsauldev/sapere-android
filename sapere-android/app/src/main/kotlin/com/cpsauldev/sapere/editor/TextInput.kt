package com.cpsauldev.sapere.editor

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.core.graphics.ColorUtils
import com.cpsauldev.sapere.core.ListNumbers
import com.cpsauldev.sapere.core.NoteTextStyle
import com.cpsauldev.sapere.core.TextLine
import com.cpsauldev.sapere.core.TextRun
import com.cpsauldev.sapere.core.readText
import com.cpsauldev.sapere.core.writeText
import kotlin.math.roundToInt
import org.json.JSONArray

/** These can't be combined on a line. */
private val BLOCKS = setOf("header", "list", "blockquote", "code-block", "font")

private const val SELECTION_ALPHA = 0x55

/** An attribute of some characters, and the span that shows it. */
private class Format(val name: String, val value: Any, val look: Any?)

/** Shows an attribute of a whole line. */
private class LineLook(val spans: List<Any>)

/**
 * The typed text of a page while it's being edited. It looks the same as when
 * the page is painted.
 *
 * Works in the units of the page. The view is scaled to be as big as it is.
 */
@SuppressLint("ViewConstructor", "AppCompatCustomView") // The app does not use AppCompat
class TextInput(context: Context, private val style: NoteTextStyle) : EditText(context) {
    /** The new text, as Quill operations. */
    var onTextChange: (JSONArray) -> Unit = {}

    /** The attributes at the cursor, from its characters and its line. */
    var onFormatChange: (Map<String, Any>) -> Unit = {}
    var onCursorMove: () -> Unit = {}

    /** The attributes of each line. The one after the last line break counts too. */
    private val lines = mutableListOf<Map<String, Any>>(emptyMap())

    /** For what is typed next, if a button was pressed after moving the cursor. */
    private var typingFormat: Map<String, Any>? = null
    private var isLoading = false

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        includeFontPadding = false
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        style.applyTo(paint)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, paint.textSize)
        setTextColor(style.ink)
        addTextChangedListener(Watcher())
    }

    /** For the cursor and the selection. */
    fun tint(color: Int) {
        highlightColor = ColorUtils.setAlphaComponent(color, SELECTION_ALPHA)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        listOf(textCursorDrawable, textSelectHandle, textSelectHandleLeft, textSelectHandleRight)
            .forEach { it?.setTint(color) }
    }

    fun setPageSize(width: Float, height: Float) {
        val left = style.left.roundToInt()
        setPadding(left, style.top.roundToInt(), width.roundToInt() - left - style.width(width), 0)
        minimumHeight = height.roundToInt()
        if (layoutParams?.width == width.roundToInt() && layoutParams?.height == height.roundToInt()) return
        layoutParams = android.widget.FrameLayout.LayoutParams(width.roundToInt(), height.roundToInt())
    }

    fun load(operations: JSONArray?) {
        val loaded = operations?.let(::readText).orEmpty()
        isLoading = true
        setText(loaded.joinToString("\n") { line -> line.runs.joinToString("") { it.text } })
        lines.clear()
        lines += loaded.map { it.attributes }.ifEmpty { listOf(emptyMap()) }
        var position = 0
        for (line in loaded) {
            for (run in line.runs) {
                for ((name, value) in run.attributes) {
                    setFormat(position, position + run.text.length, name, value)
                }
                position += run.text.length
            }
            position++
        }
        showLines()
        isLoading = false
        typingFormat = null
        setSelection(length())
    }

    private fun save() = onTextChange(writeText(read()))

    private fun read(): List<TextLine> {
        val text = editableText
        var start = 0
        return text.split('\n').mapIndexed { index, content ->
            val end = start + content.length
            val runs = mutableListOf<TextRun>()
            var position = start
            while (position < end) {
                val next = text.nextSpanTransition(position, end, Format::class.java)
                val formats = text.getSpans(position, next, Format::class.java)
                runs += TextRun(text.substring(position, next), formats.associate { it.name to it.value })
                position = next
            }
            start = end + 1
            TextLine(runs, lines.getOrElse(index) { emptyMap() })
        }
    }

    // Characters

    private fun setFormat(start: Int, end: Int, name: String, value: Any?) {
        val text = editableText
        fun add(from: Int, to: Int, value: Any) {
            if (from >= to) return
            val format = Format(name, value, style.runSpan(name, value))
            for (span in listOfNotNull(format, format.look)) {
                text.setSpan(span, from, to, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
            }
        }
        for (old in text.getSpans(start, end, Format::class.java)) {
            if (old.name != name) continue
            val from = text.getSpanStart(old)
            val to = text.getSpanEnd(old)
            if (to <= start && from < start || from >= end && to > end) continue
            text.removeSpan(old)
            old.look?.let(text::removeSpan)
            add(from, minOf(start, to), old.value)
            add(maxOf(end, from), to, old.value)
        }
        if (value != null) add(start, end, value)
    }

    private fun formatAt(start: Int, end: Int): Map<String, Any> {
        val text = editableText
        // Without a selection it's the one of the previous character, which is what typing continues
        val from = if (start == end) (start - 1).coerceAtLeast(0) else start
        val to = if (start == end) start else end
        return text.getSpans(from, to, Format::class.java)
            .filter { text.getSpanStart(it) <= from && text.getSpanEnd(it) >= to && from < to }
            .associate { it.name to it.value }
    }

    /** Applies an attribute to the selected characters, or removes it if they have it. */
    fun toggle(name: String, value: Any) {
        val start = selectionStart
        val end = selectionEnd
        if (start < 0) return
        val current = typingFormat?.takeIf { start == end } ?: formatAt(start, end)
        val next = value.takeIf { current[name] != value }
        if (start == end) {
            typingFormat = if (next == null) current - name else current + (name to next)
        } else {
            setFormat(start, end, name, next)
            save()
        }
        report()
    }

    // Lines

    /** Applies an attribute to the selected lines, or removes it if they have it. */
    fun toggleLine(name: String, value: Any) {
        val selected = selectedLines()
        val isOn = selected.all { lines[it][name] == value }
        changeLines(selected) { line ->
            val rest = if (name in BLOCKS) line - BLOCKS else line - name
            if (isOn) rest else rest + (name to value)
        }
    }

    fun indent(by: Int) = changeLines(selectedLines()) { line ->
        val level = ((line["indent"] as? Number)?.toInt() ?: 0) + by
        if (level <= 0) line - "indent" else line + ("indent" to level.coerceAtMost(5))
    }

    private fun changeLines(selected: IntRange, change: (Map<String, Any>) -> Map<String, Any>) {
        for (index in selected) lines[index] = change(lines[index])
        showLines()
        save()
        report()
    }

    private fun lineAt(position: Int) = editableText.take(position.coerceAtLeast(0)).count { it == '\n' }

    private fun selectedLines() = lineAt(selectionStart)..lineAt(selectionEnd)

    /** Updates how every line looks. The numbers of a list depend on the lines above. */
    private fun showLines() {
        val text = editableText
        for (old in text.getSpans(0, text.length, LineLook::class.java)) {
            old.spans.forEach(text::removeSpan)
            text.removeSpan(old)
        }
        val numbers = ListNumbers()
        var start = 0
        text.split('\n').forEachIndexed { index, content ->
            // Spans of a paragraph have to cover its line break
            val end = (start + content.length + 1).coerceAtMost(text.length)
            val attributes = lines.getOrElse(index) { emptyMap() }
            val marker = numbers.markerFor(attributes)
            if (attributes.isNotEmpty() && start < end) {
                val spans = style.lineSpans(attributes, marker)
                for (span in spans + LineLook(spans)) text.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            start = end
        }
        text.setSpan(style.lineHeightSpan(), 0, text.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
    }

    private inner class Watcher : TextWatcher {
        private var line = 0
        private var removedBreaks = 0

        override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) {
            if (isLoading) return
            line = text.take(start).count { it == '\n' }
            removedBreaks = text.substring(start, start + count).count { it == '\n' }
            // The cursor moves before the end of the change
            format = typingFormat
        }

        private var format: Map<String, Any>? = null
        private var start = 0
        private var added = ""

        override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) {
            if (isLoading) return
            this.start = start
            added = text.substring(start, start + count)
        }

        override fun afterTextChanged(text: Editable) {
            if (isLoading) return
            repeat(removedBreaks) { if (line + 1 < lines.size) lines.removeAt(line + 1) }
            val current = lines[line]
            if (added.isNotEmpty() && '\n' in added) {
                val isEmptyItem = added == "\n" && ("list" in current || "indent" in current) &&
                    (start == 0 || text[start - 1] == '\n')
                if (isEmptyItem) {
                    // Pressing enter twice ends the list
                    lines[line] = current - "list" - "indent"
                    isLoading = true
                    text.delete(start, start + 1)
                    isLoading = false
                } else {
                    val next = if (current["list"] == "checked") current + ("list" to "unchecked") else current - "header" - "font"
                    repeat(added.count { it == '\n' }) { lines.add(line + 1, next) }
                }
            }
            format?.let { format ->
                val end = (start + added.length).coerceAtMost(text.length)
                for (name in formatAt(start, end).keys + format.keys) setFormat(start, end, name, format[name])
            }
            showLines()
            save()
            report()
        }
    }

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        // The constructor of the superclass calls it too
        @Suppress("SENSELESS_COMPARISON")
        if (lines == null || isLoading) return
        typingFormat = null
        report()
        onCursorMove()
    }

    private fun report() {
        val start = selectionStart.coerceAtLeast(0)
        val line = lines.getOrElse(lineAt(start)) { emptyMap() }
        onFormatChange((typingFormat ?: formatAt(start, selectionEnd.coerceAtLeast(start))) + line)
    }

    /** The top and bottom of the line with the cursor, on the page. */
    fun cursorLine(): Pair<Float, Float>? {
        val layout = layout ?: return null
        val line = layout.getLineForOffset(selectionEnd.coerceAtLeast(0))
        return Pair(
            (layout.getLineTop(line) + totalPaddingTop).toFloat(),
            (layout.getLineBottom(line) + totalPaddingTop).toFloat(),
        )
    }
}
