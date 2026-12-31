package com.cpsauldev.sapere

import android.content.res.AssetManager
import android.os.Build
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.expressiveLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cpsauldev.sapere.core.NativeCore
import com.cpsauldev.sapere.core.NoteFonts

/** Material 3 Expressive, with the color that the person chose or the ones of the device where it has them. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SapereTheme(content: @Composable () -> Unit) {
    val isDark = isDarkTheme()
    val context = LocalContext.current
    val settings = Settings.of(context)
    val accent = settings.accentColor
    val colors = when {
        accent != 0 && !settings.prefersGray -> remember(accent, isDark) { colorsFrom(accent, isDark) }
        settings.isEink -> if (isDark) darkInkColors else inkColors
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        isDark -> darkColorScheme()
        else -> expressiveLightColorScheme()
    }
    val typography = if (settings.usesLegibleFont) remember { legibleTypography(context.assets) } else Typography()
    if (settings.isEink) {
        MaterialExpressiveTheme(colorScheme = colors, motionScheme = NoMotion, typography = typography) {
            CompositionLocalProvider(
                LocalRippleConfiguration provides null,
                // Lists don't stretch at their ends
                LocalOverscrollFactory provides null,
                content = content,
            )
        }
    } else {
        MaterialExpressiveTheme(colorScheme = colors, typography = typography, content = content)
    }
}

/** Each frame of an animation leaves a trace on an electronic ink screen. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private object NoMotion : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = snap()
}

/** Black on white, with few grays, which is what electronic ink shows best. */
private val inkColors = Color(0xFFE6E6E6).let { light ->
    lightColorScheme(
        primary = Color.Black,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFCCCCCC),
        onPrimaryContainer = Color.Black,
        secondary = Color(0xFF333333),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFCCCCCC),
        onSecondaryContainer = Color.Black,
        tertiary = Color(0xFF333333),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFCCCCCC),
        onTertiaryContainer = Color.Black,
        error = Color.Black,
        onError = Color.White,
        errorContainer = Color(0xFFCCCCCC),
        onErrorContainer = Color.Black,
        background = Color.White,
        onBackground = Color.Black,
        surface = Color.White,
        onSurface = Color.Black,
        surfaceVariant = light,
        onSurfaceVariant = Color(0xFF333333),
        surfaceTint = Color.Black,
        inverseSurface = Color.Black,
        inverseOnSurface = Color.White,
        inversePrimary = Color.White,
        outline = Color(0xFF333333),
        outlineVariant = Color(0xFF808080),
        surfaceBright = Color.White,
        surfaceDim = light,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF5F5F5),
        surfaceContainer = Color(0xFFF0F0F0),
        surfaceContainerHigh = light,
        surfaceContainerHighest = light,
    )
}

/** The same, white on black. */
private val darkInkColors = Color(0xFF333333).let { dark ->
    darkColorScheme(
        primary = Color.White,
        onPrimary = Color.Black,
        primaryContainer = Color(0xFF4D4D4D),
        onPrimaryContainer = Color.White,
        secondary = Color(0xFFCCCCCC),
        onSecondary = Color.Black,
        secondaryContainer = Color(0xFF4D4D4D),
        onSecondaryContainer = Color.White,
        tertiary = Color(0xFFCCCCCC),
        onTertiary = Color.Black,
        tertiaryContainer = Color(0xFF4D4D4D),
        onTertiaryContainer = Color.White,
        error = Color.White,
        onError = Color.Black,
        errorContainer = Color(0xFF4D4D4D),
        onErrorContainer = Color.White,
        background = Color.Black,
        onBackground = Color.White,
        surface = Color.Black,
        onSurface = Color.White,
        surfaceVariant = dark,
        onSurfaceVariant = Color(0xFFCCCCCC),
        surfaceTint = Color.White,
        inverseSurface = Color.White,
        inverseOnSurface = Color.Black,
        inversePrimary = Color.Black,
        outline = Color(0xFFCCCCCC),
        outlineVariant = Color(0xFF808080),
        surfaceBright = dark,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF1A1A1A),
        surfaceContainer = Color(0xFF1F1F1F),
        surfaceContainerHigh = dark,
        surfaceContainerHighest = dark,
    )
}

