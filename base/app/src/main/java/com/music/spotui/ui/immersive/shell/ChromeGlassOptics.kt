/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.ui.graphics.Color
import com.music.spotui.data.preferences.GlassIntensity

/**
 * The body of a Liquid Glass surface. The lens shader keeps the words readable by scaling down the
 * light of the page behind them (up, on the light palette), so the theme's colour only has to be a
 * thin [veil] and the page's colours stay themselves.
 */
internal data class ChromeGlassOptics(
    val tint: Color,
    val baseAlpha: Float,
    val groundLuma: Float,
    val light: Boolean,
    /** The share of [baseAlpha] laid over the page: half up to a half strength, all of it at Solid. */
    val share: Float = 0.5f,
) {
    val veil: Float get() = (baseAlpha * share).coerceIn(0f, 1f)

    /** A breath of light added to the page, so the glass still shows over a flat black one. */
    val lift: Float get() = 0.05f

    companion object {
        /** The floating chrome's body, a touch lighter than its tint because the shader adds what is missing. */
        fun forChrome(tint: Color, strength: Float, light: Boolean) = ChromeGlassOptics(
            tint = tint,
            baseAlpha = bodyAlphaAt((tint.alpha - 0.075f).coerceIn(0f, 1f), strength),
            // A hair inside the readable limit on the light palette, where near-black ink is the thinner.
            groundLuma = groundLumaAt(strength, light) + if (light) 0.008f else 0f,
            light = light,
            share = 0.5f + 0.5f * (strength * 2f - 1f).coerceIn(0f, 1f),
        )

        fun forChrome(tint: Color, intensity: GlassIntensity, light: Boolean) =
            forChrome(tint, intensity.strength, light)
    }
}
