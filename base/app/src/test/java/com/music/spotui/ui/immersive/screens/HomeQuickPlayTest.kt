/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class HomeQuickPlayTest {
    private val a = SongsModel().copy(spotifyTrackId = "a", rowUid = "first")
    private val b = SongsModel().copy(spotifyTrackId = "b", rowUid = "second")
    private val again = a.copy(rowUid = "third")
    private val uri = "spotify:playlist:abc"
    private val full = ContextPageModel(uri, "playlist", "Example", "", tracks = listOf(a, b, again),
        complete = true, freshForSync = true, syncSession = 7L)

    @Test fun onlyExactFreshQueueIsReusedWithEveryOccurrenceInPlace() {
        assertSame(full, warmHomePlaylist(uri, 7L, full, full.tracks.toList()))
        assertNull(warmHomePlaylist(uri, 7L, full, listOf(a, b)))
        assertNull(warmHomePlaylist(uri, 7L, full, listOf(again, b, a)))
        assertNull(warmHomePlaylist(uri, 7L, full, listOf(a, b, a)))
        assertNull(warmHomePlaylist(uri, 7L, full, null))
    }

    @Test fun wrongSessionPartialStaleEditedAndUnverifiedFallbackToNormalLookup() {
        assertNull(warmHomePlaylist(uri, 8L, full, full.tracks))
        assertNull(warmHomePlaylist("spotify:playlist:next", 7L, full, full.tracks))
        for (other in listOf(full.copy(complete = false), full.copy(freshForSync = false),
            full.copy(syncSession = null), full.copy(type = "liked"), full.copy(tracks = listOf(a)))) {
            assertNull(warmHomePlaylist(uri, 7L, other, full.tracks))
        }
    }

    @Test fun eligibilityPreservesOrderDuplicatesAndOriginalQueueWithoutOnlineDiskProbes() {
        val page = full.copy(tracks = full.tracks + listOf(b.copy(playable = false), SongsModel()))
        assertEquals(listOf(a, b, again), homeStartCandidates(page, false) { error("online disk read") })
        assertEquals(listOf(a, again), homeStartCandidates(page, true) { it == "a" })
        assertEquals(emptyList<SongsModel>(), homeStartCandidates(page, true) { false })
        assertEquals(5, page.tracks.size)
    }
}
