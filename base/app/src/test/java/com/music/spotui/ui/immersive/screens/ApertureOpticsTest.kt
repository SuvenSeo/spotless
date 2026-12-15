/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pixel checks on the actual optical field, independent of device density, artwork and Glide. */
class ApertureOpticsTest {
    @Test fun glassHasReadableInkEvenBeforeTheScrolledHeaderAppears() {
        val swatches = listOf(
            0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFFF00.toInt(),
            0xFF00FF00.toInt(), 0xFF00FFFF.toInt(), 0xFFFF00FF.toInt(), 0xFF777777.toInt(),
            0xFFFF0000.toInt(), 0xFF0000FF.toInt(),
        )
        for (light in listOf(false, true)) {
            // Immersive.Text / OnArtwork. Exclude only the transition below the controls.
            val text = if (light) 0xFF0B0B0C.toInt() else 0xFFFFFFFF.toInt()
            for (swatch in swatches) {
                val field = ApertureOptics.render(IntArray(64 * 64) { swatch }, light)
                val worst = (0 until 44 * 64).minOf { i ->
                    // Inactive Underline labels use 88% ink, stricter than a fully opaque title.
                    val alpha = ApertureOptics.veilAlpha(i.div(64).toFloat(), 48f, 10f, light)
                    val shaded = shade(field[i], alpha, light)
                    val ink = luminance(inactiveLabel(text, shaded))
                    val background = luminance(shaded)
                    (maxOf(ink, background) + .05) / (minOf(ink, background) + .05)
                }
                assertTrue("light=$light on ${swatch.toUInt().toString(16)}: $worst", worst >= 4.5)
            }
        }
    }

    @Test fun topColorsKeepTheirSidesAndTheFieldIsNotOneFlatTint() {
        // A strongly contrasting bottom must not dictate the color behind the top bar.
        val pixels = IntArray(64 * 64) { i -> when {
            i / 64 > 31 -> 0xFF00FF00.toInt()
            i % 64 < 32 -> 0xFFE22A26.toInt()
            else -> 0xFF262AE2.toInt()
        } }
        val copy = pixels.clone()
        for (light in listOf(false, true)) {
            val field = ApertureOptics.render(pixels, light)
            val left = field[32 * 64 + 8]
            val right = field[32 * 64 + 55]
            assertTrue(red(left) > blue(left) && red(left) > green(left))
            assertTrue(blue(right) > red(right) && blue(right) > green(right))
            assertTrue("Aperture must graduate up to the glass",
                shade(field[8], ApertureOptics.veilAlpha(0f, 48f, 10f, light), light) !=
                    shade(left, ApertureOptics.veilAlpha(32f, 48f, 10f, light), light))
        }
        assertArrayEquals(copy, pixels)
    }

    @Test fun headerIsOpaqueThenFeathersContinuouslyIntoUnmodifiedArtwork() {
        for (light in listOf(false, true)) {
            val field = ApertureOptics.render(IntArray(64 * 64) { 0xFF6D3998.toInt() }, light)
            assertEquals(64 * 64, field.size)
            for (x in 0 until 64) {
                var previous = 255
                for (y in 0 until 64) {
                    val alpha = field[y * 64 + x] ushr 24
                    if (y < 48) assertEquals(255, alpha)
                    // No reversal or single abrupt step where the sharp square begins.
                    assertTrue(previous - alpha in 0..36)
                    previous = alpha
                }
                assertEquals(0, previous)
            }
        }
    }

    @Test fun coolEdgeDoesNotBorrowGoldFromDeepInThePrint() {
        val icyBlue = 0xFFBCDEF8.toInt()
        val gold = 0xFFDD9D27.toInt()
        val pixels = IntArray(64 * 64) { i -> when {
            i / 64 < 5 -> icyBlue
            i / 64 < 12 -> 0xFF121214.toInt() // immediate dark title stripe, as on the test cover
            else -> gold
        } }
        val texture = ApertureOptics.render(pixels, false)
        for (i in 0 until ApertureOptics.HEADER * 64) {
            assertTrue("the reflected header must not repeat the dark title stripe at $i",
                blue(texture[i]) > red(texture[i]) && blue(texture[i]) >= 225)
        }
        assertEquals(icyBlue, texture[(ApertureOptics.HEADER - 1) * 64 + 32])
        assertEquals(texture[(ApertureOptics.HEADER - 1) * 64 + 32], texture[ApertureOptics.HEADER * 64 + 32])
    }

