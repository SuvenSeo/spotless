package com.music.spotui.ui.navigation

import com.music.spotui.data.preferences.RecentItem
import org.junit.Assert.assertEquals
import org.junit.Test

class RadioArtistsTest {
    private fun item(type: String, name: String, singer: String = "", key: String = name) =
        RecentItem(type = type, key = key, name = name, singer = singer)

    @Test fun `playlist owners and podcast publishers are not artists`() {
        val artists = radioArtists(listOf(item("playlist", "Mix", "Some User"), item("show", "News", "A Publisher"), item("song", "One", "Adele")))
        assertEquals(listOf("Adele"), artists.map { it.name })
    }

    @Test fun `an artist opened in Search is listed with their id`() {
        val artists = radioArtists(listOf(item("song", "One", "Adele"), item("artist", "Adele", key = "id1"), item("artist", "Moby")))
        assertEquals(listOf("Adele" to "id1", "Moby" to ""), artists.map { it.name to it.id })
    }

    @Test fun `only the first artist of a song counts and a comma in a name stays`() {
        val artists = radioArtists(listOf(item("song", "One", "A, B"), item("song", "Two", "Tyler, The Creator, C")))
        assertEquals(listOf("A", "Tyler, The Creator"), artists.map { it.name })
    }
}
