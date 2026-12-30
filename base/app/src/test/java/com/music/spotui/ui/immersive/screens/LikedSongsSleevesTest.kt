/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.SongsModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LikedSongsSleevesTest {
    private fun song(art: String, album: String = "") = SongsModel().copy(coverUri = art, albumId = album)

    @Test fun takesThreeDistinctArtworkAndAlbumsInCollectionOrder() {
        val prefix = "https://i.scdn.co/image/"
        assertEquals(listOf(prefix + "a", prefix + "b", prefix + "c"), likedSleeveCovers(listOf(
            song(" "), song("spotify:image:a", "album-a"), song(prefix + "a"),
            song("spotify:image:alternative", "album-a"), song(" spotify:image:b "),
            song(prefix + "c", "album-c"), song(prefix + "d"),
        )))
    }

    @Test fun doesNotInventMissingCovers() {
        val art = "https://i.scdn.co/image/a"
        assertEquals(emptyList<String>(), likedSleeveCovers(emptyList()))
        assertEquals(emptyList<String>(), likedSleeveCovers(listOf(song(""))))
        assertEquals(listOf(art), likedSleeveCovers(listOf(song(art), song(art))))
        assertEquals(listOf(art, "https://i.scdn.co/image/b"), likedSleeveCovers(listOf(song(art), song("spotify:image:b"))))
    }

    @Test fun usesExistingEditorialLayoutOnlyOnMatchingRoutes() {
        assertTrue(usesEditorialCollection("liked", apple = true))
        assertFalse(usesEditorialCollection("liked", apple = false))
        assertFalse(usesEditorialCollection("liked-artist", apple = true))
        assertTrue(usesEditorialCollection("playlist", apple = true))
        assertTrue(usesEditorialCollection("album", apple = true))
    }
}
