/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.ask

import com.music.spotui.data.index.IndexKind
import com.music.spotui.data.index.IndexedItem
import org.junit.Assert.*
import org.junit.Test

class AskHistoryProjectionTest {
    @Test fun anOldCacheCannotOverrideCurrentHistory() {
        val item = AskTrack("spotify:track:demo", "demo", "Fixture song", emptyList(), playCount = 7, lastPlayed = 55)
        val cleared = item.withCurrentPlays(null)
        assertEquals("Fixture song", cleared.title)
        assertEquals(0, cleared.playCount)
        assertEquals(0L, cleared.lastPlayed)
        val fresh = cleared.withCurrentPlays(IndexedItem(
            item.uri, IndexKind.TRACK, playCount = 3, lastPlayed = 66,
        ))
        assertEquals(3, fresh.playCount)
        assertEquals(66L, fresh.lastPlayed)
    }
}
