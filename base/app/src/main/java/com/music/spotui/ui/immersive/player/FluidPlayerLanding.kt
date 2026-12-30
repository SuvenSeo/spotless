/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * One normalized landing for tap, drag, predictive Back and a reversal. A spring's tail
 * measured in device pixels used to keep this overlay intercepting Back after it looked
 * closed. Here the remaining distance, not display density, sets the duration. Compose
 * still owns the clock (including animator scale), cancellation and the current position.
 */
internal class FluidPlayerLanding(from: Float, to: Float, travel: Float, velocity: Float) {
    private val distance = to - from
    private val share = if (travel.isFinite() && travel > 0f && distance.isFinite()) {
        (abs(distance) / travel).coerceIn(0f, 1f)
    } else 0f
    private val directedSpeed = if (share > 0f && velocity.isFinite()) {
        (velocity / distance).coerceAtLeast(0f)
    } else 0f

    // A short remaining movement shouldn't spend a full 420 ms flying a few pixels.
    private val duration = 90f + ((if (distance < 0f) 420f else 345f) - 90f) * sqrt(share)
    val millis = when {
        share == 0f -> 0
        directedSpeed <= 0f -> duration.roundToInt()
        else -> minOf(duration, 3000f / directedSpeed).roundToInt().coerceAtLeast(60)
    }

    // Quartic Hermite: preserve the finger's initial velocity toward the target, then
    // arrive at exactly zero velocity and acceleration. In [0, 3] this cannot overshoot.
    private val slope = (directedSpeed * millis / 1000f).coerceIn(0f, 3f)
    fun at(fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f).toDouble()
        val u = 1.0 - t
        return (1.0 - u * u * u * (1.0 + (3.0 - slope) * t)).toFloat()
    }
}
