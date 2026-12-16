/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.ui.graphics.Color
import com.music.spotui.data.preferences.GlassIntensity

/**
 * Only the thin floating chrome uses this optical treatment. The shader estimates local contrast
 * from the already-refracted pixel: no screenshots, readback, second sample layer or cache.
 */
internal data class ChromeGlassOptics(
    val tint: Color,
    val baseAlpha: Float,
    val groundLuma: Float,
    val light: Boolean,
) {
    companion object {
        fun forChrome(tint: Color, intensity: GlassIntensity, light: Boolean): ChromeGlassOptics {
            val goal = when (intensity) {
                GlassIntensity.CLEAR -> if (light) 0.75f else 0.34f
                GlassIntensity.BALANCED -> if (light) 0.818f else 0.275f
                GlassIntensity.STRONG -> if (light) 0.86f else 0.239f
            }
            return ChromeGlassOptics(
                tint = tint,
                baseAlpha = ((tint.alpha - 0.075f) * intensity.bodyScale).coerceIn(0f, 1f),
                groundLuma = goal,
                light = light,
            )
        }
    }
}