/** Whether what is on the screen can only be gray. */
@Composable
fun isGray() = Settings.of(LocalContext.current).prefersGray

private val withoutColors = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** For what has its own colors, such as a cover, on screens that can only show grays. */
@Composable
fun Modifier.inGrays() = if (isGray()) graphicsLayer { colorFilter = withoutColors } else this

@Composable
fun isDarkTheme() = when (Settings.of(LocalContext.current).theme) {
    // Electronic ink doesn't shine, so there's no reason to be dark at night
    ThemeChoice.System -> isSystemInDarkTheme() && !Settings.of(LocalContext.current).isEink
    ThemeChoice.Light -> false
    ThemeChoice.Dark -> true
}

private fun colorsFrom(accent: Int, isDark: Boolean): ColorScheme {
    val colors = NativeCore.themeColors(accent, isDark)
    return (if (isDark) darkColorScheme() else lightColorScheme()).copy(
        primary = Color(colors[0]),
        onPrimary = Color(colors[1]),
        primaryContainer = Color(colors[2]),
        onPrimaryContainer = Color(colors[3]),
        inversePrimary = Color(colors[4]),
        secondary = Color(colors[5]),
        onSecondary = Color(colors[6]),
        secondaryContainer = Color(colors[7]),
        onSecondaryContainer = Color(colors[8]),
        tertiary = Color(colors[9]),
        onTertiary = Color(colors[10]),
        tertiaryContainer = Color(colors[11]),
        onTertiaryContainer = Color(colors[12]),
        background = Color(colors[13]),
        onBackground = Color(colors[14]),
        surface = Color(colors[15]),
        onSurface = Color(colors[16]),
        surfaceVariant = Color(colors[17]),
        onSurfaceVariant = Color(colors[18]),
        surfaceTint = Color(colors[19]),
        inverseSurface = Color(colors[20]),
        inverseOnSurface = Color(colors[21]),
        error = Color(colors[22]),
        onError = Color(colors[23]),
        errorContainer = Color(colors[24]),
        onErrorContainer = Color(colors[25]),
        outline = Color(colors[26]),
        outlineVariant = Color(colors[27]),
        scrim = Color(colors[28]),
        surfaceBright = Color(colors[29]),
        surfaceDim = Color(colors[30]),
        surfaceContainer = Color(colors[31]),
        surfaceContainerHigh = Color(colors[32]),
        surfaceContainerHighest = Color(colors[33]),
        surfaceContainerLow = Color(colors[34]),
        surfaceContainerLowest = Color(colors[35]),
    )
}

private fun legibleTypography(assets: AssetManager): Typography {
    fun font(name: String, weight: FontWeight) =
        Font("Atkinson_Hyperlegible_Next/AtkinsonHyperlegibleNext-$name.ttf", assets, weight)
    val family = FontFamily(
        font("Regular", FontWeight.Normal),
        font("Medium", FontWeight.Medium),
        font("SemiBold", FontWeight.SemiBold),
    )
    return Typography(fontFamily = family)
}

/** Whether pages are dark now. */
@Composable
fun invertsPages() = isDarkTheme() && Settings.of(LocalContext.current).invertsPages

/** Whether there's space for more than on a phone. */
@Composable
fun isWide() = windowWidth() >= 600.dp

/** A phone, also when it's lying down. */
@Composable
fun isPhone() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.run { minOf(width, height) }.toDp() } < 600.dp

/** A page doesn't use the whole height of these phones, so there is space for more bars. */
@Composable
fun isTall() = !isWide() && with(LocalWindowInfo.current.containerSize) { height >= 1.9f * width }

@Composable
fun windowWidth() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }

private var loadedFonts: NoteFonts? = null

/** The fonts for typed text, which are only loaded once. */
@Composable
fun noteFonts(): NoteFonts {
    val context = LocalContext.current.applicationContext
    return loadedFonts ?: NoteFonts(context).also { loadedFonts = it }
}
