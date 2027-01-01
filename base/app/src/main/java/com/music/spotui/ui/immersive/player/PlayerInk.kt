/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.music.spotui.ui.look.MeshPalette
import com.music.spotui.ui.look.meshTextGround

/**
 * What the player's words are drawn in over one song's backdrop: [tint] for the quiet lines and
 * the glyphs, no fainter than [quiet], over a backdrop taken down (or up, in light) by [veil].
 */
@Immutable
internal data class PlayerInk(val tint: Color, val quiet: Float, val veil: Float)

/** How faint a clock, an artist line or a source line may be on the song that plays. */
internal val LocalPlayerQuiet = compositionLocalOf { 0.72f }

/** Small text needs 4.5:1; a little over it, since a cover is never one flat colour. */
private const val QUIET_CONTRAST = 4.6f
private const val TINT_CONTRAST = 5.2f
private const val TITLE_CONTRAST = 5.6f
private const val FAINTEST = 0.60f
private const val HEAVIEST_VEIL = 0.60f

internal fun contrastOf(a: Color, b: Color): Float {
    val x = a.luminance()
    val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/**
 * Picks the ink for [ground]: the backdrop is veiled only as far as the title's own [ink] needs,
 * the cover's [tint] is taken towards that ink until it reads, then thinned out for the quiet
 * lines as far as small text allows.
 */
internal fun playerInk(ground: Color, tint: Color, ink: Color, scrim: Color): PlayerInk {
    var veil = 0f
    var page = ground
    while (veil < HEAVIEST_VEIL && contrastOf(ink, page) < TITLE_CONTRAST) {
        veil = (veil + 0.04f).coerceAtMost(HEAVIEST_VEIL)
        page = scrim.copy(alpha = veil).compositeOver(ground)
    }
    var solid = tint
    var share = 0f
    while (share < 1f && contrastOf(solid, page) < TINT_CONTRAST) {
        share = (share + 0.1f).coerceAtMost(1f)
        solid = lerp(tint, ink, share)
    }
    var quiet = FAINTEST
    while (quiet < 1f && contrastOf(solid.copy(alpha = quiet).compositeOver(page), page) < QUIET_CONTRAST) {
        quiet = (quiet + 0.02f).coerceAtMost(1f)
    }
    return PlayerInk(solid, quiet, veil)
}

/** The ink over the Original player's mesh, washed pale in light (see OriginalImmersivePlayer). */
internal fun meshPlayerInk(palette: MeshPalette, light: Boolean, ink: Color, scrim: Color): PlayerInk {
    val field = meshTextGround(palette, darkest = light)
    val ground = if (light) Color.White.copy(alpha = ORIGINAL_LIGHT_WASH).compositeOver(field) else field
    return playerInk(ground, playerTintOf(palette), ink, scrim)
}

/** The ink over the Full bleed player's frost, at the height of the credits and the clocks. */
internal fun frostPlayerInk(palette: MeshPalette, light: Boolean, ink: Color, scrim: Color): PlayerInk {
    val tone = layaPaletteBackground(palette)
    val art = (if (light) palette.colors.minByOrNull { it.luminance() } else palette.colors.maxByOrNull { it.luminance() }) ?: tone
    return playerInk(tone.copy(alpha = 0.76f).compositeOver(art.copy(alpha = 1f)), playerTintOf(palette), ink, scrim)
}

/** The white wash the Original player lays over its mesh in the light appearance. */
internal const val ORIGINAL_LIGHT_WASH = 0.72f
