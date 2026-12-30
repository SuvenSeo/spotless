/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class EditorialArtworkColorTest {
    private fun fromColor(argb: Int, preferLight: Boolean = false) =
        editorialArtworkColor(Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(argb)
        }, preferLight)

    private fun contrast(ink: Color, ground: Color): Float {
        val a = ink.compositeOver(ground).luminance()
        val b = ground.luminance()
        return (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
    }

    @Test fun likedSongsPageStaysNeutralAndReadableInBothThemes() {
        for (light in listOf(false, true)) {
            val palette = likedSongsPagePalette(light)
            assertTrue(palette.ground.red - palette.ground.blue in -.025f.. .025f)
            assertTrue(if (light) palette.ground.luminance() > .8f else palette.ground.luminance() < .012f)
            assertTrue(contrast(palette.ink, palette.ground) > 7f)
            assertTrue(contrast(palette.secondary, palette.ground) > 4.5f)
        }
    }

    @Test fun differentCoversStayDifferent() {
        val red = fromColor(0xffb41138.toInt()).ground
        val blue = fromColor(0xff125a89.toInt()).ground
        assertTrue(red.red > red.blue && blue.blue > blue.red)
    }

    @Test fun neutralArtStaysNeutralAndBrightnessChangesInk() {
        val dark = fromColor(0xff292929.toInt())
        val pale = fromColor(0xffeeeeee.toInt())
        assertTrue(dark.ground.red - dark.ground.blue in -.03f.. .03f)
        assertTrue(pale.ground.red - pale.ground.blue in -.03f.. .03f)
        assertEquals(Color.White, dark.ink)
        assertTrue(pale.ink.luminance() < .02f)
    }

    @Test fun selectedForegroundRemainsReadableOnBothPageStyles() {
        val covers = listOf(0xffcc2342, 0xff0c416c, 0xfff29c30, 0xfffcadcc, 0xffeeeeee, 0xff161616)
        for (cover in covers) for (light in listOf(false, true)) {
            val palette = fromColor(cover.toInt(), light)
            assertTrue(contrast(palette.ink, palette.ground) >= 4.5f)
            assertTrue(contrast(palette.secondary, palette.ground) >= 4.5f)
            assertTrue(contrast(palette.readable(Color(0xff02e351)), palette.ground) >= 4.5f)
        }
    }

    @Test fun missingCoverDoesNotInheritFromAnotherPage() {
        assertNull(cachedEditorialArtwork("", light = false))
        kotlinx.coroutines.runBlocking {
            assertNull(loadEditorialArtwork(RuntimeEnvironment.getApplication(), "", light = false))
        }
    }
}
