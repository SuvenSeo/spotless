/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricClockTest {
    private val msToNs = 1_000_000L

    @Test fun advancesMonotonicallyAndFreezesWhenPaused() {
        val clock = LyricClock()
        clock.reset(positionMs = 10_000L, isPlaying = true, nowNs = 0L)
        val t1 = clock.step(50L * msToNs)
        val t2 = clock.step(100L * msToNs)
        assertTrue("expected forward step, got $t1", t1 in 10_045L..10_055L)
        assertTrue("expected monotonic advance, got $t2 after $t1", t2 > t1)

        clock.observe(positionMs = 10_120L, isPlaying = false, nowNs = 120L * msToNs)
        assertEquals(10_120L, clock.step(500L * msToNs))
    }

    @Test fun rejectsSingleBackwardOutlierWithoutWobble() {
        val clock = LyricClock()
        clock.reset(positionMs = 20_000L, isPlaying = true, nowNs = 0L)
        val before = clock.step(100L * msToNs)
        // One isolated glitch 600 ms behind expected position is ignored.
        clock.observe(positionMs = 19_500L, isPlaying = true, nowNs = 100L * msToNs)
        val after = clock.step(150L * msToNs)
        assertTrue("single outlier caused wobble: $before -> $after", after >= before)
    }

    @Test fun learnsFasterPlaybackRateWithoutClamping() {
        val clock = LyricClock()
        clock.reset(positionMs = 0L, isPlaying = true, nowNs = 0L)
        // Feed 1.5x observations over 12 seconds so the smoothed EMA converges above 1.25x.
        for (i in 1..12) {
            clock.observe(positionMs = i * 1_500L, isPlaying = true, nowNs = i * 1_000L * msToNs)
        }
        assertTrue("expected learnedRate > 1.25, got ${clock.currentRate()}", clock.currentRate() > 1.25)
        val before = clock.step(12_000L * msToNs)
        val after = clock.step(12_200L * msToNs)
        val advanced = after - before
        assertTrue("expected >250ms advance in 200ms wall time at learned ~1.5x, got $advanced", advanced > 250L)
    }

    @Test fun snapsImmediatelyOnLargeSeek() {
        val clock = LyricClock()
        clock.reset(positionMs = 5_000L, isPlaying = true, nowNs = 0L)
        clock.observe(positionMs = 95_000L, isPlaying = true, nowNs = 100L * msToNs)
        assertEquals(95_000L, clock.step(100L * msToNs))
    }

    @Test fun glidesSmoothlyOnShortSeek() {
        val clock = LyricClock()
        clock.reset(positionMs = 10_000L, isPlaying = true, nowNs = 0L)
        clock.step(50L * msToNs)
        // 800 ms seek triggers smoothstep glide over 260 ms.
        clock.observe(positionMs = 10_850L, isPlaying = true, nowNs = 50L * msToNs)
        clock.observe(positionMs = 10_866L, isPlaying = true, nowNs = 66L * msToNs)
        val mid = clock.step(180L * msToNs)
        assertTrue("expected mid-glide position between 10050 and 10980, got $mid", mid in 10_150L..10_960L)
        val end = clock.step(350L * msToNs)
        assertTrue("expected settled glide near 11150, got $end", end in 11_050L..11_250L)
    }
}
