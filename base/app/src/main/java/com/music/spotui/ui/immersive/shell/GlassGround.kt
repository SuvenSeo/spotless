/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.ui.graphics.Color

/*
 * The arithmetic behind readable glass. "Luma" is the shader's own measure: the sRGB channels
 * weighted 0.2126 / 0.7152 / 0.0722, without linearising them.
 *
 * The goals are where a secondary label (the ink at 60%) still reaches 4.5:1 on the finished glass:
 * a dark body no lighter than 0.272, a light body no darker than 0.822.
 */
internal const val DARK_GROUND_LUMA = 0.272f
internal const val LIGHT_GROUND_LUMA = 0.822f

/** A dark tint above this, or a light one below [LIGHT_TINT_LUMA], leaves the page no room to show. */
private const val DARK_TINT_LUMA = 0.15f
private const val LIGHT_TINT_LUMA = 0.95f

/** How far a theme's colour is taken towards its own grey. */
private const val TINT_QUIET = 0.65f

internal fun lumaOf(c: Color): Float = c.red * 0.2126f + c.green * 0.7152f + c.blue * 0.0722f

/**
 * A theme's surface colour as a glass tint: its hue kept but quieter (a pure red or blue reads
 * lighter than its luma), and dark or pale enough for the words on it.
 */
internal fun glassGroundOf(surface: Color, light: Boolean): Color {
    val luma = lumaOf(surface)
    val c = lerpChannels(surface, luma, TINT_QUIET)
    return if (light) {
        if (luma >= LIGHT_TINT_LUMA) c else lerpChannels(c, 1f, (LIGHT_TINT_LUMA - luma) / (1f - luma))
    } else {
        if (luma <= DARK_TINT_LUMA) c else lerpChannels(c, 0f, 1f - DARK_TINT_LUMA / luma)
    }
}

/** Plain sRGB mixing: Compose's own lerp works in Oklab, where the luma would not land on the goal. */
private fun lerpChannels(c: Color, to: Float, t: Float) = Color(
    (c.red + (to - c.red) * t).coerceIn(0f, 1f),
    (c.green + (to - c.green) * t).coerceIn(0f, 1f),
    (c.blue + (to - c.blue) * t).coerceIn(0f, 1f),
)

/** The luma the finished glass may reach at [strength] (0 clear, 1 solid): never past the readable goal. */
internal fun groundLumaAt(strength: Float, light: Boolean): Float {
    val s = strength.coerceIn(0f, 1f)
    return if (light) {
        if (s < 0.5f) mix(LIGHT_GROUND_LUMA, 0.832f, s * 2f) else mix(0.832f, 0.90f, s * 2f - 1f)
    } else {
        if (s < 0.5f) mix(DARK_GROUND_LUMA, 0.268f, s * 2f) else mix(0.268f, 0.20f, s * 2f - 1f)
    }
}

/**
 * The least a flat body of [tint] must cover so its labels read over anything, a white page under
 * dark glass or a black one under light glass. For the glass that cannot measure the page as it
 * draws (Android 12, Frosted, shapes the lens does not know).
 */
internal fun readableBodyAlpha(tint: Color, strength: Float, light: Boolean): Float {
    val goal = groundLumaAt(strength, light)
    val luma = lumaOf(tint)
    val need = if (light) goal / luma.coerceAtLeast(0.001f) else (1f - goal) / (1f - luma).coerceAtLeast(0.001f)
    return need.coerceIn(0f, 1f)
}

/** [alpha] on the Clear to Solid scale: thinner towards 0, as tuned at a half, opaque at 1. */
internal fun bodyAlphaAt(alpha: Float, strength: Float): Float {
    val s = strength.coerceIn(0f, 1f)
    return (if (s < 0.5f) alpha * mix(0.6f, 1f, s * 2f) else mix(alpha, 1f, s * 2f - 1f)).coerceIn(0f, 1f)
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
