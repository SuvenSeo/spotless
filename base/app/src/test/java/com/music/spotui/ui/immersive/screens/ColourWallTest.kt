/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.local.ListenHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ColourWallTest {
    private val red = 0xFF8C1C1C.toInt()
    private val pinkishRed = 0xFF8C1C22.toInt()
    private val green = 0xFF1C8C1C.toInt()
    private val blue = 0xFF1C1C8C.toInt()
    private val grey = 0xFF2E2D2F.toInt()

    private fun album(id: String, name: String = id, artists: String = "Artist", added: String = "") = LibraryEntry(
        spotifyId = id, name = name, subtitle = "$artists • Album", coverUri = "$id.jpg", isPlaylist = false,
        artists = artists, uri = "spotify:album:$id", addedAt = added,
    )
    private fun listen(at: Long, album: String, artists: List<String> = listOf("Artist"), context: String = "") = ListenHistory.Listen(
        atMs = at, key = "spotify:track:x", title = "Song", artist = artists.joinToString(", "), album = album, cover = "",
        playedMs = 60_000, source = ListenHistory.Source.SPOTIFY, artists = artists, context = context,
    )

    @Test fun redOnBothSidesOfTheWheelIsOneFamily() {
        assertEquals(WallOrder.family(red), WallOrder.family(pinkishRed))
        assertNotEquals(WallOrder.family(red), WallOrder.family(green))
        assertNotEquals(WallOrder.family(grey), WallOrder.family(red))
    }

    @Test fun theWallRunsThroughTheSpectrumThenGreyThenWhatIsNotReadYet() {
        val colours = mapOf("blue" to WallColour(blue, .2f), "grey" to WallColour(grey, .1f), "green" to WallColour(green, .4f),
            "red" to WallColour(red, .3f))
        assertEquals(listOf("red", "green", "blue", "grey", "new"),
            WallOrder.byColour(listOf("new", "blue", "grey", "green", "red")) { colours[it] })
    }

    @Test fun oneFamilyRunsFromDarkToLight() {
        val colours = mapOf("light" to WallColour(red, .9f), "dark" to WallColour(red, .1f), "middle" to WallColour(red, .5f))
        assertEquals(listOf("dark", "middle", "light"), WallOrder.byColour(colours.keys.toList()) { colours[it] })
    }

    @Test fun theWallDoesNotDependOnTheOrderColoursWereRead() {
        val colours = (0 until 30).associate { "a$it" to WallColour(listOf(red, green, blue, grey)[it % 4], it / 30f) }
        assertEquals(WallOrder.byColour(colours.keys.toList()) { colours[it] },
            WallOrder.byColour(colours.keys.reversed()) { colours[it] })
    }

    @Test fun neverHeardComesFirstThenTheLongestLeftAlone() {
        val albums = listOf(album("yesterday"), album("new", added = "2026-05-01"), album("lastYear"), album("old", added = "2019-05-01"), album("undated"))
        val heard = mapOf("yesterday" to 900L, "lastYear" to 100L)
        assertEquals(listOf("old", "new", "undated", "lastYear", "yesterday"),
            WallOrder.neglectedFirst(albums, { heard[it.spotifyId] ?: 0L }, { it.addedAt }).map { it.spotifyId })
    }

    @Test fun aListenCountsForItsAlbumByPageOrByNameAndArtist() {
        val albums = listOf(album("one", "Greatest Hits", "Queen"), album("two", "Greatest Hits", "Abba"), album("three", "Kid A", "Radiohead"))
        val heard = WallOrder.lastHeard(albums, listOf(
            listen(5, "Greatest Hits", listOf("Queen")), listen(9, "Greatest Hits", listOf("Queen", "Someone")),
            listen(7, "Kid A (Remaster)", listOf("Radiohead"), context = "spotify:album:three"),
            listen(8, "Greatest Hits", listOf("Cher")),
        ))
        assertEquals(mapOf("one" to 9L, "three" to 7L), heard)
    }

    @Test fun theBandReachesBothEndsOfTheWall() {
        assertEquals(0, WallOrder.focus(0, 20, 100))
        assertEquals(99, WallOrder.focus(80, 20, 100))
        assertEquals(0, WallOrder.focus(0, 20, 5))
        assertEquals(80, WallOrder.firstAt(1f, 20, 100))
        assertEquals(0, WallOrder.firstAt(1f, 20, 5))
    }

    @Test fun onlySavedAlbumsHangOnTheWallAndEachOnce() {
        val playlist = LibraryEntry("p", "List", "", "p.jpg", isPlaylist = true, uri = "spotify:playlist:p")
        assertEquals(listOf("a"), wallAlbums(listOf(playlist, album("a"), album("a"), album("b").copy(coverUri = ""))).map { it.spotifyId })
    }

    @Test fun coloursReadBackFromTheirFile() {
        val colours = mapOf("ab67616d1234" to WallColour(red, .25f), "mosaic" to WallColour(blue, 1f))
        assertEquals(colours, WallColours.decode(WallColours.encode(colours)))
        assertEquals(emptyMap<String, WallColour>(), WallColours.decode("damaged\nline of too many words"))
    }
}
