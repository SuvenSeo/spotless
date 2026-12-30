package com.music.spotui.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.music.spotui.data.preferences.AppFont
import com.music.spotui.data.preferences.AppFontPref
import com.music.spotui.data.preferences.Look

/**
 * The Classic look's typeface: whatever Settings > Display > App font holds, Manrope
 * (SIL Open Font License 1.1, licenses/Manrope-OFL.txt) by default ([families] builds every
 * choice). Manrope is a free geometric sans close to the official app's look, with Latin,
 * Cyrillic and Greek glyphs: the Figtree it replaced had no Cyrillic, so Android drew those
 * letters with the system font and a Russian or Ukrainian interface jumped between two
 * typefaces (issue #62).
 */
val AppSans: FontFamily get() = families(AppFontPref.current(Look.CLASSIC)).text

// Kept as an alias so existing references (Theme.kt etc.) don't break.
val Montserrat: FontFamily get() = AppSans

private fun typography(family: FontFamily, display: FontFamily = family): Typography {
    val base = TextStyle(fontFamily = family)
    val title = TextStyle(fontFamily = display, fontWeight = FontWeight.Bold)
    return Typography(
        displayLarge = title, displayMedium = title, displaySmall = title,
        headlineLarge = title, headlineMedium = title, headlineSmall = title,
        titleLarge = title,
        titleMedium = title,
        titleSmall = title,
        bodyLarge = base.copy(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = base, bodySmall = base,
        labelLarge = base, labelMedium = base, labelSmall = base,
    )
}

// The scale of the font in use, made once: a screen at rest never rebuilds it, and reading the
// font reads the setting, so a screen drawn with the scale redraws when the choice changes.
private class CachedScale(val font: AppFont, val value: Typography)
@Volatile private var scale: CachedScale? = null

val Typography: Typography get() {
    val font = AppFontPref.current(Look.CLASSIC)
    scale?.takeIf { it.font == font }?.let { return it.value }
    val families = families(font)
    return typography(families.text, if (font == AppFont.SPOTLESS) families.display else families.text).also { scale = CachedScale(font, it) }
}
