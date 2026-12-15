/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import com.music.spotui.data.entity.SongsModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackQueueOrderTest {
    private fun row(key: String, uid: String) = SongsModel().copy(spotifyTrackId = key, rowUid = uid, url = "spotify:track:" + key)
    private val first = row("a", "1")
    private val again = row("a", "2")
    private val other = row("b", "3")

    @Test fun exactOccurrenceSurvivesWhileUnplayableRowsDoNot() {
        val rows = listOf(first, other.copy(playable = false), again, other)
        val next = FallbackQueueOrder.after("a", rows, first, null, false)
        assertEquals(listOf(again, other), next)
        assertSame(again, next.first())
        assertEquals(listOf(other), FallbackQueueOrder.after("a", rows, again, null, false))
        assertTrue(FallbackQueueOrder.after("missing", rows, null, null, false).isEmpty())
    }

    @Test fun explicitUrisWinWithoutDeduplicationOrReordering() {
        val order = listOf(first.url, again.url, "spotify:episode:x", other.url)
        val next = FallbackQueueOrder.after("a", listOf(first, other, again), first, order, true)
        assertEquals(listOf(again, other), next)
        assertSame(again, next.first())
        val onlyUris = FallbackQueueOrder.after("a", emptyList(), null, order, true)
        assertEquals(listOf("a", "b"), onlyUris.map { it.spotifyTrackId })
        assertTrue(FallbackQueueOrder.after("a", emptyList(), null, null, false).isEmpty())
    }

    @Test fun shuffleDealsEachOtherOccurrenceExactlyOnce() {
        repeat(32) {
            val tail = FallbackQueueOrder.after("a", listOf(first, other, again), again, null, true)
            assertEquals(listOf("1", "3"), tail.map { it.rowUid }.sorted())
        }
    }
}
