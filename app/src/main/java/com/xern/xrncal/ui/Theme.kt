package com.xern.xrncal.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.xern.xrncal.R

/**
 * The colours: One Calendar's phone themes (light: #F5F5F5 bars on a white page; dark: #36373B
 * bars on #202125), with the laptop xrncal's own: its red for today (#eb5757 light, #f0616d
 * dark), its accent (#2383e2 light, the blurple #5865f2 dark), and its moon colours for mùng 1
 * and rằm (teal and gold, far from today's red and from each other).
 */
@Immutable
data class Ink(
    val page: Color,
    val bar: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val line: Color,
    val todayCell: Color,
    val today: Color,
    val accent: Color,
    val accentTint: Color,
    val sheet: Color,
    val field: Color,
    val lunar: Color,
    val warn: Color,
    /** Mùng 1, the new moon: teal. */
    val moonNew: Color,
    /** Rằm, the full moon: gold. */
    val moonFull: Color,
    /** Full screens over the calendar (the editor, Options): always solid. */
    val screen: Color = page,
    /** A wallpaper is behind the views, which are then see-through. */
    val wallpaper: Boolean = false,
    /** The editor's page, and the cards its rows sit on. */
    val ground: Color = page,
    val card: Color = sheet,
    /** These colours before a wallpaper made them see-through; null when none did. */
    private val under: Ink? = null,
) {
    /** The colours for a page that covers the wallpaper: greys meant for a picture behind them are too bright on it. */
    val solid: Ink get() = under ?: this

    /**
     * These colours over a wallpaper: the page see-through, the bars darker (lighter in the light
     * theme), the lines faint, as the laptop and One Calendar's themes draw them.
     */
    fun overWallpaper(dark: Boolean): Ink = if (dark) {
        copy(page = Color(0x6B000000), bar = Color(0x8C000000), line = Color(0x2EFFFFFF), todayCell = Color(0x1FFFFFFF), faint = Color(0x80FFFFFF), lunar = Color(0xB3FFFFFF), muted = Color(0xD9FFFFFF), screen = page, wallpaper = true, under = this)
    } else {
        copy(page = Color(0x8CFFFFFF), bar = Color(0xB3F5F5F5), line = Color(0x33000000), todayCell = Color(0x1A000000), screen = page, wallpaper = true, under = this)
    }

    companion object {
        val Light = Ink(
            page = Color(0xFFFFFFFF), bar = Color(0xFFF5F5F5), text = Color(0xFF1B1B1B), muted = Color(0xFF6E6E6E), faint = Color(0xFFBDBDBD),
            line = Color(0xFFE6E6E6), todayCell = Color(0xFFF7F7F7), today = Color(0xFFEB5757), accent = Color(0xFF2383E2), accentTint = Color(0xFFE5F0FB),
            sheet = Color(0xFFFFFFFF), field = Color(0xFFF0F0F0), lunar = Color(0xFF9A9A9A), warn = Color(0xFFD93025),
            moonNew = Color(0xFF0B7166), moonFull = Color(0xFF8A5A00), ground = Color(0xFFF3F3F4),
        )
        val Dark = Ink(
            page = Color(0xFF202125), bar = Color(0xFF36373B), text = Color(0xFFF1F1F1), muted = Color(0xFFA8A8AC), faint = Color(0xFF5C5D61),
            line = Color(0xFF34353A), todayCell = Color(0xFF2A2B30), today = Color(0xFFF0616D), accent = Color(0xFF5865F2), accentTint = Color(0xFF34375A),
            sheet = Color(0xFF2B2C31), field = Color(0xFF36373B), lunar = Color(0xFF85868B), warn = Color(0xFFFF6B5E),
            moonNew = Color(0xFF4FD1C1), moonFull = Color(0xFFF2C14E),
        )
    }
}

val LocalInk = staticCompositionLocalOf { Ink.Light }

/** White on a calendar colour, or near-black on a light one. */
fun onColor(c: Color): Color = if (c.luminance() > 0.6f) Color(0xFF1B1B1B) else Color.White

/**
 * MiSans Latin for every text and figure. Bold and heavier come from the variable font at weights
 * 630 and 700, since the static Bold draws "@" as "&".
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val MiSans = FontFamily(
    Font(R.font.misans_regular, FontWeight.Normal),
    Font(R.font.misans_medium, FontWeight.Medium),
    Font(R.font.misans_demibold, FontWeight.SemiBold),
    Font(R.font.misans_vf, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(630))),
    Font(R.font.misans_vf, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

fun type(size: Int, weight: FontWeight = FontWeight.Normal, color: Color = Color.Unspecified, lineHeight: TextUnit = 1.3.em) = TextStyle(
    fontFamily = MiSans,
    fontSize = size.sp,
    fontWeight = weight,
    color = color,
    lineHeight = lineHeight,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/**
 * An event block's title in the day and week grids: a word that doesn't fit the line goes whole
 * onto the next one, as One Calendar wraps it, never split with a hyphen ("Swim-ming"). Only a
 * word wider than the whole column is broken, where it must.
 */
fun chip(size: Int, color: Color, lineHeight: TextUnit = 1.3.em) = type(size, FontWeight.Medium, color, lineHeight).copy(
    hyphens = androidx.compose.ui.text.style.Hyphens.None,
    lineBreak = androidx.compose.ui.text.style.LineBreak.Simple,
)

/**
 * The app's colours: light or dark, with [signal] for today and the time line, and see-through
 * views when a [wallpaper] is behind them.
 */
@Composable
fun XrnTheme(dark: Boolean = isSystemInDarkTheme(), wallpaper: Boolean = false, signal: Color? = null, content: @Composable () -> Unit) {
    val base = (if (dark) Ink.Dark else Ink.Light).let { if (signal != null) it.copy(today = signal) else it }
    val ink = if (wallpaper) base.overWallpaper(dark) else base
    val scheme = if (dark) {
        darkColorScheme(primary = ink.accent, onPrimary = Color.White, background = ink.screen, surface = ink.sheet, onSurface = ink.text, surfaceVariant = ink.field, onSurfaceVariant = ink.muted, outline = ink.line, surfaceContainerHigh = ink.sheet, surfaceContainerHighest = ink.field, surfaceContainer = ink.sheet, surfaceContainerLow = ink.sheet, secondaryContainer = ink.accentTint)
    } else {
        lightColorScheme(primary = ink.accent, onPrimary = Color.White, background = ink.screen, surface = ink.sheet, onSurface = ink.text, surfaceVariant = ink.field, onSurfaceVariant = ink.muted, outline = ink.line, surfaceContainerHigh = ink.sheet, surfaceContainerHighest = ink.field, surfaceContainer = ink.sheet, surfaceContainerLow = ink.sheet, secondaryContainer = ink.accentTint)
    }
    val t = Typography()
    val typography = Typography(
        bodyLarge = t.bodyLarge.copy(fontFamily = MiSans),
        bodyMedium = t.bodyMedium.copy(fontFamily = MiSans),
        bodySmall = t.bodySmall.copy(fontFamily = MiSans),
        labelLarge = t.labelLarge.copy(fontFamily = MiSans),
        labelMedium = t.labelMedium.copy(fontFamily = MiSans),
        labelSmall = t.labelSmall.copy(fontFamily = MiSans),
        titleLarge = t.titleLarge.copy(fontFamily = MiSans),
        titleMedium = t.titleMedium.copy(fontFamily = MiSans),
        titleSmall = t.titleSmall.copy(fontFamily = MiSans),
        headlineSmall = t.headlineSmall.copy(fontFamily = MiSans),
    )
    CompositionLocalProvider(LocalInk provides ink) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
