/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.home

import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeArrangementTest {
    private fun shelf(key: String, title: String = key) = HomeShelfRef("shelf:$key", title)
    private fun HomeArrangement.shown(vararg shelves: HomeShelfRef) = visible(shelves.toList()).map { it.key.removePrefix("shelf:") }

    private val a = shelf("a", "Jump back in")
    private val b = shelf("b", "Your top mixes")
    private val c = shelf("c", "New releases")
    private val d = shelf("d", "Popular radio")

    @Test fun untouchedHomeFollowsSpotify() {
        assertFalse(HomeArrangement().active)
        assertEquals(listOf("b", "a"), HomeArrangement().shown(b, a))
    }

    @Test fun theOrderHoldsWhenSpotifyShufflesItsShelves() {
        val mine = HomeArrangement().withOrder(listOf(c, a, b))
        assertEquals(listOf("c", "a", "b"), mine.shown(a, b, c))
        assertEquals(listOf("c", "a", "b"), mine.shown(b, c, a))
    }

    @Test fun aNewShelfAppearsUnderTheOnesPlacedAndThenKeepsItsPlace() {
        val mine = HomeArrangement().withOrder(listOf(c, a))
        assertEquals(listOf("c", "a", "d", "b"), mine.shown(d, a, b, c))
        val learned = mine.learn(listOf(d, a, b, c))
        assertEquals(listOf("c", "a", "d", "b"), learned.shown(b, c, d, a))
    }

    @Test fun learningTheSameHomeTwiceChangesNothing() {
        val once = HomeArrangement().withOrder(listOf(b, a)).learn(listOf(a, b, c), front = "shelf:x")
        assertEquals(once, once.learn(listOf(a, b, c), front = "shelf:y"))
    }

    @Test fun aRenamedShelfIsTheSameShelf() {
        val mine = HomeArrangement().withOrder(listOf(c, a, b)).withHidden(a.key, true, listOf(c, a, b))
        val renamed = a.copy(title = "Pick up where you left off")
        assertEquals(listOf("c", "b"), mine.shown(renamed, b, c))
        assertEquals("Pick up where you left off", mine.learn(listOf(renamed)).putAway.single().title)
    }

    @Test fun aShelfWithANewIdButItsOldNameIsTheSameShelf() {
        val mine = HomeArrangement().withOrder(listOf(c, a, b)).withHidden(a.key, true, listOf(c, a, b))
        val again = shelf("a2", "Jump Back In")
        assertEquals(listOf("c", "b"), mine.shown(again, b, c))
        assertEquals(listOf(again.key), mine.learn(listOf(again, b, c)).putAway.map { it.key })
    }

    @Test fun twoShelvesOfOneNameDoNotShareAPlace() {
        val one = shelf("1", "More like this")
        val two = shelf("2", "More like this")
        val mine = HomeArrangement().withOrder(listOf(one, b)).withHidden(one.key, true, listOf(one, b))
        assertEquals(listOf("b", "2"), mine.shown(one, two, b))
    }

    @Test fun aShelfOfTheAppIsNeverTakenForSpotifysOwn() {
        val mix = HomeShelfRef("mix:1", "Jump back in")
        val mine = HomeArrangement().withOrder(listOf(a, b)).withHidden(a.key, true, listOf(a, b))
        assertEquals(listOf(b, mix), mine.visible(listOf(mix, b)))
    }

    @Test fun aShelfAwayForADayReturnsToItsPlace() {
        val mine = HomeArrangement().withOrder(listOf(a, b, c))
        val moved = mine.withOrder(listOf(c, a)) // b is not on Home today
        assertEquals(listOf("c", "b", "a"), moved.shown(a, b, c))
    }

    @Test fun broughtBackAShelfStandsWhereItStood() {
        val away = HomeArrangement().withHidden(b.key, true, listOf(a, b, c))
        assertEquals(listOf("a", "c"), away.shown(a, b, c))
        assertTrue(away.isHidden(b.key))
        assertEquals(listOf("a", "b", "c"), away.withHidden(b.key, false, listOf(a, c)).shown(a, b, c))
    }

    @Test fun aNewMixLeadsAnArrangedHomeAndLeavesAnUntouchedOneAlone() {
        val mix = HomeShelfRef("mix:1", "Been a while")
        assertFalse(HomeArrangement().withFirst(mix).active)
        val mine = HomeArrangement().withOrder(listOf(a, b)).withFirst(mix)
        assertEquals(listOf(mix, a, b), mine.visible(listOf(a, b, mix)))
        assertEquals(listOf(a, b), mine.without(mix.key).visible(listOf(a, b)))
    }

    @Test fun placedShelvesOutliveTheOnesThatOnlyPassedBy() {
        var mine = HomeArrangement().withOrder(listOf(c, a)).withHidden(b.key, true, listOf(c, a, b))
        repeat(HomeArrangement.MAX_SLOTS * 2) { i -> mine = mine.learn(listOf(shelf("passing$i"))) }
        assertEquals(HomeArrangement.MAX_SLOTS, mine.slots.size)
        assertEquals(listOf(c.key, a.key, b.key), mine.slots.take(3).map { it.key })
    }

    @Test fun savedAndReadBack() {
        val mine = HomeArrangement().withOrder(listOf(b, a)).withHidden(a.key, true, listOf(b, a)).learn(emptyList(), "shelf:f", "shelf:g")
        assertEquals(mine, HomeArrangement.decoded(mine.encoded()))
        assertEquals(HomeArrangement(), HomeArrangement.decoded("not json"))
        assertEquals(HomeArrangement(), HomeArrangement.decoded(null))
    }

    // ── Spotify's sections ──

    private fun section(title: String, uri: String = "", id: String = title) =
        HomeSection(title, listOf(HomeItem.Album(id, id, "$id.jpg", "Artist")), uri)

    @Test fun keysComeFromTheIdAndNoTwoAreAlike() {
        val keys = HomeArrangement.keyed(listOf(
            section("", "spotify:section:grid"), section("Made for you", "spotify:section:1"),
            section("More for You!"), section("Another", "spotify:section:1"),
        )).map { it.uri }
        assertEquals(listOf(HomeArrangement.SHORTCUT_BLOCK, "shelf:spotify:section:1", "shelf:title:more for you",
            "shelf:spotify:section:1#2"), keys)
    }

    @Test fun theShortcutsStayFirstAndPutAwayShelvesGo() {
        val home = listOf(section("", "spotify:section:grid"), section("One", "1"), section("Two", "2"), section("Three", "3"))
        val refs = HomeArrangement.keyed(home).drop(1).map { HomeShelfRef(it.uri, it.title) }
        val mine = HomeArrangement().withOrder(refs.reversed()).withHidden(refs[1].key, true, refs)
        assertEquals(listOf("", "Three", "One"), mine.arranged(home).map { it.title })
        assertEquals(listOf("", "One", "Two", "Three"), HomeArrangement().arranged(home).map { it.title })
    }
}
