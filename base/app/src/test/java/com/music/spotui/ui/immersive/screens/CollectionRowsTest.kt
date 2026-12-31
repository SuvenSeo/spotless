package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.api.SpotifySync
import com.music.spotui.data.entity.AlbumsModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CollectionRowsTest {
    @Test fun `the latest release and its own section never share a row key`() {
        val album = AlbumsModel(id = 1, artists = "A", coverUri = "", name = "Newest", time = "2026", type = "album", spotifyId = "x1")
        val keys = listOf("latest", "albums", "singles", "featured", "other").map { releaseRowKey(it, album) }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun `an undone removal goes back before its nearest neighbour still there`() {
        assertEquals("c", SpotifySync.restorePlace(listOf("b", "c", "d"), listOf("a", "c", "d", "new"), "new"))
        assertEquals("d", SpotifySync.restorePlace(listOf("", "d"), listOf("d", "new"), "new"))
    }

    @Test fun `an undone removal of the last row stays at the bottom`() {
        assertNull(SpotifySync.restorePlace(emptyList(), listOf("a", "new"), "new"))
        assertNull(SpotifySync.restorePlace(listOf("gone"), listOf("a", "new"), "new"))
    }
}
