/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.api.Api
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.preferences.HomeLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeEditionPlanTest {
    private val albums = (1..7).map { HomeItem.Album("a$it", "Same title", "original-$it", "Artist $it") }
    private val mixes = (1..14).map { HomeItem.Playlist("Playlist $it", "pick-$it", "source", "m$it") }
    private val artist = HomeItem.Artist("Artist", "photo", "a1")
    private val liked = HomeItem.Playlist("Liked Songs", "saved", "", Api.HomeCache.LIKED_SONGS_ID)
    private val entries = listOf(HomeSection("Discover", listOf(artist) + albums),
        HomeSection("Mélanges", mixes + mixes.first()), HomeSection("Later", albums.take(3)))
    private val styles = HomeLayout.entries.filter { it.appliesTo("") }

    @Test fun fiveMusicStylesDoNotChangeCurrentPreviousOrPodcastAndBookFeeds() {
        assertEquals(5, styles.size)
        for (layout in HomeLayout.entries) {
            assertFalse(layout.appliesTo("podcasts-chip"))
            assertFalse(layout.appliesTo("audiobooks-chip"))
            assertEquals(layout in styles, layout.appliesTo("music-chip"))
        }
        assertFalse(HomeLayout.CURRENT.appliesTo(""))
        assertFalse(HomeLayout.PREVIOUS.appliesTo(""))
    }

    @Test fun featureKeepsIdsArtworkAndEveryRemainingDestinationWithoutRepeatingItsOwnPicks() {
        val original = entries.flatMap { it.items }.toSet()
        styles.forEach { layout ->
            val p = homeEditionPlan(layout, listOf(liked), entries)
            val tail = p.remaining.flatMap { it.items }
            assertEquals(original, (p.feature + tail).toSet())
            assertTrue(p.feature.none { it in tail })
            assertEquals(p.feature.size, p.feature.distinctBy { it.playUri }.size)
            assertEquals(listOf(liked), p.shortcuts)
            assertTrue(artist in tail)
        }
    }

    @Test fun apertureAndShelfUseRealAlbumsEvenWhenAnotherKindHasTheSameId() {
        listOf(HomeLayout.APERTURE, HomeLayout.LISTENING_ROOM).forEach { layout ->
            val p = homeEditionPlan(layout, emptyList(), entries)
            assertEquals(albums.take(4), p.feature)
            assertTrue(artist in p.remaining.flatMap { it.items })
        }
    }

    @Test fun prismUsesActualLocalizedHeadingAndRetainsLongMixTail() {
        val prism = homeEditionPlan(HomeLayout.PRISM, emptyList(), entries)
        assertEquals("Mélanges", prism.heading)
        assertEquals(mixes.take(12), prism.feature)
        assertEquals(mixes.drop(12), prism.remaining.single { it.title == "Mélanges" }.items)
    }

    @Test fun noFakeResumeOrInventedCardsForArtistOnlyAndEmptyFeeds() {
        val artists = listOf(HomeSection("Artists", listOf(artist)))
        styles.forEach { layout ->
            val p = homeEditionPlan(layout, emptyList(), artists)
            assertEquals(artists, p.remaining)
            assertTrue(p.feature.isEmpty())
            assertFalse(p.fullBleed)
            assertTrue(homeEditionPlan(layout, emptyList(), emptyList()).feature.isEmpty())
        }
        val resume = homeEditionPlan(HomeLayout.REWIND, emptyList(), entries, hasResume = true)
        assertTrue(resume.feature.isEmpty())
        assertEquals(entries, resume.remaining)
    }

    @Test fun gridOnlyDoesNotLeaveAnEmptyStageOrDuplicateAnAlbum() {
        for (layout in listOf(HomeLayout.APERTURE, HomeLayout.LISTENING_ROOM)) {
            val plan = homeEditionPlan(layout, listOf(liked, albums[0], artist), emptyList())
            assertEquals(listOf(albums[0]), plan.feature)
            assertEquals(listOf(liked, artist), plan.shortcuts)
        }
    }

    @Test fun deskEditsPreserveStableIdentityAndNeverResurrectAnOldShortcut() {
        val reordered = orderedDeskTiles(listOf(liked, artist, albums[0], albums[1]),
            listOf("spotify:album:retired", "spotify:album:a2", "spotify:artist:a1"))
        assertEquals(listOf(albums[1], artist, albums[0]), reordered)
        assertEquals("spotify:collection:tracks", liked.playUri)
    }

    @Test fun onlyRealTracksWithMultipleListensQualifyForOnRepeat() {
        fun listen(key: String, at: Long) = ListenHistory.Listen(
            at, key, "Same title", "Artist", "Record", "cover", 55_000, ListenHistory.Source.SPOTIFY,
        )
        val a = listen("spotify:track:" + "a".repeat(22), 100_000)
        val b = listen("spotify:track:" + "b".repeat(22), 200_000)
        val rows = listOf(a, b, b, a.copy(atMs = 300_000), b.copy(atMs = 400_000, playedMs = 9_000),
            b.copy(episode = true), b.copy(key = "local:file"), b.copy(key = "spotify:track:bad"))
        assertEquals(listOf(a.copy(atMs = 300_000)), editionPlays(rows, HomeLayout.APERTURE))
        assertEquals(listOf(300_000L, 200_000L, 100_000L), editionPlays(rows, HomeLayout.REWIND).map { it.atMs })
        assertEquals(listOf(300_000L, 200_000L), editionPlays(rows, HomeLayout.LISTENING_ROOM).map { it.atMs })
    }
}
