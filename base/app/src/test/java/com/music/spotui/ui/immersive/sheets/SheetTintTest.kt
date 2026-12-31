/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.sheets

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.music.spotui.ui.immersive.shell.DARK_GROUND_LUMA
import com.music.spotui.ui.immersive.shell.LIGHT_GROUND_LUMA
import com.music.spotui.ui.immersive.shell.lumaOf
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A sheet's tint of the page it is opened from never costs its words their contrast. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SheetTintTest {
    private val pages = listOf(
        Color.White, Color.Black, Color.Red, Color.Yellow, Color.Blue, Color.Green, Color.Magenta,
        Color(0xFF1B4DA8), Color(0xFF7A2E12), Color(0xFFF2D9A6), Color(0xFF3A3A3A),
    )

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance()
        val y = b.luminance()
        return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
    }

    @Test fun wordsAndQuietWordsReadOnEveryTint() {
        for (light in listOf(true, false)) {
            val ink = if (light) Color(0xFF0B0B0C) else Color.White
            for (glass in if (light) listOf(Color.White) else listOf(Color(0xFF1C1C22), Color(0xFF242018))) for (page in pages) {
                val sheet = sheetTintOf(page, glass, light)
                assertTrue("$ink on $page", contrast(ink, sheet) >= 7f)
                assertTrue("quiet $ink on $page", contrast(ink.copy(alpha = .60f).compositeOver(sheet), sheet) >= 4.5f)
                // An accent held to 5:1 on white keeps 4.5:1 here.
                if (light) assertTrue(1.05f / 5f <= (sheet.luminance() + .05f) / 4.5f)
            }
        }
    }

    @Test fun theBodyStaysWithinWhatTheGlassNeedsToBeReadable() {
        for (page in pages) {
            assertTrue(lumaOf(sheetTintOf(page, Color(0xFF1C1C22), false)) < DARK_GROUND_LUMA)
            assertTrue(lumaOf(sheetTintOf(page, Color.White, true)) > LIGHT_GROUND_LUMA)
        }
    }

    @Test fun aColouredPageIsSeenInItsSheet() {
        val glass = Color(0xFF1C1C22)
        val blue = sheetTintOf(Color(0xFF1B4DA8), glass, false)
        val brown = sheetTintOf(Color(0xFF7A2E12), glass, false)
        assertNotEquals(blue, brown)
        assertTrue(blue.blue > blue.red && brown.red > brown.blue)
        val pale = sheetTintOf(Color(0xFFF2D9A6), Color.White, true)
        assertTrue(pale.red > pale.blue)
    }
}
