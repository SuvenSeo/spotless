package com.music.spotui.ui.immersive.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CollectionGeometryTest {
    @Test fun portraitArtworkReservesAtMostFortyEightPercentOfThePane() {
        assertEquals(307.2f, editorialHeroDp(320f, 640f, false, true, false)!!, .001f)
        assertEquals(352f, editorialHeroDp(320f, 900f, false, true, false)!!, .001f)
    }

    @Test fun squareAndStackedCoversNeverReserveFullBleedSpace() {
        assertNull(editorialHeroDp(640f, 320f, false, true, false))
        assertNull(editorialHeroDp(600f, 940f, false, true, false))
        assertNull(editorialHeroDp(320f, 640f, true, true, false))
        assertNull(editorialHeroDp(320f, 640f, false, false, false))
        assertNull(editorialHeroDp(320f, 640f, false, true, true))
        assertEquals(282f, likedStackHeightDp(300f), .001f)
        assertEquals(335f, likedStackHeightDp(500f), .001f)
    }
}
