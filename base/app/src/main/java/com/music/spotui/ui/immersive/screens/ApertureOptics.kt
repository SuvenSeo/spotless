/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * A tiny, stationary extension of the sleeve's top edge. The first 48 rows occupy the
 * measured header; the rest feather over the first 9% of the actual square. The small
 * texture supplies hue and detail, not contrast. A single on-screen veil spans both
 * it and the sharp cover, so there is no separate dark cap or edge to line up.
 */
internal object ApertureOptics {
    const val EDGE = 64
    const val HEADER = 48
    const val OVERLAP = .09f
    const val VEIL_TAIL = .16f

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
            // Stay near the physical edge of the cover. Deep samples borrow skin, lettering
            // and unrelated colors from further down, turning ice-blue edges muddy on bright art.
            val eased = smooth(above)
            val sourceY = (.05f * eased + below * OVERLAP) * (EDGE - 1)
            // Soften horizontally without sampling far enough down to repeat cover lettering.
            val radiusY = .90f + .65f * eased + .20f * below
            val radiusX = .90f + 5.6f * eased + .20f * below
            val reachY = ceil(radiusY).toInt()
            val reachX = ceil(radiusX).toInt()
            val alpha = ((1f - smooth(below)) * 255).roundToInt()

            // Separable tent filter. Truncate and renormalize at the edge rather than
            // sampling transparent black or borrowing the opposite side of the sleeve.
            for (x in 0 until EDGE) {
                var red = 0f
                var green = 0f
                var blue = 0f
                var total = 0f
                val center = sourceY.toInt()
                for (i in maxOf(0, center - reachY)..minOf(EDGE - 1, center + reachY)) {
                    val weight = (radiusY - abs(sourceY - i)).coerceAtLeast(0f)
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
                for (i in maxOf(0, x - reachX)..minOf(EDGE - 1, x + reachX)) {
                    val weight = (radiusX - abs(x - i)).coerceAtLeast(0f)
                    red += row[3 * i] * weight
                    green += row[3 * i + 1] * weight
                    blue += row[3 * i + 2] * weight
                    total += weight
                }
                fun channel(sum: Float) = (sum / total).roundToInt().coerceIn(0, 255)
                result[y * EDGE + x] = (alpha shl 24) or (channel(red) shl 16) or
                    (channel(green) shl 8) or channel(blue)
            }
        }
        return result
    }

    /** Ink stays legible over even a white/dark sleeve. The same alpha meets from either
     * side of the join, with zero slope there, then leaves the actual print completely clear. */
    fun veilAlpha(y: Float, header: Float, tail: Float, light: Boolean): Float {
        if (header <= 0f || tail <= 0f) return 0f
        val start = if (light) .64f else .62f
        val join = if (light) .56f else .58f
        if (y <= header) return start + (join - start) * smooth((y / header).coerceIn(0f, 1f))
        val rest = 1f - smooth(((y - header) / tail).coerceIn(0f, 1f))
        return join * rest * rest
    }
}
