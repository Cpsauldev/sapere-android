package com.cpsauldev.sapere.core

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.AlignmentSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan
import android.text.style.MetricAffectingSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.UnderlineSpan
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import androidx.core.text.inSpans
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/** Some characters with the same look. [attributes] are those of Quill, the editor of the Flutter app. */
class TextRun(val text: String, val attributes: Map<String, Any>)

/** A line until the next line break, with the [attributes] that apply to all of it, such as `header`. */
class TextLine(val runs: List<TextRun>, val attributes: Map<String, Any>) {
    val isPlain get() = attributes.isEmpty() && runs.all { it.attributes.isEmpty() }
}

/** Reads typed text. Quill keeps the attributes of a line in its line break. */
fun readText(operations: JSONArray): List<TextLine> {
    val lines = mutableListOf<TextLine>()
    var runs = mutableListOf<TextRun>()
    for (i in 0 until operations.length()) {
        val operation = operations.optJSONObject(i) ?: continue
        // Anything but text, like a video, can't come from the app
        val text = operation.opt("insert") as? String ?: continue
        val attributes = operation.optJSONObject("attributes").toMap()
        text.split('\n').forEachIndexed { index, part ->
            if (index > 0) {
                lines += TextLine(runs, attributes)
                runs = mutableListOf()
            }
            if (part.isNotEmpty()) runs += TextRun(part, attributes)
        }
    }
    if (runs.isNotEmpty()) lines += TextLine(runs, emptyMap())
    return lines
}

/** The opposite of [readText]. */
fun writeText(lines: List<TextLine>) = JSONArray().also { operations ->
    fun add(text: String, attributes: Map<String, Any>) {
        val operation = JSONObject().put("insert", text)
        if (attributes.isNotEmpty()) operation.put("attributes", JSONObject(attributes))
        operations.put(operation)
    }

    // Plain text with its line breaks is a single operation
    val plain = StringBuilder()
    fun addPlain() {
        if (plain.isNotEmpty()) add(plain.toString(), emptyMap())
        plain.clear()
    }
    for (line in lines) {
        for (run in line.runs) {
            if (run.attributes.isEmpty()) plain.append(run.text) else { addPlain(); add(run.text, run.attributes) }
        }
        if (line.attributes.isEmpty()) plain.append('\n') else { addPlain(); add("\n", line.attributes) }
    }
    addPlain()
}

private fun JSONObject?.toMap(): Map<String, Any> =
    this?.keys()?.asSequence()?.filterNot(::isNull)?.associateWith(::get).orEmpty()

private val TextLine.isBlank get() = isPlain && runs.all { it.text.isBlank() }

/** The fonts for typed text, and the words that are printed on some papers. */
class NoteFonts(context: Context) {
    private val assets = context.assets
    private val resources = context.resources

    val handwriting = load(assets, "Neucha/Neucha-Regular.ttf", "Dekko/Dekko-Regular.ttf")
    val code = load(assets, "Fira_Mono/FiraMono-Regular.ttf")

    /** For what is printed on some papers. */
    val print = load(assets, "Atkinson_Hyperlegible_Next/AtkinsonHyperlegibleNext-Regular.ttf")
    val printTitle = load(assets, "Atkinson_Hyperlegible_Next/AtkinsonHyperlegibleNext-SemiBold.ttf")

    /** In the language of the app. */
    fun word(id: Int): String = resources.getString(id)

    /** The system's fonts have the characters that these don't. */
    private fun load(assets: AssetManager, vararg paths: String): Typeface {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return Typeface.createFromAsset(assets, paths.first())
        val families = paths.map { FontFamily.Builder(Font.Builder(assets, it).build()).build() }
        val builder = Typeface.CustomFallbackBuilder(families.first())
        families.drop(1).forEach(builder::addCustomFallback)
        return builder.setSystemFallback("sans-serif").build()
    }
}

/** Lays out typed text like the Flutter app: each line is as high as the ruled lines. */
class NoteTextStyle(private val lineHeight: Float, private val fonts: NoteFonts, private val invert: Boolean) {
    private val fontSize = lineHeight * 0.7f
    val ink = if (invert) Color.WHITE else Color.BLACK

    /** The space between the page and the text. */
    val left = lineHeight * 0.5f
    val top = lineHeight * 1.2f

    fun width(pageWidth: Float) = (pageWidth - 2 * left).roundToInt().coerceAtLeast(1)

    fun paint(canvas: Canvas, lines: List<TextLine>, pageWidth: Float) {
        if (lines.isEmpty()) return
        canvas.withTranslation(left, top) { layout(lines, pageWidth).draw(this) }
    }

    /** How much of a page the text takes, from its top. */
    fun height(lines: List<TextLine>, pageWidth: Float) =
        if (lines.isEmpty()) 0f else top + layout(lines, pageWidth).height

    /** [lines] with [text] after them. */
    fun append(lines: List<TextLine>, text: String): List<TextLine> {
        val before = lines.dropLastWhile { it.isBlank }
        return (if (before.isEmpty()) before else before + plainLines("")) + plainLines(text)
    }

