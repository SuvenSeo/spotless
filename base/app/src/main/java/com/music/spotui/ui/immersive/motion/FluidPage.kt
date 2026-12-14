/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.motion

/**
 * Geometry for one seekable NavHost transition. No independent animator or cached gesture
 * state: seeking to a fraction and seeking back always draw exactly the same frame.
 */
internal object FluidPage {
    const val DURATION_MS = 360
    const val TAB_FADE_MS = 220
    const val TAB_SHIFT = .105f
    const val TAB_TRAIL = .078f
    const val DEPTH = .06f
    // Scaling the foreground about its centre supplies the other 7.3% of the reveal.
    const val REVEAL = .247f

    // Unit initial velocity, decelerating to rest. No early spring overshoot when scrubbed.
    fun travel(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p + p * p * (1f - p)
    }

    private fun smooth(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p * p * (3f - 2f * p)
    }

    fun scale(away: Float): Float = 1f - .146f * away.coerceIn(0f, 1f)
    fun corner(away: Float): Float = 26f * smooth(away * 3f)

    // Keep the album legible while peeking. The underlying tab is already visible behind it;
    // never fade both full-size pages to black. The dock samples this same alpha.
    fun alpha(away: Float, tab: Boolean, switchingTabs: Boolean): Float = when {
        switchingTabs -> 1f - smooth((away - .16f) / .84f)
        tab -> 1f - .29f * away.coerceIn(0f, 1f)
        else -> 1f - smooth((away - .42f) / .58f)
    }
}
