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

    fun opacity(fraction: Float): Float {
        val x = ((fraction - .32f) / .68f).coerceIn(0f, 1f)
        return 1f - x * x * (3f - 2f * x)
    }
}
