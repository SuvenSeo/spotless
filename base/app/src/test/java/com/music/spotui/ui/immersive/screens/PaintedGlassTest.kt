/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.music.spotui.ui.immersive.player.contrastOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaintedGlassTest {
    @Test fun wordsReadAtEveryStrengthOverTheWorstPicture() {
        for (light in listOf(false, true)) for (step in 0..20) {
            val glass = paintedGlassBody(light).copy(alpha = paintedGlassAlpha(step / 20f, light))
            val ground = glass.compositeOver(if (light) Color.Black else Color.White)
            val ratio = contrastOf(if (light) Color(0xFF0B0B0C) else Color.White, ground)
            assertTrue("light=$light step=$step ratio=$ratio", ratio >= 4.5f)
        }
    }

    @Test fun everyStepIsMoreSolidThanTheOneBefore() {
        for (light in listOf(false, true)) {
            val steps = (0..20).map { paintedGlassAlpha(it / 20f, light) }
            assertTrue(steps.zipWithNext().all { (a, b) -> b > a })
            assertEquals(1f, steps.last(), 0.001f)
        }
    }
}
