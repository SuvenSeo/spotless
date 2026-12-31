/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.handoff

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinuePointTest {
    private val id = "4aawyAB9vmqN3uQ7FjRGTy"

    @Test fun aSongInAListGoesOn() {
        val point = ContinuePoint.of("spotify:track:$id", "spotify:playlist:$id", 61_000L, "Song", "Artist")!!
        assertEquals("spotify:playlist:$id", point.contextUri)
        assertEquals(61_000L, point.positionMs)
        assertEquals("spotify:track:$id", point.playKey)
        assertEquals("https://open.spotify.com/track/$id", point.link)
    }

    @Test fun anEpisodeHasThePlayersOwnKey() {
        val point = ContinuePoint.of("spotify:episode:$id", null, 0L, null, null)!!
        assertEquals("episode:$id", point.playKey)
        assertEquals("", point.contextUri)
    }

    @Test fun onlyWellFormedPointsAreTaken() {
        listOf(null, "", "local:12", "spotify:track:short", "spotify:album:$id", "https://example.com", "spotify:track:$id:x")
            .forEach { assertNull(it, ContinuePoint.of(it, null, 0L, "", "")) }
        val odd = ContinuePoint.of("spotify:track:$id", "javascript:alert(1)", -5L, "A\u202Eb", "")!!
        assertEquals("", odd.contextUri)
        assertEquals(0L, odd.positionMs)
        assertEquals("Ab", odd.title)
        assertEquals(0L, ContinuePoint.of("spotify:track:$id", "", Long.MAX_VALUE, "", "")!!.positionMs)
    }
}
