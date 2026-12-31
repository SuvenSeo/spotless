/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.mix

import com.music.spotui.data.ask.AskTrack
import com.music.spotui.data.index.IndexKind
import com.music.spotui.data.index.IndexedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LivingMixTest {
    private val now = 1_800_000_000_000L
    private val month = 30 * 86_400_000L

    private fun track(id: String, artist: String = "Someone", minutes: Double = 4.0, added: String = "", playable: Boolean = true) = AskTrack(
        uri = "spotify:track:$id", trackId = id, title = id, artists = listOf(artist),
        durationMs = (minutes * 60_000).toLong(), addedAt = added, playable = playable,
    )
    private fun row(id: String, plays: Int = 0, last: Long = 0L, liked: Boolean = false, downloaded: Boolean = false) =
        "spotify:track:$id" to IndexedItem(uri = "spotify:track:$id", kind = IndexKind.TRACK, playCount = plays, lastPlayed = last,
            downloaded = downloaded, sources = if (liked) listOf("liked") else listOf("album"))

    private fun ids(mix: LivingMix, tracks: List<AskTrack>, vararg rows: Pair<String, IndexedItem>, day: Long = 1) =
        MixRules.songs(mix, tracks, mapOf(*rows), now, day).map { it.trackId }

    private val mix = LivingMix("m", "Mix")

    @Test fun eachSourceTakesOnlyItsSongs() {
        val tracks = listOf("liked", "file", "heard", "unknown").map { track(it) }
        val rows = arrayOf(row("liked", liked = true), row("file", downloaded = true), row("heard", plays = 2, last = now))
        assertEquals(setOf("liked", "file", "heard", "unknown"), ids(mix, tracks, *rows).toSet())
        assertEquals(listOf("liked"), ids(mix.copy(source = MixSource.LIKED), tracks, *rows))
        assertEquals(listOf("file"), ids(mix.copy(source = MixSource.DOWNLOADED), tracks, *rows))
        assertEquals(listOf("heard"), ids(mix.copy(source = MixSource.PLAYED), tracks, *rows))
        assertEquals(setOf("liked", "file", "unknown"), ids(mix.copy(source = MixSource.UNPLAYED), tracks, *rows).toSet())
    }

    @Test fun theWordsAreReadAsALibraryQuestion() {
        val tracks = listOf(track("short", "Queen", 2.0), track("long", "Queen", 7.0), track("other", "Abba", 7.0))
        assertEquals(listOf("long"), ids(mix.copy(words = "by Queen and longer than 6 minutes"), tracks))
    }

    @Test fun aSongLeavesTheMixOnceItIsPlayedAgain() {
        val rule = mix.copy(words = "not played in 3 months")
        val tracks = listOf(track("old"), track("recent"))
        assertEquals(listOf("old"), ids(rule, tracks, row("old", 3, now - 4 * month), row("recent", 1, now - month)))
        assertEquals(emptyList<String>(), ids(rule, tracks, row("old", 4, now), row("recent", 1, now - month)))
    }

    @Test fun ordersAndTheLimit() {
        val tracks = listOf(track("b", added = "2025-02-01"), track("undated"), track("a", added = "2024-01-01"), track("c", added = "2026-03-01"))
        val rows = arrayOf(row("a", 5, now - 1), row("b", 9, now - 3), row("c", 1, now - 2))
        assertEquals(listOf("c", "b", "a", "undated"), ids(mix.copy(sort = MixSort.NEWEST), tracks, *rows))
        assertEquals(listOf("a", "b", "c", "undated"), ids(mix.copy(sort = MixSort.OLDEST), tracks, *rows))
        assertEquals(listOf("b", "a", "c"), ids(mix.copy(sort = MixSort.MOST_PLAYED), tracks, *rows))
        assertEquals(listOf("undated", "c", "a", "b"), ids(mix.copy(sort = MixSort.LEAST_PLAYED), tracks, *rows))
        assertEquals(listOf("undated", "b", "c", "a"), ids(mix.copy(sort = MixSort.LONGEST_UNHEARD), tracks, *rows))
        assertEquals(listOf("c", "b"), ids(mix.copy(sort = MixSort.NEWEST, limit = 2), tracks, *rows))
    }

    @Test fun mostPlayedInTheWordsIsAnOrder() {
        val tracks = listOf(track("a"), track("b"), track("never"))
        assertEquals(listOf("b", "a"), ids(mix.copy(words = "most played"), tracks, row("a", 1, now), row("b", 2, now)))
    }

    @Test fun theDailyPickHoldsForTheDayAndChangesTheNext() {
        val tracks = (1..40).map { track("song$it") }
        val rule = mix.copy(limit = 10)
        assertEquals(ids(rule, tracks, day = 5), ids(rule, tracks.reversed(), day = 5))
        assertNotEquals(ids(rule, tracks, day = 5), ids(rule, tracks, day = 6))
        assertNotEquals(ids(rule, tracks, day = 5), ids(rule.copy(id = "n"), tracks, day = 5))
    }

    @Test fun whatCannotPlayOrIsHiddenStaysOut() {
        val tracks = listOf(track("fine"), track("gone", playable = false), track("hidden"))
        assertEquals(listOf("fine"), MixRules.songs(mix, tracks, emptyMap(), now, 1) { t, _ -> t.trackId != "hidden" }.map { it.trackId })
    }

    @Test fun savedMixesReadBackAndAnUnknownChoiceFallsBack() {
        val saved = listOf(mix.copy(source = MixSource.LIKED, words = "by Queen", sort = MixSort.NEWEST, limit = 50, onHome = false))
        assertEquals(saved, LivingMixes.decode(LivingMixes.encode(saved)))
        val newer = LivingMixes.decode("""[{"id":"x","name":"X","sort":"BY_TEMPO","later":1}]""").single()
        assertEquals(MixSort.DAILY, newer.sort)
        assertTrue(newer.onHome)
    }
}
