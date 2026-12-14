/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import kotlin.math.roundToInt

/** The same curve in either direction: re-grabbing or cancelling never advances a second clock. */
internal fun playerBlend(value: Float, start: Float, end: Float): Float {
    val t = ((value - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Project only the next 140 ms. A short accidental pull cannot dismiss even with a noisy velocity. */
internal fun playerPullCloses(distance: Float, velocity: Float, travel: Float): Boolean {
    if (travel <= 0f || !travel.isFinite() || !distance.isFinite() || !velocity.isFinite()) return false
    val pulled = (distance / travel).coerceIn(0f, 1f)
    val speed = (velocity / travel).coerceIn(-3f, 3f)
    return pulled >= 0.055f && speed > -0.8f && pulled + speed * 0.14f >= 0.44f
}

/** Coordinates within a left-to-right time track, including at the very first and last sample. */
internal fun scrubLabelLeft(fraction: Float, width: Int, labelWidth: Int): Int =
    ((fraction.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f) * width - labelWidth / 2f)
        .roundToInt().coerceIn(0, (width - labelWidth).coerceAtLeast(0))

/** A short, deliberate upward flick opens the mini; a downward reversal returns to it. */
internal fun miniPullOpens(distance: Float, velocityY: Float, travel: Float): Boolean {
    if (travel <= 0f || !travel.isFinite() || !distance.isFinite() || !velocityY.isFinite()) return false
    val lifted = (distance / travel).coerceIn(0f, 1f)
    val speed = (velocityY / travel).coerceIn(-3f, 3f)
    return lifted >= 0.035f && speed < 0.65f && lifted - speed * 0.14f >= 0.24f
}
