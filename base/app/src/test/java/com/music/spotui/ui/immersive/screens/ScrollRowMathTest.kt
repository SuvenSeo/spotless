/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.ui.immersive.components.formatDuration
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class ScrollRowMathTest {
    @Test fun prismKeepsItsPositionAcrossTheInterCardGap() {
        for (width in listOf(116, 155, 235, 373, 552)) {
            for (gap in listOf(9, 18, 27, 32)) {
                val pitch = width + gap
                for (index in 0..3) {
                    val end = prismCoverShift(width.toFloat(), gap, index, pitch)
                    val next = prismCoverShift(width.toFloat(), gap, index - 1, 0)
                    assertEquals(end, next, 0f)
                    val before = prismCoverShift(width.toFloat(), gap, index, pitch - 1)
                    assertEquals(.016f * width / pitch, next - before, .00001f)
                }
            }
        }
    }

    @Test fun fastDurationMatchesFormatterAcrossLocaleSwitchesAndHourBoundaries() {
        val category = Locale.Category.FORMAT
        val original = Locale.getDefault(category)
        try {
            for (language in listOf("en-GB", "ar-EG", "bn-BD", "de-DE", "en-u-nu-deva", "en-GB")) {
                Locale.setDefault(category, Locale.forLanguageTag(language))
                for (ms in listOf(-1_000, 0, 999, 1_000, 59_999, 60_000, 213_000, 3_599_999, 3_600_000, Int.MAX_VALUE)) {
                    val seconds = ms / 1_000
                    val h = seconds / 3_600
                    val m = (seconds % 3_600) / 60
                    val s = seconds % 60
                    val expected = if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
                    assertEquals("$language: $ms", expected, formatDuration(ms))
                }
            }
        } finally {
            Locale.setDefault(category, original)
        }
    }
}
