package com.music.spotui.ui.immersive.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PageColourTest {
    private val picture = "0123456789abcdef01234567"

    @Test fun oneCoverKeepsOneColourAtEverySize() {
        val card = editorialArtworkKey("https://i.scdn.co/image/ab67616d00001e02$picture")
        val page = editorialArtworkKey("https://i.scdn.co/image/ab67616d0000b273$picture")
        assertEquals(card, page)
        assertNotEquals(card, editorialArtworkKey("https://i.scdn.co/image/ab67616d00001e02" + picture.reversed()))
    }

    @Test fun keptColoursReadBackAsTheyWere() {
        val colour = EditorialArtworkColor(Color(0xFF223344), Color.White, Color(0xFFAABBCC))
        assertEquals(colour, editorialArtworkFrom(colour.asKept()))
        assertNull(editorialArtworkFrom("not,a,colour"))
        assertNull(editorialArtworkFrom("ff000000"))
    }

    @Test fun anArtistPageStaysOnTheThemesSide() {
        for (colour in listOf(Color.White, Color.Black, Color.Red, Color.Yellow, Color(0xFF1B4DA8))) {
            assertTrue(themedGround(colour, light = false).luminance() <= .045f)
            assertTrue(themedGround(colour, light = true).luminance() >= .80f)
        }
    }
}