    @Test fun oneVeilKeepsTheSameShadeAtTheJoinAndEndsBeforeTheFocalArt() {
        for (header in listOf(85f, 140f, 320f, 500f)) for (width in listOf(320f, 540f, 945f, 1600f)) {
            val tail = width * ApertureOptics.VEIL_TAIL
            for (light in listOf(false, true)) {
                val atJoin = ApertureOptics.veilAlpha(header, header, tail, light)
                assertEquals(atJoin, ApertureOptics.veilAlpha(header - .25f, header, tail, light), .0002f)
                assertEquals(atJoin, ApertureOptics.veilAlpha(header + .25f, header, tail, light), .0002f)
                assertTrue(ApertureOptics.veilAlpha(header + .10f * width, header, tail, light) < .07f)
                assertEquals(0f, ApertureOptics.veilAlpha(header + tail + 1f, header, tail, light), 0f)
            }
        }
    }

    @Test fun missingPixelsNeverReuseThePreviousSleevesColors() {
        val blank = IntArray(64 * 64)
        for (light in listOf(false, true)) {
            val initial = ApertureOptics.render(blank, light).clone()
            ApertureOptics.render(IntArray(64 * 64) { 0xFFFF00FF.toInt() }, light)
            val after = ApertureOptics.render(blank, light)
            assertArrayEquals(initial, after)
            assertArrayEquals(after, ApertureOptics.render(IntArray(64 * 64) { 0x00FF00FF }, light))
            assertTrue(after.take(44 * 64).all { abs(red(it) - blue(it)) <= 12 })
        }
    }

    @Test fun horizontalJoinUsesOnlyTheFacingRimsAndLeavesTheSharpPrintAlone() {
        val n = ApertureOptics.EDGE
        val width = ApertureOptics.JOIN
        val left = IntArray(2 * n) { if (it < n) 0xFF00FF00.toInt() else 0xFF800000.toInt() }
        val right = IntArray(2 * n) { if (it < n) 0xFF000080.toInt() else 0xFF00FF00.toInt() }
        val join = ApertureOptics.blendRims(left, right)
        assertEquals(width * n, join.size)
        assertEquals(0xFF400040.toInt(), join[width / 2])
        for (y in 0 until n) {
            assertEquals(0, join[y * width] ushr 24)
            assertEquals(0, join[(y + 1) * width - 1] ushr 24)
            for (x in 0 until width) {
                val color = join[y * width + x]
                assertEquals(0, green(color))
                assertEquals(red(color), blue(join[(y + 1) * width - 1 - x]))
                if (y > 0) assertTrue((join[(y - 1) * width + x] ushr 24) - (color ushr 24) in 0..11)
                if (y == n - 1) assertEquals(0, color ushr 24)
            }
        }
    }

    @Test fun joinFollowsCancelledPeeksAndVanishesAtRestAndOnOtherPages() {
        for (t in listOf(-1f, 0f, 1f, 2f)) assertEquals(0f, ApertureOptics.joinStrength(t), 0f)
        for (t in listOf(.10f, .381f, .5f, .9f)) assertEquals(1f, ApertureOptics.joinStrength(t), .00001f)
        var previous = 0f
        for (i in 0..500) {
            val travel = i / 1000f
            val value = ApertureOptics.joinStrength(travel)
            assertTrue(value in previous..1f)
            assertEquals(value, ApertureOptics.joinStrength(1f - travel), .00001f)
            previous = value
        }
    }

    private fun red(pixel: Int) = (pixel ushr 16) and 255
    private fun green(pixel: Int) = (pixel ushr 8) and 255
    private fun blue(pixel: Int) = pixel and 255

    private fun shade(pixel: Int, alpha: Float, light: Boolean): Int {
        fun tinted(c: Int) = (c * (1f - alpha) + if (light) 255f * alpha else 0f).roundToInt()
        return (tinted(red(pixel)) shl 16) or (tinted(green(pixel)) shl 8) or tinted(blue(pixel))
    }

    private fun inactiveLabel(ink: Int, background: Int): Int {
        fun composite(text: Int, behind: Int) = (.88 * text + .12 * behind).roundToInt()
        return (composite(red(ink), red(background)) shl 16) or
            (composite(green(ink), green(background)) shl 8) or composite(blue(ink), blue(background))
    }

    private fun luminance(pixel: Int): Double {
        fun linear(channel: Int): Double {
            val x = channel / 255.0
            return if (x <= .04045) x / 12.92 else ((x + .055) / 1.055).pow(2.4)
        }
        return .2126 * linear(red(pixel)) + .7152 * linear(green(pixel)) + .0722 * linear(blue(pixel))
    }
}
