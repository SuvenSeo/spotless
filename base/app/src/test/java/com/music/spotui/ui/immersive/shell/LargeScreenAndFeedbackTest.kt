/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import com.music.spotui.data.api.Api
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.ui.feedback.feedbackLift
import org.junit.Assert.assertEquals
import org.junit.Test

class LargeScreenAndFeedbackTest {
    private fun entry(id: String, pinned: Boolean = false) =
        LibraryEntry(id, id, "", "", isPlaylist = true, uri = "spotify:playlist:$id", pinned = pinned)

    @Test fun sidebarPutsLikedSongsThenPinsFirstAndKeepsTheOrderOfTheRest() {
        val liked = LibraryEntry(Api.HomeCache.LIKED_SONGS_ID, "Liked", "", "", isPlaylist = true)
        val rows = sidebarRows(
            listOf(entry("a"), entry("b"), entry("c", pinned = true), liked, entry("d")),
            pins = setOf("spotify:playlist:d"), limit = 4,
        )
        assertEquals(listOf(Api.HomeCache.LIKED_SONGS_ID, "c", "d", "a"), rows.map { it.spotifyId })
    }

    @Test fun messagesStandOnTheMiniPlayerWhereverItIs() {
        // Folded lower, or up over the whole bar: always the gap above its top edge.
        assertEquals(148, feedbackLift(height = 2000, miniTop = 1860f, foot = 200, gap = 8))
        assertEquals(308, feedbackLift(height = 2000, miniTop = 1700f, foot = 200, gap = 8))
        // No mini player: over the tabs.
        assertEquals(208, feedbackLift(height = 2000, miniTop = 0f, foot = 200, gap = 8))
    }
}
