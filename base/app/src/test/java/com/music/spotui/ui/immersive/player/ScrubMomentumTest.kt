/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The seek bar's flick: it runs on and stops by itself, and an aimed release stays where it is. */
class ScrubMomentumTest {
    @Test fun anAimedReleaseStaysUnderTheFinger() {
        for (speed in listOf(0f, 0.3f, -0.5f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val run = ScrubCoast(0.4f, speed, 0.99f)
            assertEquals(0f, run.seconds, 0f)
            assertEquals(0.4f, run.at(1f), 0f)
            assertFalse(run.hitsEnd)
        }
    }

    @Test fun aFlickRunsOnInItsDirectionSlowsAndStops() {
        for (sign in listOf(1f, -1f)) {
            val run = ScrubCoast(0.5f, sign * 1.2f, 0.99f)
            assertTrue(run.seconds in 0.1f..0.6f)
            val steps = (0..100).map { (run.at(run.seconds * it / 100f) - 0.5f) * sign }
            val gains = steps.zipWithNext { a, b -> b - a }
            assertTrue("Never back", gains.all { it >= -1e-5f })
            assertTrue("Slower and slower", gains.zipWithNext().all { (a, b) -> b <= a + 1e-5f })
            assertTrue("At rest at the end", gains.last() < gains.first() * 0.05f)
            assertEquals("It stays where it stopped", run.at(run.seconds), run.at(9f), 0f)
        }
        val soft = ScrubCoast(0.2f, 0.8f, 0.99f)
        val hard = ScrubCoast(0.2f, 1.6f, 0.99f)
        assertTrue(hard.at(9f) > soft.at(9f))
    }

    @Test fun itLeavesAtTheSpeedOfTheFinger() {
        val run = ScrubCoast(0.2f, 1.5f, 0.99f)
        assertEquals(1.5f, (run.at(0.002f) - 0.2f) / 0.002f, 0.05f)
    }

    @Test fun aHardFlickStopsAtTheEndsAndNeverInTheNextSong() {
        val end = scrubCoastEnd(0.9f, 200_000L)
        assertEquals(0.985f, end, 0.0001f)
        val on = ScrubCoast(0.9f, 3f, end)
        assertTrue(on.hitsEnd)
        assertEquals(end, on.at(on.seconds), 0.001f)
        val back = ScrubCoast(0.05f, -3f, 0.99f)
        assertTrue(back.hitsEnd)
        assertEquals(0f, back.at(back.seconds), 0.001f)
        assertEquals("Let go past the margin it stays there", 0.995f, scrubCoastEnd(0.995f, 200_000L), 0f)
        assertEquals(0.4f, scrubCoastEnd(0.4f, 2_000L), 0f)
    }

    @Test fun ticksAreThinnedOutWhileTheHandleIsFast() {
        val ticks = ScrubTicks(0.5f, 0L)
        assertFalse("Too soon", ticks.crossed(0.53f, 20L))
        assertTrue(ticks.crossed(0.55f, 60L))
        assertFalse("Same step", ticks.crossed(0.551f, 200L))
        assertTrue(ticks.crossed(0.51f, 300L))
        // Two seconds of a fast handle: no more than one tick in 50 ms.
        val fast = ScrubTicks(0f, 0L)
        assertTrue((1..200).count { fast.crossed(it * 0.03f, it * 10L) } <= 40)
    }

    @Test fun oneReleaseIsOneSeekAndACaughtHandleIsStillHeld() {
        val scrub = PlayerScrub()
        val seeks = mutableListOf<Float>()
        assertNull("At rest there is nothing to catch", scrub.catchCoast())
        scrub.drag(0.2f)
        scrub.drag(0.6f)
        assertTrue(scrub.scrubbing)
        assertTrue(seeks.isEmpty())
        scrub.release { seeks += it }
        assertEquals(listOf(0.6f), seeks)
        assertFalse(scrub.scrubbing)
        assertEquals("Shown where it was dropped until the player agrees", 0.6f, scrub.shown(0L, 100_000L), 0f)
        scrub.drop()
        assertEquals(1, seeks.size)
    }
}