    /** [lines] with [text] at the height [y] of the page. It takes the place of the empty lines that are there. */
    fun insert(lines: List<TextLine>, text: String, y: Float, pageWidth: Float): List<TextLine> {
        val added = plainLines(text)
        val row = ((y - top) / lineHeight).roundToInt().coerceAtLeast(0)
        val layout = if (lines.isEmpty()) null else layout(lines, pageWidth)
        val rows = layout?.lineCount ?: 0
        if (layout == null || row >= rows) return lines + List(row - rows) { plainLines("").single() } + added
        // Not in the middle of a line that takes several rows
        val start = layout.getLineStart(row)
        val index = layout.text.take(start).count { it == '\n' } + if (start > 0 && layout.text[start - 1] != '\n') 1 else 0
        val space = layout(added, pageWidth).lineCount
        val after = lines.drop(index)
        return lines.take(index) + added + after.drop(after.take(space).takeWhile { it.isBlank }.size)
    }

    /** Separates the lines that fit on a page from the rest. There is always something in the first ones. */
    fun split(lines: List<TextLine>, pageWidth: Float, pageHeight: Float): Pair<List<TextLine>, List<TextLine>> {
        if (height(lines, pageWidth) <= pageHeight) return lines to emptyList()
        val layout = layout(lines, pageWidth)
        val row = (0..<layout.lineCount).first { top + layout.getLineBottom(it) > pageHeight }
        val count = layout.text.take(layout.getLineStart(row)).count { it == '\n' }.coerceAtLeast(1)
        return lines.take(count) to lines.drop(count)
    }

    private fun plainLines(text: String) = text.lines().map { line ->
        TextLine(if (line.isEmpty()) emptyList() else listOf(TextRun(line, emptyMap())), emptyMap())
    }

    private fun layout(lines: List<TextLine>, pageWidth: Float): StaticLayout {
        val text = format(lines)
        return StaticLayout.Builder.obtain(text, 0, text.length, textPaint(), width(pageWidth))
            .setIncludePad(false)
            .build()
    }

    /** Without rounding to pixels, so that lines break in the same place at any zoom. */
    private fun textPaint() = TextPaint(Paint.ANTI_ALIAS_FLAG).also(::applyTo)

    fun applyTo(paint: TextPaint) = paint.run {
        flags = flags or Paint.LINEAR_TEXT_FLAG or Paint.SUBPIXEL_TEXT_FLAG
        hinting = Paint.HINTING_OFF
        textSize = fontSize
        typeface = fonts.handwriting
        color = ink
    }

    private fun format(lines: List<TextLine>) = SpannableStringBuilder().apply {
        val numbers = ListNumbers()
        inSpans(lineHeightSpan()) {
            for (line in lines) {
                inParagraphSpans(lineSpans(line.attributes, numbers.markerFor(line.attributes))) {
                    for (run in line.runs) {
                        val spans = run.attributes.mapNotNull { (name, value) -> runSpan(name, value) }
                        inSpans(*spans.toTypedArray()) { append(run.text) }
                    }
                    append('\n')
                }
            }
        }
        // The last line break would add an empty line
        if (isNotEmpty()) delete(length - 1, length)
    }

