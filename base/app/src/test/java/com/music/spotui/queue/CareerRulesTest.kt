package com.music.spotui.queue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CareerRulesTest {
    private fun album(id: String, name: String, date: String, songs: Int = 10, type: String = "ALBUM") = CareerAlbum(id, name, date, songs = songs, type = type)

    @Test fun editionsShareOneName() {
        val same = listOf("Kid A", "KID A", "Kid A (Special Edition)", "Kid A - Remastered 2011", "Kid A [2009 Remaster]", "Kid A: Deluxe Edition", "Kid A (Deluxe) - Remastered")
        assertEquals(setOf("kid a"), same.map(CareerRules::baseTitle).toSet())
    }

    @Test fun namesThatOnlyLookLikeEditionsStay() {
        assertEquals("weezer green album", CareerRules.baseTitle("Weezer (Green Album)"))
        assertEquals("1989", CareerRules.baseTitle("1989"))
        assertEquals("live 1975", CareerRules.baseTitle("Live: 1975"))
        assertEquals("speakerboxxx the love below", CareerRules.baseTitle("Speakerboxxx/The Love Below"))
        assertNotEquals(CareerRules.baseTitle("Red"), CareerRules.baseTitle("Red (Taylor's Version)"))
        assertEquals("deluxe", CareerRules.baseTitle("Deluxe"))
    }

    @Test fun walksFirstToLastWithoutReissuesOrCompilations() {
        val walk = CareerRules.walk(listOf(
            album("3", "Third", "2003-01-01"),
            album("2r", "Second (Deluxe Edition)", "2015-05-05", songs = 25),
            album("best", "Greatest Hits", "2010", type = "COMPILATION"),
            album("1", "First", "1999"),
            album("2", "Second", "2001-06-01"),
            album("s", "A Single", "2000-01-01", songs = 1, type = "SINGLE"),
            album("k", "First (Karaoke Version)", "2005"),
        ))
        assertEquals(listOf("1", "2", "3"), walk.map { it.id })
    }

    @Test fun aRemasterStandingAloneIsKept() {
        assertEquals(listOf("r"), CareerRules.walk(listOf(album("r", "Old One (Remastered)", "2011"))).map { it.id })
    }

    @Test fun theOriginalDateWinsOverTheEditionKept() {
        // Two plain copies under one name: the earlier date holds the album's place.
        val walk = CareerRules.walk(listOf(album("late", "Same", "2012-01-01", songs = 9), album("early", "Same", "1975"), album("mid", "Mid", "1990")))
        assertEquals(listOf("early", "mid"), walk.map { it.id })
        val edition = CareerRules.walk(listOf(album("plain", "Same", "2012"), album("remaster", "Same (Remastered)", "1975"), album("mid", "Mid", "1990")))
        assertEquals(listOf("plain", "mid"), edition.map { it.id })
        assertEquals("1975", edition.first().date)
    }

    @Test fun singlesComeInWhenAsked() {
        val all = listOf(album("1", "First", "1999"), album("e", "An EP", "1998", type = "EP"))
        assertEquals(listOf("1"), CareerRules.walk(all).map { it.id })
        assertEquals(listOf("e", "1"), CareerRules.walk(all, singles = true).map { it.id })
    }

    @Test fun anAlbumIsHeardAtFourSongsInFive() {
        assertFalse(CareerRules.isHeard(7, 10))
        assertTrue(CareerRules.isHeard(8, 10))
        assertFalse(CareerRules.isHeard(3, 0))
        assertEquals(1f, CareerRules.share(12, 10), 0f)
    }

    @Test fun earlierPlaysCountOnceEachOnAnyEdition() {
        val a = album("a", "Kid A", "2000")
        val plays = listOf(
            CareerRules.Play("Idioteque", "Kid A (Special Edition)", listOf("Radiohead"), ""),
            CareerRules.Play("Idioteque - Remastered", "Kid A", listOf("Radiohead"), ""),
            CareerRules.Play("Optimistic", "Something else", listOf("Radiohead"), "spotify:album:a"),
            CareerRules.Play("Idioteque", "Kid A", listOf("A Tribute Band"), ""),
            CareerRules.Play("Airbag", "OK Computer", listOf("Radiohead"), ""),
        )
        assertEquals(setOf("idioteque", "optimistic"), CareerRules.heardBefore(a, "Radiohead", plays))
    }

    @Test fun nextCanPassOverWhatWasHeard() {
        val walk = listOf(album("1", "One", "1"), album("2", "Two", "2"), album("3", "Three", "3"))
        assertEquals("2", CareerRules.next(walk, "1", { it.id == "2" }, skipHeard = false)?.id)
        assertEquals("3", CareerRules.next(walk, "1", { it.id == "2" }, skipHeard = true)?.id)
        assertNull(CareerRules.next(walk, "3", { false }, skipHeard = false))
    }
}
