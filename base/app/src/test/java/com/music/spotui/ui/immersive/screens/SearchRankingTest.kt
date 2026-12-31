/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.AlbumsModel
import com.music.spotui.data.entity.ArtistsModel
import com.music.spotui.data.entity.SearchResults
import com.music.spotui.data.entity.SongsModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchRankingTest {
    private fun song(title: String, singer: String) = SongsModel(title.hashCode(), title, "", singer, "", "", title)
    private fun album(name: String, by: String) = AlbumsModel(name.hashCode(), by, "", name, "")

    @Test fun anArtistSearchedByNameLeads() {
        val adele = ArtistsModel("Adele", "", "1")
        val data = SearchResults(songs = listOf(song("Hello", "Adele")), artists = listOf(adele))
        assertEquals(TopHit.Artist(adele), bestMatch("adele", data))
        assertEquals(emptyList<ArtistsModel>(), withoutTopHit(data, TopHit.Artist(adele)).artists)
    }

    @Test fun aSongBeatsAnUnrelatedArtistOfTheSameName() {
        val hello = song("Hello", "Adele")
        val data = SearchResults(songs = listOf(hello, song("Hello", "Lionel Richie")), artists = listOf(ArtistsModel("Hello", "", "2")))
        assertEquals(TopHit.Song(hello), bestMatch("hello", data))
    }

    @Test fun accentsAndCaseDoNotHideTheMatch() {
        val beyonce = ArtistsModel("Beyoncé", "", "3")
        assertEquals(TopHit.Artist(beyonce), bestMatch("beyonce", SearchResults(songs = listOf(song("Halo", "Beyoncé")), artists = listOf(beyonce))))
    }

    @Test fun anAlbumWinsWhenOnlyItsNameFits() {
        val album = album("Abbey Road", "The Beatles")
        val data = SearchResults(songs = listOf(song("Something", "The Beatles")), albums = listOf(album))
        assertEquals(TopHit.Album(album), bestMatch("abbey road", data))
    }

    @Test fun nothingFoundPromotesNothing() = assertNull(bestMatch("x", SearchResults()))
}
