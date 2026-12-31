/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.sheets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.myspoti.power.EnergySettings
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.screens.LocalEditorialArtwork
import com.music.spotui.ui.immersive.screens.themedGround

/**
 * The colour a page took from its cover, for the sheets opened over it, on the pages that keep the
 * theme's own ink (an artist, a show). The pages with an ink of their own say it through
 * [LocalEditorialArtwork].
 */
internal val LocalSheetPageColour = compositionLocalOf<Color?> { null }

/** How much of the page's colour a sheet takes. */
private const val DARK_SHARE = 0.55f
private const val LIGHT_SHARE = 0.45f

/**
 * How light a dark sheet may get, and how dark a light one. At these the theme's quiet words and a
 * cover's accent still reach 4.5:1 on the sheet's own body; the glass keeps its floor over the page.
 */
internal const val DARK_SHEET_MOST = 0.020f
internal const val LIGHT_SHEET_LEAST = 0.895f

/** The body's weight, as the glass has it on a surface as large as a sheet. */
private const val SHEET_BODY = 0.62f

/** [glass], the look's own material, warmed with the colour of the [page] under it: a hint, not a repaint. */
internal fun sheetTintOf(page: Color, glass: Color, light: Boolean): Color =
    themedGround(
        lerp(glass.copy(alpha = 1f), page.copy(alpha = 1f), if (light) LIGHT_SHARE else DARK_SHARE),
        light, darkMost = DARK_SHEET_MOST, lightLeast = LIGHT_SHEET_LEAST,
    )

/** The colour of the page this sheet is opened from, or null where the page has none of its own. */
@Composable
internal fun sheetPageColour(): Color? = LocalEditorialArtwork.current?.ground ?: LocalSheetPageColour.current

/** The tint of a sheet over [page]; null keeps the look's glass, as pure black screens always do. */
@Composable
internal fun rememberSheetTint(page: Color?): Color? {
    val light = Immersive.light
    if (page == null || (!light && EnergySettings.oledBlack)) return null
    val glass = Immersive.GlassGround
    return remember(page, glass, light) { sheetTintOf(page, glass, light).copy(alpha = SHEET_BODY) }
}
