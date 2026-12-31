/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.home.HomeArrangement
import com.music.spotui.data.home.HomeShelfRef
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeShelfOrderTest {
    private val one = HomeShelfRef("home:one", "One")
    private val two = HomeShelfRef("shelf:two", "Two")
    private val three = HomeShelfRef("shelf:three", "Three")

    @Test fun rowsThatAreNotShelvesKeepToTheTopAndTheFoot() {
        val rows = listOf(null, one, two, null, three, null)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), homeRowOrder(rows, HomeArrangement()))
        val mine = HomeArrangement().withOrder(listOf(three, one, two))
        assertEquals(listOf(0, 4, 1, 2, 3, 5), homeRowOrder(rows, mine))
    }

    @Test fun aShelfAddedByOtherCodeShowsWithoutBeingKnownHere() {
        val mine = HomeArrangement().withOrder(listOf(two, one))
        val added = HomeShelfRef("home:made-next-year", "Next year")
        assertEquals(listOf(2, 0, 1), homeRowOrder(listOf(one, added, two), mine))
    }

    @Test fun nothingButPlainRowsIsLeftAlone() {
        assertEquals(listOf(0, 1), homeRowOrder(listOf(null, null), HomeArrangement().withOrder(listOf(one))))
    }

    // ── Front Row and Albums for you, once Home is arranged ──

    private fun albums(key: String, vararg ids: String) =
        HomeSection(key, ids.map { HomeItem.Album(it, it, "$it.jpg", "Artist") }, "shelf:$key")
    private fun lists(key: String) = HomeSection(key, listOf(HomeItem.Playlist(key, "$key.jpg", "", key)), "shelf:$key")

    @Test fun frontRowStaysMadeFromItsShelf() {
        val rule = HighlightRule(front = "shelf:mixes", placed = setOf("shelf:radio"))
        val home = listOf(lists("radio"), lists("new"), lists("mixes"))
        assertEquals("shelf:mixes", homeHighlights(home, rule).frontKey)
        // Gone today: the first shelf without a place of its own, never one the person placed.
        assertEquals("shelf:new", homeHighlights(home.dropLast(1), rule).frontKey)
        assertEquals("shelf:radio", homeHighlights(listOf(lists("radio")), rule).frontKey)
    }

    @Test fun aPlacedAlbumShelfKeepsItsAlbums() {
        val placed = albums("mine", "1", "2")
        val shown = homeHighlights(listOf(lists("lead"), placed), HighlightRule(front = "shelf:lead", placed = setOf(placed.uri)))
        assertEquals(emptyList<HomeItem.Album>(), shown.albums)
        assertEquals(listOf(placed), shown.remaining)
    }

    @Test fun putAwayRowsGiveTheirShelvesBack() {
        val home = listOf(lists("lead"), albums("records", "1", "2"))
        val shown = homeHighlights(home, HighlightRule(showFront = false, showAlbums = false))
        assertEquals(emptyList<HomeItem>(), shown.front)
        assertEquals(home, shown.remaining)
    }
}
