package com.cpsauldev.sapere.core

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextDirectionHeuristics
import com.cpsauldev.sapere.R

/** How many times the height of a line fits in a page of the usual size. */
private const val USUAL_LINES = 35

/** Franklin got up at five and went to bed at ten. */
private val HOURS = 5..22

/** The lines are closer if they wouldn't fit. A taller page has the same parts in the same place. */
private fun lineStep(step: Float, width: Float, height: Float) = minOf(step, minOf(height, width * USED_RATIO) / USUAL_LINES)

/** Prints [text] on the paper, smaller if it's too long for [space]. Arabic and others start on the right. */
private fun Canvas.print(text: String, x: Float, y: Float, size: Float, space: Float, ink: Int, typeface: Typeface) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textSize = size
        this.typeface = typeface
    }
    val width = paint.measureText(text)
    if (width > space) paint.textSize = size * space / width
    val isRtl = TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, 0, text.length)
    drawText(text, if (isRtl) x + space - minOf(width, space) else x, y, paint)
}

/** What is important is above, and what is urgent is on the left. There is space for a title. */
internal fun paintEisenhowerMatrix(canvas: Canvas, step: Float, width: Float, height: Float, line: Paint, ink: Int, fonts: NoteFonts) {
    val row = lineStep(step, width, height)
    val border = Paint(line).apply {
        style = Paint.Style.STROKE
        strokeWidth = line.strokeWidth * 1.5f
    }
    val boxes = listOf(
        R.string.eisenhower_do to R.string.eisenhower_do_when,
        R.string.eisenhower_plan to R.string.eisenhower_plan_when,
        R.string.eisenhower_delegate to R.string.eisenhower_delegate_when,
        R.string.eisenhower_drop to R.string.eisenhower_drop_when,
    )
    val boxWidth = (width - row * 3) / 2
    val rows = (USUAL_LINES - 5) / 2
    boxes.forEachIndexed { index, (action, reason) ->
        val left = row + index % 2 * (boxWidth + row)
        val top = row * 3 + index / 2 * (rows + 1) * row
        val right = left + boxWidth
        canvas.drawRect(left, top, right, top + rows * row, border)
        val space = boxWidth - row
        canvas.print(fonts.word(action), left + row / 2, top + row, row * 0.7f, space, ink, fonts.printTitle)
        canvas.print(fonts.word(reason), left + row / 2, top + row * 1.7f, row * 0.5f, space, ink, fonts.print)
        for (i in 3 until rows) canvas.drawLine(left + row / 2, top + row * i, right - row / 2, top + row * i, line)
    }
}

/** A question for the morning, the hours of the day next to its tasks, and a question for the evening. */
internal fun paintFranklinDay(canvas: Canvas, step: Float, width: Float, height: Float, line: Paint, ink: Int, fonts: NoteFonts) {
    val row = lineStep(step, width, height)
    val right = width - row
    fun lines(from: Int, to: Int, left: Float = row, end: Float = right) {
        for (i in from..to) canvas.drawLine(left, row * i, end, row * i, line)
    }

    canvas.print(fonts.word(R.string.franklin_morning), row, row * 3.7f, row * 0.6f, right - row, ink, fonts.printTitle)
    lines(5, 6)

    val first = 8
    val last = first + HOURS.count()
    val middle = width * 0.56f
    val tasks = middle + row
    canvas.print(fonts.word(R.string.franklin_day), row, row * (first - 0.3f), row * 0.6f, middle - row, ink, fonts.printTitle)
    canvas.print(fonts.word(R.string.franklin_tasks), tasks, row * (first - 0.3f), row * 0.6f, right - tasks, ink, fonts.printTitle)
    lines(first, last, end = middle)
    lines(first, last, left = tasks)
    canvas.drawLine(row * 2.5f, row * first, row * 2.5f, row * last, line)
    val box = Paint(line).apply {
        style = Paint.Style.STROKE
        color = ink
    }
    HOURS.forEachIndexed { index, hour ->
        val y = row * (first + index)
        canvas.print("$hour", row * 1.2f, y + row * 0.68f, row * 0.5f, row * 1.2f, ink, fonts.print)
        canvas.drawRect(tasks + row * 0.1f, y + row * 0.25f, tasks + row * 0.6f, y + row * 0.75f, box)
    }

    canvas.print(fonts.word(R.string.franklin_evening), row, row * (last + 1.7f), row * 0.6f, right - row, ink, fonts.printTitle)
    lines(last + 3, USUAL_LINES - 1)
}
