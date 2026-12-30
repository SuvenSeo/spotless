/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import kotlin.math.abs

/** One normalized travel axis for every measured top-bar height. 0 = shown, 1 = hidden. */
internal object HomeBarTravel {
    fun drag(fraction: Float, consumedY: Float, availableY: Float, totalX: Float, height: Int): Float {
        val totalY = consumedY + availableY
        if (height <= 0 || totalY == 0f || abs(totalX) >= abs(totalY)) return fraction
        // Only hide if the feed actually moved. Pull-down can reveal even at the top edge.
        val delta = if (totalY > 0f) totalY else consumedY
        return (fraction - delta / height).coerceIn(0f, 1f)
    }

    fun settle(fraction: Float, velocityY: Float, decisiveVelocity: Float): Float = when {
        fraction <= 0f -> 0f
        fraction >= 1f -> 1f
        velocityY >= decisiveVelocity -> 0f
        velocityY <= -decisiveVelocity -> 1f
        fraction >= .5f -> 1f
        else -> 0f
    }

    /** Carry the finger's projected release velocity into a monotonic Hermite landing.
     * A 10% nudge should not spend the same 245ms in flight as a full reveal. */
    internal class Landing(
        private val start: Float, private val target: Float, velocityY: Float, height: Int,
    ) {
        private val distance = target - start
        val millis = (70f + (if (target == 0f) 175f else 135f) *
            kotlin.math.sqrt(abs(distance))).toInt()
        private val tangent = if (height <= 0 || distance == 0f) 0f else
            (-velocityY * millis / (1000f * height * distance)).coerceIn(0f, 3f)

        fun at(progress: Float): Float {
            val t = progress.coerceIn(0f, 1f)
            val u = 1f - t
            val eased = t * t * (3f - 2f * t) + tangent * t * u * u
            return (start + distance * eased).coerceIn(0f, 1f)
        }
    }

    fun opacity(fraction: Float): Float {
        val x = ((fraction - .32f) / .68f).coerceIn(0f, 1f)
        return 1f - x * x * (3f - 2f * x)
    }
}
