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
    /** A breath of light added to the page, so the glass still shows over a flat black one. */
    val lift: Float = 0.05f,
) {
    val veil: Float get() = (baseAlpha * share).coerceIn(0f, 1f)

    companion object {
        private const val CHROME_SHARE = 0.68f

        /** The floating chrome's body, a touch lighter than its tint because the shader adds what is missing. */
        fun forChrome(tint: Color, strength: Float, light: Boolean) = ChromeGlassOptics(
            tint = tint,
            baseAlpha = bodyAlphaAt((tint.alpha - 0.075f).coerceIn(0f, 1f), strength),
            // A hair inside the readable limit on the light palette, where near-black ink is the thinner.
            groundLuma = groundLumaAt(strength, light) + if (light) 0.008f else 0f,
            light = light,
            // Apple's regular glass carries a fair share of its body, so words hold over any cover.
            share = CHROME_SHARE + (1f - CHROME_SHARE) * (strength * 2f - 1f).coerceIn(0f, 1f),
        )

        fun forChrome(tint: Color, intensity: GlassIntensity, light: Boolean) =
            forChrome(tint, intensity.strength, light)
    }
}
