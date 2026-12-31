package com.music.spotui.queue

import com.music.spotui.queue.TasteRules.Fact
import com.music.spotui.queue.TasteRules.Reach
import com.music.spotui.queue.TasteRules.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteRulesTest {
    // k*: known artists, n*: new ones.
    private val radio = (1..20).flatMap { listOf("k$it", "n$it") }
    private val fact: (String) -> Fact = { Fact(familiar = it.startsWith("k")) }
    private fun share(songs: List<String>) = songs.count { it.startsWith("n") }.toDouble() / songs.size

    @Test fun offOrInTheMiddleChangesNothing() {
        assertEquals(radio, TasteRules.pick(radio, Settings(on = false, reach = Reach.NEW), fact = fact))
        assertEquals(radio, TasteRules.pick(radio, Settings(on = true), fact = fact))
        assertTrue(TasteRules.leaving(radio, Settings(on = true), fact).isEmpty())
    }

    @Test fun theSliderSetsTheShareOfNewSongs() {
        assertEquals(0.0, share(TasteRules.pick(radio, Settings(true, Reach.FAMILIAR), fact = fact)), 0.0)
        assertEquals(1.0, share(TasteRules.pick(radio, Settings(true, Reach.NEW), fact = fact)), 0.0)
        assertEquals(0.25, share(TasteRules.pick(radio, Settings(true, Reach.MOSTLY_FAMILIAR), fact = fact)), 0.04)
        assertEquals(0.75, share(TasteRules.pick(radio, Settings(true, Reach.MOSTLY_NEW), fact = fact)), 0.04)
    }

    @Test fun eachSideKeepsItsOrder() {
        val out = TasteRules.pick(radio, Settings(true, Reach.MOSTLY_NEW), fact = fact)
        assertEquals(out.filter { it.startsWith("n") }, radio.filter { it in out && it.startsWith("n") })
        assertEquals(out.size, out.toSet().size)
    }

    @Test fun aRadioWithTooFewOfOneSideIsFilledUp() {
        val songs = listOf("k1") + (1..30).map { "n$it" }
        val out = TasteRules.pick(songs, Settings(true, Reach.FAMILIAR), fact = fact)
        assertEquals(TasteRules.ENOUGH, out.size)
        assertTrue("k1" in out)
    }

    @Test fun aGenreSwitchedOffGoesAndAnUnknownOneStays() {
        val genres = mapOf("a" to setOf("rock"), "b" to setOf("jazz", "soul"), "c" to emptySet())
        val s = Settings(true, offGenres = setOf("jazz"))
        val f: (String) -> Fact = { Fact(true, genres.getValue(it)) }
        assertEquals(listOf("a", "c"), TasteRules.pick(listOf("a", "b", "c"), s, fact = f))
        assertEquals(listOf("b"), TasteRules.leaving(listOf("a", "b", "c"), s, f))
    }

    @Test fun switchesAreTheGenresInHandAndTheOnesOff() {
        val facts = listOf(Fact(true, setOf("rock")), Fact(true, setOf("rock", "folk")), Fact(false))
        assertEquals(listOf("jazz", "rock", "folk"), TasteRules.switches(facts, setOf("jazz")))
        assertTrue(TasteRules.switches(listOf(Fact(true)), emptySet()).isEmpty())
    }
}
