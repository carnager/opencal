package io.github.carnager.opencal.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.carnager.opencal.R
import io.github.carnager.opencal.data.ThemeMode

@OptIn(ExperimentalTextApi::class)
private fun manrope(weight: Int) = Font(
    R.font.manrope,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Manrope = FontFamily(manrope(400), manrope(500), manrope(600), manrope(700), manrope(800))

private fun style(size: Double, weight: Int, tracking: Double = 0.0, line: Double = size * 1.3) = TextStyle(
    fontFamily = Manrope,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    letterSpacing = tracking.em,
    lineHeight = line.sp,
    // Digits of equal width keep times and dates lined up.
    fontFeatureSettings = "tnum",
)

private val type = Typography(
    displaySmall = style(34.0, 700, -0.02, 40.0),
    headlineMedium = style(28.0, 700, -0.02, 34.0),
    headlineSmall = style(24.0, 700, -0.015, 30.0),
    titleLarge = style(21.0, 700, -0.01, 27.0),
    titleMedium = style(16.0, 700, 0.0, 22.0),
    titleSmall = style(14.0, 700, 0.0, 20.0),
    bodyLarge = style(16.0, 500, 0.0, 23.0),
    bodyMedium = style(14.0, 500, 0.0, 20.0),
    bodySmall = style(12.5, 500, 0.0, 17.0),
    labelLarge = style(14.0, 700, 0.01, 20.0),
    labelMedium = style(12.0, 700, 0.02, 16.0),
    labelSmall = style(11.0, 700, 0.03, 15.0),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF2456A6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E4FF),
    onPrimaryContainer = Color(0xFF0A2A5E),
    secondary = Color(0xFF5A5F71),
    secondaryContainer = Color(0xFFDFE2F5),
    onSecondaryContainer = Color(0xFF171B2C),
    tertiary = Color(0xFFB4570E),
    tertiaryContainer = Color(0xFFFFDCC4),
    background = Color(0xFFF7F5F2),
    surface = Color(0xFFF7F5F2),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF1EFEC),
    surfaceContainer = Color(0xFFEBE9E6),
    surfaceContainerHigh = Color(0xFFE5E3E0),
    surfaceContainerHighest = Color(0xFFDFDDDA),
    onSurface = Color(0xFF1B1C1F),
    onSurfaceVariant = Color(0xFF5B5E66),
    outline = Color(0xFF8E9099),
    outlineVariant = Color(0xFFD6D4D1),
    error = Color(0xFFBA1A1A),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFAFC6FF),
    onPrimary = Color(0xFF0B2B61),
    primaryContainer = Color(0xFF26457F),
    onPrimaryContainer = Color(0xFFD9E4FF),
    secondary = Color(0xFFC3C6D9),
    secondaryContainer = Color(0xFF3E4354),
    onSecondaryContainer = Color(0xFFDFE2F5),
    tertiary = Color(0xFFFFB783),
    tertiaryContainer = Color(0xFF713A0A),
    background = Color(0xFF121316),
    surface = Color(0xFF121316),
    surfaceContainerLowest = Color(0xFF0D0E11),
    surfaceContainerLow = Color(0xFF1A1B1F),
    surfaceContainer = Color(0xFF1F2023),
    surfaceContainerHigh = Color(0xFF292A2D),
    surfaceContainerHighest = Color(0xFF343538),
    onSurface = Color(0xFFE4E2E6),
    onSurfaceVariant = Color(0xFFC4C6CF),
    outline = Color(0xFF8E9099),
    outlineVariant = Color(0xFF3A3B3F),
    error = Color(0xFFFFB4AB),
)

/** Colours the calendar needs beyond Material's roles. */
@Immutable
data class CalColors(
    val dark: Boolean,
    val tile: Color,
    val tileWeekend: Color,
    val tileToday: Color,
    val todayAccent: Color,
    val onTodayAccent: Color,
    val gridLine: Color,
    val nowLine: Color,
    val muted: Color,
    val ground: Color,
)

val LocalCalColors = staticCompositionLocalOf { calColors(LightScheme, false) }

private fun calColors(s: ColorScheme, dark: Boolean) = CalColors(
    dark = dark,
    tile = s.surfaceContainerLowest.let { if (dark) s.surfaceContainerLow else it },
    tileWeekend = if (dark) s.surfaceContainer else s.surfaceContainerLow.copy(alpha = 0.6f).compositeOver(s.surfaceContainerLowest),
    tileToday = s.primaryContainer.copy(alpha = if (dark) 0.42f else 0.55f).compositeOver(if (dark) s.surfaceContainerLow else s.surfaceContainerLowest),
    todayAccent = s.primary,
    onTodayAccent = s.onPrimary,
    gridLine = s.outlineVariant.copy(alpha = if (dark) 0.8f else 0.9f),
    nowLine = if (dark) Color(0xFFFF6E6E) else Color(0xFFD93025),
    muted = s.onSurfaceVariant.copy(alpha = 0.72f),
    ground = s.surface,
)

@Composable
fun OpenCalTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val context = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkScheme
        else -> LightScheme
    }
    val cal = remember(scheme, dark) { calColors(scheme, dark) }
    CompositionLocalProvider(LocalCalColors provides cal) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}

/** An event's own colour, toned down a little at night so it doesn't glare. */
fun eventFill(argb: Int, darkTheme: Boolean): Color {
    val c = Color(argb).copy(alpha = 1f)
    return if (darkTheme) c.copy(alpha = 0.78f).compositeOver(Color(0xFF16171A)) else c
}

/** Black or white, whichever reads better on [fill]. */
fun onFill(fill: Color): Color = if (fill.luminance() > 0.42f) Color(0xFF15161A) else Color.White
