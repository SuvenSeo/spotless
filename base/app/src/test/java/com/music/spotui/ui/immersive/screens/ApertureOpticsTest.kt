/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import kotlin.math.pow
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests the luminance veil over real pixels, not a separately generated color field. */
class ApertureOpticsTest {
    @Test fun headerControlsReadAgainstEveryExtremalColor() {
        val swatches = listOf(0xFFFFFF, 0x000000, 0xFFFF00, 0x00FF00, 0x00FFFF, 0xFF00FF, 0x777777, 0xFF0000, 0x0000FF)
        for (light in listOf(false, true)) for (raw in swatches) {
            val ink = if (light) 0x0B0B0C else 0xFFFFFF
            val veil = if (light) 0xFFFFFF else 0x000000
            for (y in 0..100) {
                val bg = mix(raw, veil, ApertureOptics.veilAlpha(y.toFloat(), 100f, 44f, light))
                val text = mix(bg, ink, .88f) // inactive Underline tabs have the dimmest ink
                val upper = maxOf(luminance(bg), luminance(text))
                val lower = minOf(luminance(bg), luminance(text))
                assertTrue("light=$light, RGB=$raw, y=$y", (upper + .05) / (lower + .05) >= 4.5)
            }
        }
    }

    @Test fun veilHasNoHorizontalBoundaryAtTheHeaderEndAndLeavesTheFocusUntinted() {
        for (header in listOf(56f, 140f, 320f, 500f)) for (width in listOf(320f, 540f, 945f, 1600f)) {
            val tail = width * ApertureOptics.VEIL_TAIL
            for (light in listOf(false, true)) {
                val atHeaderEnd = ApertureOptics.veilAlpha(header, header, tail, light)
                assertEquals(atHeaderEnd, ApertureOptics.veilAlpha(header - .25f, header, tail, light), .0002f)
                assertEquals(atHeaderEnd, ApertureOptics.veilAlpha(header + .25f, header, tail, light), .0002f)
                assertEquals(0f, ApertureOptics.veilAlpha(header + tail + 1f, header, tail, light), 0f)
                assertEquals(0f, ApertureOptics.veilAlpha(0f, 0f, tail, light), 0f)
            }
        }
    }

    @Test fun footLeavesTheMainPrintSharpAndMeetsThePageWithoutASeam() {
        var previous = 0f
        for (i in 0..1000) {
            val fraction = i / 1000f
            val alpha = ApertureOptics.footAlpha(fraction)
            if (fraction <= ApertureOptics.FOOT_START) assertEquals(0f, alpha, 0f)
            assertTrue(alpha in previous..1f)
            assertTrue(alpha - previous <= .005f)
            previous = alpha
        }
        assertEquals(1f, previous, 0f)
    }

    private fun mix(from: Int, to: Int, alpha: Float): Int =
        listOf(0, 8, 16).sumOf { shift ->
            val a = from shr shift and 255
            val b = to shr shift and 255
            (a + (b - a) * alpha).roundToInt() shl shift
        }

    private fun luminance(rgb: Int): Double {
        fun linear(shift: Int): Double {
            val x = (rgb shr shift and 255) / 255.0
            return if (x <= .04045) x / 12.92 else ((x + .055) / 1.055).pow(2.4)
        }
        return .2126 * linear(16) + .7152 * linear(8) + .0722 * linear(0)
    }
}
