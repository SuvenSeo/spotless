/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.index

import org.junit.Assert.*
import org.junit.Test

class ProfilePlayCountsTest {
    private val track = IndexedItem("spotify:track:abc", IndexKind.TRACK, name = "Offline sample")

    @Test fun aPlayBeforeFirstIndexingStillShowsAsPlayed() {
        val played = ProfilePlayCounts()
        played.record(6, track.uri, 19_000L)
        assertEquals(1, played.row(6, track).playCount)
        assertEquals(19_000L, played.row(6, track).lastPlayed)
    }

    @Test fun resetOrAReboundProfileDoesNotReuseOldDerivedData() {
        val played = ProfilePlayCounts()
        played.hydrate(6, mapOf(track.uri to Pair(2, 17_000L)))
        assertEquals(2, played.row(6, track).playCount)
        played.clear(6)
        assertEquals(0, played.row(6, track).playCount)
        played.record(6, track.uri, 18_000L)
        assertEquals(0, played.row(7, track).playCount)
        assertEquals(0L, played.row(7, track.copy(playCount = 9, lastPlayed = 22_000L)).lastPlayed)
    }

    @Test fun journalSnapshotAndLaterAppendDoNotDropOrDoubleCount() {
        val played = ProfilePlayCounts()
        // The FIFO first projects an append then reloads a snapshot that already contains it.
        played.record(6, track.uri, 20_000L)
        played.hydrate(6, mapOf(track.uri to Pair(2, 20_000L)))
        assertEquals(2, played.row(6, track).playCount)
        // An append that follows the snapshot is added exactly once.
        played.record(6, track.uri, 22_000L)
        assertEquals(3, played.row(6, track).playCount)
        assertEquals(22_000L, played.row(6, track).lastPlayed)
    }
}
