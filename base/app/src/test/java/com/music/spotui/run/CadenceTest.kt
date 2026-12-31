/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CadenceTest {
    private fun song(key: String, bpm: Double) = RunSong(key, key, "", bpm, tapped = false)

    @Test fun evenStepsGiveTheirPace() {
        val tracker = CadenceTracker()
        var at = 0L
        repeat(20) { at += 350; tracker.step(at) }
        assertEquals(171, tracker.cadence(at))
    }

    @Test fun oneMissedStepDoesNotMoveIt() {
        val tracker = CadenceTracker()
        var at = 0L
        repeat(20) { i -> at += if (i == 12) 700 else 350; tracker.step(at) }
        assertEquals(171, tracker.cadence(at))
    }

    @Test fun nothingIsClaimedTooEarlyOrAfterStopping() {
        val tracker = CadenceTracker()
        repeat(5) { tracker.step(it * 350L + 1) }
        assertNull(tracker.cadence(1_500))
        repeat(20) { tracker.step(2_000L + it * 350L) }
        val last = 2_000L + 19 * 350L
        assertEquals(171, tracker.cadence(last + 500))
        assertNull(tracker.cadence(last + 4_000))
        assertNull(tracker.cadence(last + 60_000))
    }

    @Test fun stepsOutOfOrderAreDropped() {
        val tracker = CadenceTracker()
        repeat(20) { tracker.step(it * 400L + 400); tracker.step(it * 400L + 100) }
        assertEquals(150, tracker.cadence(8_000))
    }

    @Test fun tapsGiveATempoAndAPauseStartsAgain() {
        val taps = TapTempo()
        repeat(TapTempo.ENOUGH - 1) { taps.tap(it * 500L) }
        assertNull(taps.bpm())
        taps.tap((TapTempo.ENOUGH - 1) * 500L)
        assertEquals(120, taps.bpm())
        taps.tap(60_000L)
        assertEquals(1, taps.count)
        assertNull(taps.bpm())
    }

    @Test fun aSongAtHalfTheStepsFits() {
        assertEquals(170.0, RunPicker.feltTempo(85.0, 172), 0.0)
        assertEquals(80.0, RunPicker.feltTempo(160.0, 78), 0.0)
        val songs = listOf(song("slow", 85.0), song("off", 128.0))
        assertEquals("slow", RunPicker.pick(172, songs, emptyList())?.key)
    }

    @Test fun noSongIsForcedOnAPaceItDoesNotFit() {
        assertNull(RunPicker.pick(172, listOf(song("a", 128.0), song("b", 100.0)), emptyList()))
        assertNull(RunPicker.pick(172, emptyList(), emptyList()))
    }

    @Test fun songsNotHeardYetComeFirstThenTheOldest() {
        val songs = listOf(song("a", 172.0), song("b", 170.0), song("c", 166.0))
        assertEquals("a", RunPicker.pick(172, songs, emptyList())?.key)
        assertEquals("b", RunPicker.pick(172, songs, listOf("a"))?.key)
        assertEquals("c", RunPicker.pick(172, songs, listOf("a", "b"))?.key)
        assertEquals("a", RunPicker.pick(172, songs, listOf("a", "b", "c"))?.key)
        assertEquals("b", RunPicker.pick(172, songs, listOf("a", "b", "c", "a"))?.key)
        assertNull(RunPicker.pick(172, listOf(song("a", 172.0)), listOf("a")))
    }
}
