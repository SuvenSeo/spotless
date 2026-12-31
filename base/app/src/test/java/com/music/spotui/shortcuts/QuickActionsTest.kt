/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.shortcuts

import com.music.spotui.data.local.ListenHistory
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickActionsTest {
    private val zone = TimeZone.getTimeZone("Asia/Colombo")
    private fun at(day: Int, hour: Int, minute: Int = 0): Long = Calendar.getInstance(zone).apply {
        clear(); set(2026, Calendar.DECEMBER, day, hour, minute)
    }.timeInMillis
    private fun id(n: Int) = n.toString().padStart(22, 'a')
    private fun listen(n: Int, startedAt: Long, episode: Boolean = false, key: String = "spotify:track:${id(n)}") = ListenHistory.Listen(
        atMs = startedAt + 120_000L, key = key, title = "Song $n", artist = "A", album = "", cover = "", playedMs = 120_000L,
        source = ListenHistory.Source.SPOTIFY, durationMs = 180_000L, episode = episode,
    )

    @Test fun lastNightRunsFromSixToFive() {
        val expected = at(30, 18) until at(31, 5)
        assertEquals(expected, LastNight.window(at(31, 9), zone))
        assertEquals(expected, LastNight.window(at(31, 23), zone))
        // Still up at two in the morning: the evening before this one.
        assertEquals(at(29, 18) until at(30, 5), LastNight.window(at(31, 2), zone))
    }

    @Test fun itsSongsPlayOnceInTheirOrder() {
        val listens = listOf(
            listen(3, at(31, 1)), listen(1, at(30, 20)), listen(2, at(30, 21)), listen(1, at(30, 22)),
            listen(4, at(30, 12)), listen(5, at(31, 8)), listen(6, at(30, 23), episode = true), listen(7, at(30, 23), key = "local:x"),
        )
        assertEquals(listOf("Song 1", "Song 2", "Song 3"), LastNight.songs(listens, at(31, 9), zone).map { it.title })
    }

    @Test fun voiceRequestsNameAnAction() {
        listOf("what I had last night", "Play what I had on last night", "the music we played last night", "last night's songs")
            .forEach { assertEquals(it, QuickAction.LAST_NIGHT, QuickAction.matching(it)) }
        listOf("shuffle my albums", "my albums on shuffle", "play one of my albums", "a random album")
            .forEach { assertEquals(it, QuickAction.RANDOM_ALBUM, QuickAction.matching(it)) }
    }

    @Test fun everythingElseStaysASearch() {
        listOf("", "last night", "Last Night by Morgan Wallen", "my albums by Blur", "random", "what i had", "albums")
            .forEach { assertNull(it, QuickAction.matching(it)) }
    }

    @Test fun theirShortcutsComeAfterThePagesAndBeforeSearch() {
        val specs = HomeShortcuts.build(null, liked = true, downloads = 0, search = true, lastNight = true, randomAlbum = true)
        assertEquals(listOf("liked", "last-night", "random-album", "search"), specs.map { it.id })
        val full = HomeShortcuts.build(HomeShortcuts.Playlist("p", "Mix"), liked = true, downloads = 1, search = true, lastNight = true, randomAlbum = true)
        assertEquals(listOf("resume", "liked", "downloads", "last-night"), full.map { it.id })
    }
}
