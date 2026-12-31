/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The player's small decisions, apart from any screen. */
class PlayerRulesTest {
    @Test fun aSwipeChangesTheSongByDistanceOrBySpeed() {
        assertEquals(1, trackSwipeDecision(-70f, 0f, 64f))
        assertEquals(-1, trackSwipeDecision(70f, 0f, 64f))
        assertEquals(0, trackSwipeDecision(-40f, 0f, 64f))
        assertEquals("A flick counts for where it was going", 1, trackSwipeDecision(-30f, -900f, 64f))
        assertEquals("Pulled out and thrown back stays", 0, trackSwipeDecision(-80f, 900f, 64f))
        assertEquals("A slip of the finger is no swipe", 0, trackSwipeDecision(-4f, -5_000f, 64f))
        assertEquals(0, trackSwipeDecision(Float.NaN, 0f, 64f))
    }

    @Test fun theCoverFollowsTheFingerAndGivesLessWithNothingThere() {
        assertEquals(-120f, trackSwipeTravel(-120f, 400f, true), 0f)
        assertEquals(400f, trackSwipeTravel(900f, 400f, true), 0f)
        val short = trackSwipeTravel(100f, 400f, false)
        val long = trackSwipeTravel(4_000f, 400f, false)
        assertTrue(short in 1f..99f)
        assertTrue(long > short && long <= 400f * 0.32f)
        assertEquals(-short, trackSwipeTravel(-100f, 400f, false), 0.001f)
        assertEquals(0f, pastSlop(6f, 8f), 0f)
        assertEquals(-4f, pastSlop(-12f, 8f), 0f)
    }

    @Test fun quietWordsReadOnEveryBackdrop() {
        val grounds = listOf(Color.White, Color.Black, Color.Yellow, Color.Blue, Color.Red, Color(0xFF808080), Color(0xFF9AA58C))
        for (ground in grounds) for ((ink, scrim) in listOf(Color.White to Color.Black, Color.Black to Color.White)) {
            for (tint in listOf(ground, ink, Color(0xFFB0A0C0))) {
                val chosen = playerInk(ground, tint, ink, scrim)
                val page = scrim.copy(alpha = chosen.veil).compositeOver(ground)
                val quiet = chosen.tint.copy(alpha = chosen.quiet).compositeOver(page)
                assertTrue("$ink on $ground with $tint", contrastOf(quiet, page) >= 4.5f)
            }
        }
    }

    @Test fun aHeaderPullClosesThePanelByDistanceOrBySpeed() {
        assertTrue(panelPullCloses(0.5f, 0f))
        assertTrue(panelPullCloses(0.12f, 3f))
        assertFalse(panelPullCloses(0.2f, 0f))
        assertFalse(panelPullCloses(0.5f, -3f))
        assertFalse(panelPullCloses(0f, 10f))
    }

    @Test fun theTitleIsOutOfSightWhileItChangesSidesAndThePanelComesLast() {
        assertEquals(1f, creditsAlpha(0f), 0f)
        assertEquals(0f, creditsAlpha(0.45f), 0.001f)
        assertEquals(0f, creditsAlpha(0.55f), 0.001f)
        assertEquals(1f, creditsAlpha(1f), 0.001f)
        assertEquals(0f, panelArrival(0.7f), 0f)
        assertEquals(1f, panelArrival(1f), 0.001f)
    }

    @Test fun theSleepTimerCountsTheMinuteUnderWay() {
        assertEquals(23, sleepMinutesLeft(23 * 60_000L, 0L))
        assertEquals(23, sleepMinutesLeft(23 * 60_000L, 30_000L))
        assertEquals(1, sleepMinutesLeft(5_000L, 0L))
        assertEquals(0, sleepMinutesLeft(5_000L, 9_000L))
    }
}
