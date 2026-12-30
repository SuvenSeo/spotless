package com.music.spotui.ui.immersive.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchGeometryTest {
    @Test fun railAndPlayerDoNotSqueezeFourTilesIntoAPhoneWidthPane() {
        assertEquals(2, browseColumns(850f - 80f - 360f, true))
        assertEquals(2, browseColumns(850f - 80f - 360f, true, 200))
        assertEquals(4, browseColumns(900f, true))
        assertEquals(2, browseColumns(900f, false))
    }

    @Test fun exactQueryIsStableAndCompletionsAreScopedToTheirInput() {
        assertEquals(listOf("Blue"), searchCompletions("Blue", null))
        assertEquals(listOf("Blue"), searchCompletions("Blue", "Bl" to listOf("Black")))
        assertEquals(listOf("Blue", "Blues", "Bluebird"),
            searchCompletions("Blue", "Blue" to listOf("BLUE", "Blues", "", "Blues", "Bluebird")))
    }
}
