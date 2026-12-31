/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.taste

import com.music.spotui.data.local.ListenHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteCodeTest {
    private fun id(n: Int) = "track" + n.toString().padStart(17, '0')
    private fun song(n: Int, title: String = "Song $n", artist: String = "Artist $n") = TasteSong(id(n), title, artist)
    private fun listen(key: String, title: String, artist: String, episode: Boolean? = false) = ListenHistory.Listen(
        atMs = 1_000_000L, key = key, title = title, artist = artist, album = "", cover = "", playedMs = 60_000L,
        source = ListenHistory.Source.SPOTIFY, episode = episode,
    )

    @Test fun aSummaryComesBackAsItWasSent() {
        val sent = TasteSummary(listOf("Björk", "සන්තුෂ්", "A | B"), listOf(song(1), song(2, "Ünder\nneath", "X")))
        val back = TasteCode.decode(TasteCode.encode(sent))!!
        assertEquals(listOf("Björk", "සන්තුෂ්", "A / B"), back.artists)
        assertEquals(listOf(id(1), id(2)), back.songs.map { it.id })
        assertEquals("Ünder neath", back.songs[1].title)
    }

    @Test fun aLongSummaryIsCutToWhatACameraReads() {
        val long = TasteSummary(List(12) { "Artist number $it " + "x".repeat(40) }, List(8) { song(it, "T".repeat(60), "A".repeat(60)) })
        val code = TasteCode.encode(long)
        assertTrue(code.toByteArray().size <= TasteCode.MAX_BYTES)
        val shown = TasteCode.fit(long)
        assertEquals(shown.songs.size, TasteCode.decode(code)!!.songs.size)
        assertTrue(shown.songs.isNotEmpty())
    }

    @Test fun anythingElseIsRefused() {
        val header = "SPOTLESS TASTE 1"
        listOf(
            null, "", "https://example.com", header, "SPOTLESS TASTE 2\naBjörk", "$header\nxBjörk", "$header\na", "$header\n\naB",
            "$header\nsshort|Title|Artist", "$header\ns${id(1)}|Title", "$header\ns${id(1)}|a|b|c", "$header\ns${id(1)}||Artist",
            "$header\ns../../../etc/passwd00|Title|Artist",
            header + "\naName".repeat(TasteCode.MAX_ARTISTS + 1),
            header + "\na" + "x".repeat(5_000),
        ).forEach { assertNull("accepted: $it", TasteCode.decode(it)) }
    }

    @Test fun aNameCannotCarryHiddenControls() {
        val back = TasteCode.decode("SPOTLESS TASTE 1\naAb\u202Ecd\u0007e\u200B")!!
        assertEquals(listOf("Abcd e"), back.artists)
    }

    @Test fun historyGivesTheMostPlayedAndLeavesEpisodesOut() {
        val listens = List(3) { listen("spotify:track:${id(1)}|x", "One", "Ana") } +
            List(2) { listen("spotify:track:${id(2)}", "Two", "Ben") } +
            List(5) { listen("episode:abc", "Talk", "Pod", episode = true) } +
            listen("local:content://media/1", "Mine", "Ben")
        val summary = TasteCode.fromListens(listens)
        assertEquals(listOf(id(1), id(2)), summary.songs.map { it.id })
        assertEquals(setOf("Ana", "Ben"), summary.artists.toSet())
        assertTrue(TasteCode.fromListens(emptyList()).isEmpty)
    }

    @Test fun theSameTasteIsAHundredAndNothingSharedIsZero() {
        val a = TasteSummary(listOf("Ana", "Ben"), listOf(song(1), song(2)))
        assertEquals(100, TasteMatch.compare(a, a).percent)
        val b = TasteSummary(listOf("Cat"), listOf(song(3)))
        val none = TasteMatch.compare(a, b)
        assertEquals(0, none.percent)
        assertTrue(none.artists.isEmpty() && none.songs.isEmpty())
    }

    @Test fun bothPhonesSeeTheSameMatchAndMirroredSwaps() {
        val a = TasteSummary(listOf("Beyoncé", "Ana", "Ben"), listOf(song(1), song(2, artist = "Cat"), song(5, artist = "Zed")))
        val b = TasteSummary(listOf("Cat", "beyonce"), listOf(song(1), song(3), song(4, artist = "Ana")))
        val mine = TasteMatch.compare(a, b)
        val theirs = TasteMatch.compare(b, a)
        assertEquals(mine.percent, theirs.percent)
        assertTrue(mine.percent in 1..99)
        assertEquals(listOf("Beyoncé"), mine.artists)
        assertEquals(listOf(id(1)), mine.songs.map { it.id })
        // The swap prefers an artist the other already plays.
        assertEquals(id(4), mine.forMe?.id)
        assertEquals(id(2), mine.forThem?.id)
        assertEquals(mine.forMe, theirs.forThem)
        assertEquals(mine.forThem, theirs.forMe)
    }

    @Test fun artistsAloneStillMatch() {
        assertEquals(100, TasteMatch.compare(TasteSummary(listOf("Ana")), TasteSummary(listOf("ANA"))).percent)
        assertNull(TasteMatch.compare(TasteSummary(listOf("Ana")), TasteSummary(listOf("ANA"))).forMe)
    }

    @Test fun namesInOtherScriptsStayApart() {
        assertFalse(TasteMatch.fold("කි") == TasteMatch.fold("කු"))
        assertEquals("!!!", TasteMatch.fold("!!!"))
    }
}
