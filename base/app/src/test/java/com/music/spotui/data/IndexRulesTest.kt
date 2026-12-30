package com.music.spotui.data

import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.IndexKind
import com.music.spotui.data.index.IndexRules
import com.music.spotui.data.index.IndexedItem
import com.music.spotui.data.index.TrackFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexRulesTest {
    private fun track(id: String, name: String = id, tags: List<String> = emptyList(), plays: Int = 0,
                      cleared: Boolean = false, guess: Boolean = false, downloaded: Boolean = false, year: Int = 0) =
        IndexedItem(
            uri = "spotify:track:$id", kind = IndexKind.TRACK, name = name, album = "Album", artists = listOf("Artist"),
            playCount = plays, tags = tags, aiCleared = cleared, aiSuspect = guess, downloaded = downloaded, year = year,
        )

    private fun song(id: String, explicit: Boolean = false) =
        SongsModel(id = 0, title = id, album = "", singer = "", coverUri = "", url = "", spotifyTrackId = id, explicit = explicit)

    @Test fun aGenreFilterKeepsOnlyTheRowsThatCarryIt() {
        val pop = TrackFilter(genres = setOf("pop"))
        assertTrue(pop.keeps(song("1"), track("1").copy(genres = listOf("pop", "dance pop"))))
        assertFalse(pop.keeps(song("2"), track("2").copy(genres = listOf("rock"))))
        assertTrue("Spotify names genres in its own case", pop.keeps(song("3"), track("3").copy(genres = listOf("Pop"))))
    }

    @Test fun aGenreFilterKeepsTheRowsItHasNoGenreFor() {
        // The index learns genres per artist as pages are read: a list opened before that must not
        // empty itself, so a row with no genre (or no index row at all) is kept.
        val pop = TrackFilter(genres = setOf("pop"))
        assertTrue(pop.keeps(song("1"), track("1")))
        assertTrue(pop.keeps(song("2"), null))
    }

    @Test fun twoGenresKeepARowThatCarriesEither() {
        val filter = TrackFilter(genres = setOf("pop", "rock"))
        assertTrue(filter.keeps(song("1"), track("1").copy(genres = listOf("rock"))))
        assertTrue(filter.keeps(song("2"), track("2").copy(genres = listOf("pop"))))
        assertFalse(filter.keeps(song("3"), track("3").copy(genres = listOf("jazz"))))
    }

    @Test fun aGenreFilterIsNotOffAndAListOfGenresIsMostCommonFirst() {
        assertFalse(TrackFilter(genres = setOf("pop")).isOff)
        assertTrue(TrackFilter.NONE.isOff)
        val genres = IndexRules.allGenres(listOf(
            track("1").copy(genres = listOf("pop")), track("2").copy(genres = listOf("pop")),
            track("3").copy(genres = listOf("rock")),
        ))
        assertEquals(listOf("pop", "rock"), genres)
    }

    @Test fun aRebuildKeepsTheUsersTags() {
        val before = mapOf("spotify:track:1" to track("1", tags = listOf("gym")))
        val after = IndexRules.merge(before, listOf(track("1", name = "Renamed")), "liked")
        assertEquals(listOf("gym"), after.getValue("spotify:track:1").tags)
        assertEquals("Renamed", after.getValue("spotify:track:1").name)
    }

    @Test fun aRebuildKeepsTheNotAiCorrection() {
        val before = mapOf("spotify:track:1" to track("1", guess = true, cleared = true))
        val after = IndexRules.merge(before, listOf(track("1", guess = true)), "liked")
        assertTrue(after.getValue("spotify:track:1").aiCleared)
        assertFalse(after.getValue("spotify:track:1").guessedAi)
    }

    @Test fun playsAndLastPlayNeverGoBack() {
        val before = mapOf("spotify:track:1" to track("1", plays = 7).copy(lastPlayed = 200L))
        val after = IndexRules.merge(before, listOf(track("1", plays = 0).copy(lastPlayed = 100L)), "liked")
        assertEquals(7, after.getValue("spotify:track:1").playCount)
        assertEquals(200L, after.getValue("spotify:track:1").lastPlayed)
    }

    @Test fun aDownloadMarkSurvivesARebuildThatDoesNotKnowTheFiles() {
        val before = mapOf("spotify:track:1" to track("1", downloaded = true))
        val after = IndexRules.merge(before, listOf(track("1", downloaded = false)), "liked")
        assertTrue(after.getValue("spotify:track:1").downloaded)
    }

    @Test fun aRowTheSourceDroppedIsForgotten() {
        val before = mapOf("spotify:track:1" to track("1").copy(sources = listOf("liked")), "spotify:track:2" to track("2").copy(sources = listOf("liked")))
        val after = IndexRules.merge(before, listOf(track("1")), "liked")
        assertNull(after["spotify:track:2"])
    }

    @Test fun aTaggedRowThatLeftTheLibraryIsKept() {
        val before = mapOf("spotify:track:1" to track("1", tags = listOf("keep me")).copy(sources = listOf("liked")))
        val after = IndexRules.merge(before, emptyList(), "liked")
        assertEquals(listOf("keep me"), after.getValue("spotify:track:1").tags)
    }

    @Test fun aPlayedRowThatLeftTheLibraryIsKept() {
        val before = mapOf("spotify:track:1" to track("1", plays = 3).copy(sources = listOf("liked")))
        val after = IndexRules.merge(before, emptyList(), "liked")
        assertEquals(3, after.getValue("spotify:track:1").playCount)
    }

    @Test fun aRebuildOnlyDropsTheRowsItsOwnSourceAdded() {
        val before = mapOf(
            "spotify:track:1" to track("1").copy(sources = listOf("liked")),
            "spotify:album:1" to IndexedItem("spotify:album:1", IndexKind.ALBUM, "Album").copy(sources = listOf("library")),
        )
        val after = IndexRules.merge(before, emptyList(), "liked")
        assertNull(after["spotify:track:1"])
        assertEquals("Album", after.getValue("spotify:album:1").name)
    }

    @Test fun aRowTwoSourcesKnowStaysTheirs() {
        val before = mapOf("spotify:track:1" to track("1").copy(sources = listOf("liked", "album")))
        val after = IndexRules.merge(before, emptyList(), "liked")
        assertEquals("spotify:track:1", after.getValue("spotify:track:1").uri)
        assertEquals(listOf("album"), after.getValue("spotify:track:1").sources)
    }

    @Test fun albumProvenanceAndYearSurviveUnlikeAndRelike() {
        val album = track("1").copy(year = 1999, sources = listOf("album"))
        val albumRows = IndexRules.merge(emptyMap(), listOf(album))
        val liked = IndexRules.merge(albumRows, listOf(track("1")), "liked")
        val removed = IndexRules.merge(liked, emptyList(), "liked")
        assertEquals(listOf("album"), removed.getValue(album.uri).sources)
        assertEquals(1999, removed.getValue(album.uri).year)
        assertEquals(1999, IndexRules.merge(removed, listOf(track("1")), "liked").getValue(album.uri).year)
        // An older index may have learned the year before recording the source marker.
        val older = liked.mapValues { it.value.copy(sources = listOf("liked")) }
        assertEquals(1999, IndexRules.merge(older, emptyList(), "liked").getValue(album.uri).year)
    }

    @Test fun tagsAreTrimmedDeduplicatedWithoutCaseAndCapped() {
        val tags = IndexRules.cleanTags(listOf("  Gym ", "gym", "", "a".repeat(40), "Home"))
        assertEquals(listOf("Gym", "a".repeat(IndexRules.TAG_MAX), "Home"), tags)
    }

    @Test fun allTagsAreSortedAndOneSpellingEach() {
        val tags = IndexRules.allTags(listOf(track("1", tags = listOf("Zed", "alpha")), track("2", tags = listOf("ALPHA"))))
        assertEquals(listOf("alpha", "Zed"), tags)
    }

    @Test fun aTagFilterKeepsOnlyItsRowsIgnoringCase() {
        val index = mapOf("spotify:track:1" to track("1", tags = listOf("Gym")))
        val filter = TrackFilter(tag = "gym")
        assertTrue(filter.keeps(song("1"), index["spotify:track:1"]))
        assertFalse(filter.keeps(song("2"), null))
    }

    @Test fun theAiFilterKeepsOnlyGuessesAndNotTheCorrectedOnes() {
        val index = mapOf(
            "spotify:track:1" to track("1", guess = true),
            "spotify:track:2" to track("2", guess = true, cleared = true),
        )
        val filter = TrackFilter(aiGuessOnly = true)
        assertTrue(filter.keeps(song("1"), index["spotify:track:1"]))
        assertFalse(filter.keeps(song("2"), index["spotify:track:2"]))
    }

    @Test fun hidingTheGuessDropsItsRowsAndKeepsTheCorrectedOnes() {
        val index = mapOf(
            "spotify:track:1" to track("1", guess = true),
            "spotify:track:2" to track("2", guess = true, cleared = true),
        )
        val filter = TrackFilter(hideAiGuess = true)
        assertFalse(filter.keeps(song("1"), index["spotify:track:1"]))
        assertTrue(filter.keeps(song("2"), index["spotify:track:2"]))
    }

    @Test fun hidingExplicitDropsOnlyTheExplicitRows() {
        val filter = TrackFilter(hideExplicit = true)
        assertFalse(filter.keeps(song("1", explicit = true), null))
        assertTrue(filter.keeps(song("2"), null))
    }

    @Test fun anOffFilterKeepsEverything() {
        assertTrue(TrackFilter.NONE.isOff)
        assertTrue(TrackFilter.NONE.keeps(song("1", explicit = true), null))
    }
}
