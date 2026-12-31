package com.cpsauldev.sapere.core

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.cpsauldev.sapere.R
import org.json.JSONArray
import org.json.JSONObject

/** The template of a note with the pages of [dotJournal]. Its other pages have dots. The settings already have it with that value. */
const val DOT_JOURNAL = "bullet-journal"

// The patterns of its pages, as they are in the file
const val BULLET_INDEX = "bullet-index"
const val BULLET_FUTURE = "bullet-future"
const val BULLET_MONTH = "bullet-month"

private const val DAYS = 31

/** Taller pages have the same parts in the same place, because a page can grow after it's written. */
internal const val USED_RATIO = 1.4f

/** A page that a new note already has. Its title is typed, so it can be changed, and it's also in the contents. */
class PreparedPage(
    private val title: String,
    private val pattern: String? = null,
    private val text: String = "",
    private val isInContents: Boolean = true,
) {
    fun writeOn(note: Note, page: Int) {
        val operations = JSONArray()
            .put(JSONObject().put("insert", title))
            .put(JSONObject().put("insert", "\n").put("attributes", JSONObject().put("header", 2)))
        if (text.isNotEmpty()) operations.put(JSONObject().put("insert", "$text\n"))
        note.setText(page, operations, isSameEdit = false)
        if (pattern != null) note.setPagePattern(page, pattern)
        if (isInContents) note.setHeading(Heading(page, title, isPart = false))
    }
}

/** The daily log is the last one because it goes on in the pages after it. There are no dates, to start on any day. */
fun dotJournal(context: Context): List<PreparedPage> {
    val future = context.getString(R.string.bullet_future)
    return listOf(
        PreparedPage(context.getString(R.string.contents), BULLET_INDEX, context.getString(R.string.bullet_key)),
        // Six months on each
        PreparedPage(future, BULLET_FUTURE),
        PreparedPage(future, BULLET_FUTURE, isInContents = false),
        PreparedPage(context.getString(R.string.bullet_collections)),
        PreparedPage(context.getString(R.string.bullet_month), BULLET_MONTH),
        PreparedPage(context.getString(R.string.bullet_day)),
    )
}

/** Lines for the topics and a column for their pages, below the title and two lines for the key. */
internal fun paintBulletIndex(canvas: Canvas, step: Float, width: Float, height: Float, line: Paint) {
    val top = step * 4
    var y = top
    while (y < height) {
        canvas.drawLine(step, y, width - step, y, line)
        y += step
    }
    canvas.drawLine(width - step * 3, top, width - step * 3, height, line)
}

/** Six boxes with a line for the name of the month. They fit the dots. */
internal fun paintFutureLog(canvas: Canvas, step: Float, width: Float, height: Float, line: Paint) {
    val columns = ((width / step).toInt() - 3) / 2
    val rows = ((minOf(height, width * USED_RATIO) / step).toInt() - 6) / 3
    if (columns < 1 || rows < 2) return
    val border = Paint(line).apply { style = Paint.Style.STROKE }
    for (month in 0 until 6) {
        val left = step + month % 2 * (columns + 1) * step
        val top = step * 3 + month / 2 * (rows + 1) * step
        val right = left + columns * step
        canvas.drawRect(left, top, right, top + rows * step, border)
        canvas.drawLine(left, top + step, right, top + step, line)
    }
}

/** The days on the left, with a space for the day of the week, and the tasks on the right. */
internal fun paintMonthlyLog(canvas: Canvas, step: Float, width: Float, height: Float, line: Paint, ink: Int) {
    // The title is underlined
    val top = step * 3
    val row = minOf(step, (minOf(height, width * USED_RATIO) - top - step / 2) / DAYS)
    if (row <= 0) return
    val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textSize = row * 0.55f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    val days = step * 3
    val middle = width * 0.56f
    val tasks = middle + step
    canvas.drawLine(step, top, middle, top, line)
    canvas.drawLine(tasks, top, width - step, top, line)
    for (day in 1..DAYS) {
        val bottom = top + row * day
        canvas.drawText("$day", step * 1.5f, bottom - row * 0.3f, number)
        canvas.drawLine(step, bottom, middle, bottom, line)
        canvas.drawLine(tasks, bottom, width - step, bottom, line)
        canvas.drawCircle(tasks + step / 2, bottom - row / 2, row * 0.09f, number)
    }
    for (x in listOf(step * 2, days)) canvas.drawLine(x, top, x, top + row * DAYS, line)
}
