/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.os.PowerManager
import androidx.compose.ui.graphics.Color
import com.music.spotui.data.preferences.Transparency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassTierTest {
    private val calm = GlassLoad()

    @Test fun aHealthyPhoneGetsWhatWasChosen() {
        assertEquals(GlassTier.GLASS, glassTierOf(Transparency.GLASS, calm, sdk = 34))
        assertEquals(GlassTier.FROSTED, glassTierOf(Transparency.FROSTED, calm, sdk = 34))
        assertEquals(GlassTier.SOLID, glassTierOf(Transparency.SOLID, calm, sdk = 34))
    }

    @Test fun unblurredGlassIsNeverDrawnBelowAndroid12() {
        for (choice in Transparency.entries) {
            assertEquals(GlassTier.SOLID, glassTierOf(choice, calm, sdk = 30))
        }
    }

    @Test fun thePhoneCanOnlyLowerTheChoice() {
        val saver = calm.copy(batterySaver = true)
        assertEquals(GlassTier.FROSTED, glassTierOf(Transparency.GLASS, saver, sdk = 34))
        assertEquals(GlassTier.SOLID, glassTierOf(Transparency.SOLID, saver, sdk = 34))
        assertEquals(GlassTier.SOLID, glassTierOf(Transparency.GLASS, saver.copy(lowRam = true), sdk = 34))
        assertEquals(GlassTier.FROSTED, glassTierOf(Transparency.GLASS, calm.copy(thermal = PowerManager.THERMAL_STATUS_MODERATE), sdk = 34))
        assertEquals(GlassTier.SOLID, glassTierOf(Transparency.GLASS, calm.copy(thermal = PowerManager.THERMAL_STATUS_SEVERE), sdk = 34))
        assertEquals(GlassTier.SOLID, glassTierOf(Transparency.GLASS, calm.copy(highContrastText = true), sdk = 34))
    }

    @Test fun secondaryTextReadsOnFlatGlassAtEveryStrengthOverTheWorstPage() {
        val themes = listOf(Color(0xFF1C1C22), Color.Black, Color(0xFF3B4252), Color(0xFF7A2E8E), Color(0xFFFF2222), Color(0xFF2222FF), Color.White, Color(0xFFCCD0DA))
        for (light in listOf(false, true)) for (surface in themes) for (step in 0..10) {
            val strength = step / 10f
            val tint = glassGroundOf(surface, light)
            val alpha = readableBodyAlpha(tint, strength, light)
            val page = if (light) 0f else 1f
            fun over(c: Float) = c * alpha + page * (1f - alpha)
            val body = floatArrayOf(over(tint.red), over(tint.green), over(tint.blue))
            val ink = if (light) floatArrayOf(11 / 255f, 11 / 255f, 12 / 255f) else floatArrayOf(1f, 1f, 1f)
            val label = FloatArray(3) { ink[it] * 0.6f + body[it] * 0.4f }
            val ratio = contrast(luminance(label), luminance(body))
            assertTrue("light=$light surface=$surface strength=$strength ratio=$ratio", ratio >= 4.5)
        }
    }

    private fun luminance(rgb: FloatArray): Double {
        fun linear(c: Float) = if (c <= 0.04045f) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        return 0.2126 * linear(rgb[0]) + 0.7152 * linear(rgb[1]) + 0.0722 * linear(rgb[2])
    }

    private fun contrast(a: Double, b: Double) = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
}
