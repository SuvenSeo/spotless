/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A tiny, stationary extension of the sleeve's top edge. The first 48 rows occupy the
 * measured header; the rest feather over the first 9% of the actual square. Blur and
 * opacity are baked here once on Glide's worker, not in a Compose frame or a screenshot.
 */
internal object ApertureOptics {
    const val EDGE = 64
    const val HEADER = 48
    const val OVERLAP = .09f

    // Zero slope at each end keeps the original pixels continuous even on bright covers.
    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

    /** A narrow join between two already-softened edges. First EDGE entries are the
     * left rim, the second EDGE entries the right. Never read the full artwork here. */
    const val JOIN = 33

    fun blendRims(leftPage: IntArray, rightPage: IntArray): IntArray {
        require(leftPage.size == 2 * EDGE && rightPage.size == 2 * EDGE)
        val join = IntArray(JOIN * EDGE)
        for (x in 0 until JOIN) {
            val t = x.toFloat() / (JOIN - 1)
            val mix = smooth(t)
            val strength = smooth(1f - abs(2f * t - 1f))
            for (y in 0 until EDGE) {
                val left = leftPage[EDGE + y]
                val right = rightPage[y]
                // Fade into the original feather before reaching the clear print.
                val fade = smooth(((y - HEADER / 2f) / (EDGE - 1f - HEADER / 2f)).coerceIn(0f, 1f))
                val alpha = (255f * strength * (1f - fade)).roundToInt()
                fun channel(shift: Int): Int {
                    val a = (left ushr shift) and 255
                    val b = (right ushr shift) and 255
                    return (a + (b - a) * mix).roundToInt()
                }
                join[y * JOIN + x] = (alpha shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
            }
        }
        return join
    }

    // Finger travel is the only input. Returning from a cancelled peek retraces the same curve.
    fun joinStrength(travel: Float): Float =
        smooth((minOf(travel, 1f - travel) / .10f).coerceIn(0f, 1f))

    fun render(pixels: IntArray, light: Boolean): IntArray {
        require(pixels.size == EDGE * EDGE)
        val result = IntArray(pixels.size)
        val row = FloatArray(EDGE * 3)
        val neutral = if (light) 224f else 32f
        for (y in 0 until EDGE) {
            val above = (HEADER - 1 - y).coerceAtLeast(0) / (HEADER - 1f)
            val below = (y - HEADER).coerceAtLeast(0) / (EDGE - HEADER - 1f)
            // A softened reflection, not a stretched line or a second readable copy of the art.
            val sourceY = (above * .32f + below * OVERLAP) * (EDGE - 1)
            val radius = 4f + 8f * above - 2.5f * below
            val reach = ceil(radius).toInt()
            val alpha = ((1f - smooth(below)) * 255).roundToInt()
            val protection = smooth(((HEADER - 1 - y) / 4f).coerceIn(0f, 1f))

            // Separable tent filter. Truncate and renormalize at the edge rather than
            // sampling transparent black or borrowing the opposite side of the sleeve.
            for (x in 0 until EDGE) {
                var red = 0f
                var green = 0f
                var blue = 0f
                var total = 0f
                val center = sourceY.toInt()
                for (i in maxOf(0, center - reach)..minOf(EDGE - 1, center + reach)) {
                    val weight = (radius - abs(sourceY - i)).coerceAtLeast(0f)
                    val color = pixels[i * EDGE + x]
                    val a = (color ushr 24) / 255f
                    val base = neutral * (1f - a)
                    red += (base + ((color ushr 16) and 255) * a) * weight
                    green += (base + ((color ushr 8) and 255) * a) * weight
                    blue += (base + (color and 255) * a) * weight
                    total += weight
                }
                row[3 * x] = red / total
                row[3 * x + 1] = green / total
                row[3 * x + 2] = blue / total
            }
            for (x in 0 until EDGE) {
                var red = 0f
                var green = 0f
                var blue = 0f
                var total = 0f
                for (i in maxOf(0, x - reach)..minOf(EDGE - 1, x + reach)) {
                    val weight = (radius - abs(x - i)).coerceAtLeast(0f)
                    red += row[3 * i] * weight
                    green += row[3 * i + 1] * weight
                    blue += row[3 * i + 2] * weight
                    total += weight
                }
                result[y * EDGE + x] = shade(red / total, green / total, blue / total,
                    above, protection, alpha, light)
            }
        }
        return result
    }

    // Keep the original hue and lateral highlights while protecting the header ink.
    // A conservative brightness ceiling (floor in light mode) yields to the real art
    // in the final few rows, below the labels. There is no separate rectangular scrim.
    private fun shade(r: Float, g: Float, b: Float, above: Float, protection: Float, alpha: Int, light: Boolean): Int {
        val gain = if (light) {
            val luma = .2126f * r + .7152f * g + .0722f * b
            minOf(.74f - .25f * above, 121f / maxOf(1f, 255f - luma))
        } else {
            val rms = sqrt(.2126f * r * r + .7152f * g * g + .0722f * b * b)
            minOf(1f - .50f * above, (95f - 12f * above) / maxOf(1f, rms))
        }
        val tint = (1f - gain) * protection
        val base = if (light) 255f * tint else 0f
        fun channel(value: Float) = (base + value * (1f - tint)).roundToInt().coerceIn(0, 255)
        return (alpha shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }
}
