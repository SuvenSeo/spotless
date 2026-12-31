package com.music.spotui.queue

import com.music.spotui.data.entity.SongsModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommuteRulesTest {
    private fun episode(id: String, minutes: Int, played: Boolean = false) =
        SongsModel(id.hashCode(), id, "", "", "", "episode:$id", durationMs = minutes * 60_000, played = played)
    private fun song(id: String, minutes: Int = 3) =
        SongsModel(id.hashCode(), id, "", "", "", "spotify:track:$id|$id", spotifyTrackId = id, durationMs = minutes * 60_000)
    private fun names(mix: List<SongsModel>) = mix.map { it.title }
    private val songs = (1..40).map { song("s$it") }

    @Test fun alternatesNewsAndSongs() {
        val mix = CommuteRules.build(listOf(listOf(episode("a1", 5), episode("a2", 5)), listOf(episode("b1", 5))), songs, 30, 2)
        assertEquals(listOf("a1", "s1", "s2", "b1", "s3", "s4", "a2", "s5"), names(mix).take(8))
    }

    @Test fun staysAboutAsLongAsTheTrip() {
        val mix = CommuteRules.build(listOf((1..9).map { episode("a$it", 6) }), songs, 45, 2)
        val minutes = CommuteRules.totalMs(mix) / 60_000
        assertTrue("$minutes", minutes in 45..48)
    }

    @Test fun passesOverAnEpisodeThatDoesNotFit() {
        val mix = CommuteRules.build(listOf(listOf(episode("long", 90), episode("short", 8))), songs, 20, 1)
        assertTrue("long" !in names(mix))
        assertEquals("short", names(mix).first())
    }

    @Test fun oneLongEpisodeIsBetterThanNoNews() {
        assertEquals(listOf("long"), names(CommuteRules.build(listOf(listOf(episode("longer", 120), episode("long", 50))), songs, 20, 2)))
    }

    @Test fun heardAndUsedEpisodesAreNotNews() {
        val mix = CommuteRules.build(listOf(listOf(episode("heard", 5, played = true), episode("used", 5), episode("new", 5))), songs, 20, 1, usedEpisodes = setOf("episode:used"))
        assertEquals(listOf("new"), names(mix).filter { !it.startsWith("s") })
    }

    @Test fun musicFillsTheTripWhenTheNewsRunsOut() {
        val mix = CommuteRules.build(listOf(listOf(episode("a", 5))), songs, 30, 1)
        assertEquals("a", names(mix).first())
        assertTrue(CommuteRules.totalMs(mix) >= 30 * 60_000L)
    }

    @Test fun songsOfTheLastMixComeLast() {
        val mix = CommuteRules.build(emptyList(), listOf(song("old"), song("fresh")), 20, 1, usedSongs = setOf("spotify:track:old|old"))
        assertEquals(listOf("fresh", "old"), names(mix))
    }

    @Test fun nothingToPlayIsAnEmptyMix() {
        assertTrue(CommuteRules.build(emptyList(), emptyList(), 30, 2).isEmpty())
    }
}
