/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.ui.graphics.Color
import com.music.spotui.data.preferences.GlassIntensity

/**
 * What the lens shader needs to keep the words on a glass surface readable. It estimates local
 * contrast from the already-refracted pixel: no screenshots, readback, second sample layer or cache.
 *
 * [edge] also draws the floating chrome's own rim and bevel; other surfaces keep the shared highlight.
 */
internal data class ChromeGlassOptics(
    val tint: Color,
    val baseAlpha: Float,
    val groundLuma: Float,
    val light: Boolean,
    val edge: Boolean = true,
) {
    companion object {
        /** The floating chrome's body, a touch lighter than its tint because the shader adds what is missing. */
        fun forChrome(tint: Color, strength: Float, light: Boolean) = ChromeGlassOptics(
            tint = tint,
            baseAlpha = bodyAlphaAt((tint.alpha - 0.075f).coerceIn(0f, 1f), strength),
            groundLuma = groundLumaAt(strength, light),
            light = light,
        )

        fun forChrome(tint: Color, intensity: GlassIntensity, light: Boolean) =
            forChrome(tint, intensity.strength, light)
    }
}
