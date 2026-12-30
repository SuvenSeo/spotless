/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.screens

internal const val WelcomeRevealNanos = 420_000_000L

/** A small ease-out, clamped so the existing marquee can keep running without repeating it. */
internal fun welcomeArrival(elapsedNanos: Long): Float {
    val rest = 1f - (elapsedNanos / WelcomeRevealNanos.toFloat()).coerceIn(0f, 1f)
    return 1f - rest * rest * rest
}

/** Only values in 0..1 are on the artwork. */
internal fun welcomeGlintPosition(elapsedNanos: Long): Float =
    (elapsedNanos - WelcomeRevealNanos) / 3_600_000_000f
