package com.cpsauldev.sapere.books

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.cpsauldev.sapere.R
import com.cpsauldev.sapere.Settings
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.navigator.preferences.Color as ReadiumColor

val TEXT_SIZES = 0.6f..2.6f
const val TEXT_SIZE_STEP = 0.1f

/** 0 is the one of the book. */
val LINE_HEIGHTS = listOf(0f, 1.3f, 1.5f, 1.8f)
val MARGINS = listOf(0.5f, 1f, 1.8f)

enum class BookFont(@StringRes val label: Int, val family: FontFamily?) {
    Original(R.string.original, null),
    Serif(R.string.font_serif, FontFamily.SERIF),
    Sans(R.string.font_sans, FontFamily.SANS_SERIF),
    Dyslexic(R.string.font_dyslexic, FontFamily.OPEN_DYSLEXIC),
}

/** [background] and [text] are null if they depend on the theme of the app. */
enum class BookTheme(@StringRes val label: Int, val background: Color?, val text: Color?) {
    Automatic(R.string.theme_system, null, null),
    Light(R.string.theme_light, Color.White, Color(0xFF1B1B1B)),
    Sepia(R.string.theme_sepia, Color(0xFFF8EFDD), Color(0xFF3B2F20)),
    Dark(R.string.theme_dark, Color(0xFF121212), Color(0xFFDADADA)),
}

/** The colors of the pages. */
class PageColors(val background: Color, val text: Color) {
    val isDark get() = background.red < 0.5f
}

fun Settings.pageColors(isDark: Boolean): PageColors {
    val theme = if (bookTheme == BookTheme.Automatic) if (isDark) BookTheme.Dark else BookTheme.Light else bookTheme
    return when {
        // Electronic ink imitates other tones with dots
        isEink && theme == BookTheme.Dark -> PageColors(Color.Black, Color.White)
        isEink -> PageColors(Color.White, Color.Black)
        else -> PageColors(theme.background ?: Color.White, theme.text ?: Color.Black)
    }
}

private fun Color.toReadium() = ReadiumColor(android.graphics.Color.argb(255, (red * 255 + .5f).toInt(), (green * 255 + .5f).toInt(), (blue * 255 + .5f).toInt()))

@OptIn(ExperimentalReadiumApi::class)
fun Settings.bookPreferences(colors: PageColors) = EpubPreferences(
    // For the headings and the links, which have their own colors
    theme = if (colors.isDark) Theme.DARK else Theme.LIGHT,
    backgroundColor = colors.background.toReadium(),
    textColor = colors.text.toReadium(),
    fontFamily = bookFont.family,
    fontSize = bookTextSize.toDouble(),
    lineHeight = bookLineHeight.takeIf { it > 0 }?.toDouble(),
    pageMargins = bookMargins.toDouble(),
    // The book decides unless the person has changed something
    publisherStyles = bookLineHeight == 0f && bookJustifies,
    textAlign = if (bookJustifies) TextAlign.JUSTIFY else TextAlign.START,
    scroll = false,
)