    /** Spans of a paragraph have to cover its line break. */
    private fun SpannableStringBuilder.inParagraphSpans(spans: List<Any>, build: SpannableStringBuilder.() -> Unit) {
        val start = length
        build()
        for (span in spans) setSpan(span, start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** For the whole text. */
    fun lineHeightSpan(): Any = FixedLineHeight(lineHeight.roundToInt())

    /** What a line looks like. [marker] goes before it. */
    fun lineSpans(attributes: Map<String, Any>, marker: String?): List<Any> = buildList {
        val headerSize = when ((attributes["header"] as? Number)?.toInt()) {
            null -> null
            1 -> 1.15f
            2 -> 1f
            else -> 0.9f
        }
        if (headerSize != null) {
            add(AbsoluteSizeSpan((lineHeight * headerSize).roundToInt()))
            add(UnderlineSpan())
        }

        // They start where the lines of the paper do
        when (attributes["font"]) {
            PRINTED_TITLE -> {
                add(LeadingMarginSpan.Standard(left.roundToInt()))
                add(Family(fonts.printTitle))
                add(AbsoluteSizeSpan((lineHeight * 0.85f).roundToInt()))
            }
            PRINTED_DETAILS -> {
                add(LeadingMarginSpan.Standard(left.roundToInt()))
                add(Family(fonts.print))
                add(AbsoluteSizeSpan((lineHeight * 0.52f).roundToInt()))
                add(ForegroundColorSpan(faded(ink)))
            }
        }

        val indent = ((attributes["indent"] as? Number)?.toFloat() ?: 0f) * fontSize
        when {
            attributes["blockquote"] == true -> {
                add(QuoteMargin((fontSize + indent).roundToInt(), faded(ink)))
                add(ForegroundColorSpan(faded(ink)))
            }
            attributes["code-block"] == true -> {
                add(LeadingMarginSpan.Standard((fontSize * 1.75f + indent).roundToInt()))
                add(Family(fonts.code))
                add(BackgroundColorSpan(CODE_BACKGROUND))
            }
            marker != null -> add(ListMargin((fontSize * 2 + indent).roundToInt(), (fontSize / 2).roundToInt(), marker))
            indent > 0 -> add(LeadingMarginSpan.Standard(indent.roundToInt()))
        }
        when (attributes["align"]) {
            "center" -> add(AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER))
            "right" -> add(AlignmentSpan.Standard(Layout.Alignment.ALIGN_OPPOSITE))
        }
    }

    /** What an attribute looks like, or null if it doesn't change anything. */
    fun runSpan(name: String, value: Any): Any? = when (name) {
        "bold" -> StyleSpan(Typeface.BOLD)
        "italic" -> StyleSpan(Typeface.ITALIC)
        "underline" -> UnderlineSpan()
        "strike" -> StrikethroughSpan()
        "code" -> Code(fonts.code)
        "link" -> Link(if (invert) LINK_DARK else LINK_LIGHT)
        "script" -> if (value == "super") SuperscriptSpan() else SubscriptSpan()
        "color" -> color(value)?.let(::ForegroundColorSpan)
        "background" -> color(value)?.let(::BackgroundColorSpan)
        else -> null
    }

    private fun color(value: Any): Int? = try {
        PagePainter.inverted(Color.parseColor(value as? String ?: return null), invert)
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun faded(color: Int) = ColorUtils.setAlphaComponent(color, 153)
}

// What the `font` of a line can be. It's only on the pages that a template has.
const val PRINTED_TITLE = "title"
const val PRINTED_DETAILS = "details"

private const val CODE_BACKGROUND = 0x339E9E9E
private const val LINK_LIGHT = 0xFF1A5FB4.toInt()
private const val LINK_DARK = 0xFF99C1F1.toInt()

/** Numbers the lines of ordered lists. A deeper level starts again after each item above it. */
class ListNumbers {
    private val counts = mutableListOf<Int>()

    /** What goes before the line, or null if it isn't in a list. */
    fun markerFor(attributes: Map<String, Any>): String? {
        val kind = attributes["list"]
        if (kind == null) counts.clear()
        val level = (attributes["indent"] as? Number)?.toInt() ?: 0
        return when (kind) {
            null -> null
            "ordered" -> {
                while (counts.size > level + 1) counts.removeAt(counts.lastIndex)
                while (counts.size <= level) counts += 0
                "${++counts[level]}."
            }
            "checked" -> "☑"
            "unchecked" -> "☐"
            else -> "•"
        }
    }
}

private class FixedLineHeight(private val height: Int) : LineHeightSpan {
    override fun chooseHeight(
        text: CharSequence, start: Int, end: Int, spanStart: Int, lineTop: Int, metrics: Paint.FontMetricsInt,
    ) {
        val natural = metrics.descent - metrics.ascent
        if (natural <= 0) return
        metrics.descent = (metrics.descent * height.toFloat() / natural).roundToInt()
        metrics.ascent = metrics.descent - height
        metrics.top = metrics.ascent
        metrics.bottom = metrics.descent
    }
}

private open class Family(private val typeface: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)

    override fun updateMeasureState(paint: TextPaint) {
        paint.typeface = typeface
    }
}

private class Code(typeface: Typeface) : Family(typeface) {
    override fun updateDrawState(paint: TextPaint) {
        super.updateDrawState(paint)
        paint.bgColor = CODE_BACKGROUND
    }
}

private class Link(private val color: Int) : android.text.style.CharacterStyle() {
    override fun updateDrawState(paint: TextPaint) {
        paint.color = color
        paint.isUnderlineText = true
    }
}

private class ListMargin(private val width: Int, private val gap: Int, private val marker: String) : LeadingMarginSpan {
    override fun getLeadingMargin(first: Boolean) = width

    override fun drawLeadingMargin(
        canvas: Canvas, paint: Paint, x: Int, direction: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout,
    ) {
        if (!first) return
        val align = paint.textAlign
        paint.textAlign = if (direction > 0) Paint.Align.RIGHT else Paint.Align.LEFT
        canvas.drawText(marker, (x + direction * (width - gap)).toFloat(), baseline.toFloat(), paint)
        paint.textAlign = align
    }
}

private class QuoteMargin(private val width: Int, private val color: Int) : LeadingMarginSpan {
    override fun getLeadingMargin(first: Boolean) = width

    override fun drawLeadingMargin(
        canvas: Canvas, paint: Paint, x: Int, direction: Int, top: Int, baseline: Int, bottom: Int,
        text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout,
    ) {
        val previous = paint.color
        paint.color = color
        canvas.drawRect(x.toFloat(), top.toFloat(), (x + 4 * direction).toFloat(), bottom.toFloat(), paint)
        paint.color = previous
    }
}
