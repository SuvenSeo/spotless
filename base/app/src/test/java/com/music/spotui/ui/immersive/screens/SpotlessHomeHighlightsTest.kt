package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.api.Api
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import org.junit.Assert.assertEquals
import org.junit.Test

class SpotlessHomeHighlightsTest {
    private val artist = HomeItem.Artist("Artist", "artist.jpg", "artist")
    private val first = HomeItem.Album("one", "Original Album", "original-art.jpg", "Artist")
    private val second = HomeItem.Album("two", "Other Album", "other-art.jpg", "Other Artist")
    private val show = HomeItem.Show("pod", "Podcast", "pod.jpg", "Podcaster", false)

    @Test fun artworkAndIdentityTravelTogetherWhenItemsArePromoted() {
        val mix = HomeSection("Mixed", listOf(artist, first))
        val albumShelf = HomeSection("Albums", listOf(second, first))
        val result = homeHighlights(listOf(mix, albumShelf))
        assertEquals(listOf(first), result.front)
        assertEquals(listOf(second), result.albums)
        assertEquals(listOf(mix.copy(items = listOf(artist))), result.remaining)
    }

    @Test fun podcastFacetDoesNotInventAnAlbumShelf() {
        val result = homeHighlights(listOf(HomeSection("Your shows", listOf(show))))
        assertEquals(listOf(show), result.front)
        assertEquals(emptyList<HomeItem>(), result.albums)
    }

    @Test fun nonMusicShortcutsDoNotInjectLikedSongs() {
        assertEquals(listOf(show), homeShortcuts(listOf(show), "Liked Songs", "podcasts-chip"))
        assertEquals(listOf(show), homeShortcuts(listOf(show), "Liked Songs", "audiobooks-chip"))
        assertEquals("Liked Songs", homeShortcuts(listOf(first), "Liked Songs", "music-chip").first().name)
    }

    @Test fun likedIsPinnedOnceBeforeTruncationAndKeepsTheServerArtwork() {
        val liked = HomeItem.Playlist("Liked Songs", "saved.jpg", "", Api.HomeCache.LIKED_SONGS_ID)
        val items = List(8) { first.copy(id = "id-$it") }
        for (facet in listOf("", "music-chip")) {
            for (slot in 0..8) {
                val grid = items.take(slot) + liked + items.drop(slot) + liked
                assertEquals(listOf(liked) + items.take(5), homeShortcuts(grid, "Liked Songs", facet))
            }
        }
    }

    @Test fun artistsOnlyFeedIsNotRecastAsAlbumArtwork() {
        val shelf = HomeSection("Artists", listOf(artist))
        assertEquals(HomeHighlights(emptyList(), emptyList(), listOf(shelf)), homeHighlights(listOf(shelf)))
    }

    @Test fun oversizedAlbumFeedRemainsReachableAfterPromotingTwelve() {
        val albumShelf = HomeSection("Albums", (1..20).map {
            second.copy(id = "album-$it", name = "Album $it")
        })
        val result = homeHighlights(listOf(HomeSection("Lead", listOf(show)), albumShelf))
        assertEquals(12, result.albums.size)
        assertEquals(albumShelf.items.drop(12), result.remaining.single().items)
        assertEquals(albumShelf.items, result.albums + result.remaining.single().items)
    }

    @Test fun promotedAlbumDoesNotRepeatWithDifferentArtworkInMixedTail() {
        val mixed = HomeSection("Mixed", listOf(artist, second, first.copy(imageUrl = "alternate.jpg")))
        val result = homeHighlights(listOf(HomeSection("Lead", listOf(first)), mixed))
        assertEquals(listOf(first), result.front)
        assertEquals(listOf(second), result.albums)
        assertEquals(listOf(artist), result.remaining.single().items)
    }
}
