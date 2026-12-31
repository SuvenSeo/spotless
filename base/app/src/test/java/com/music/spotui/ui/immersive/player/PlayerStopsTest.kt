/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The player's three stops: the whole screen, half of it over the queue, and the mini player. */
class PlayerStopsTest {
    private val travels = listOf(560f, 860f, 1980f, 3400f)
    private fun stop(from: PlayerStop, place: Float, speed: Float, travel: Float) =
        playerStopFor(from, place * travel, speed * travel, travel, 0.5f * travel)

    @Test fun aSlowReleaseGoesToTheNearestStopFromAnywhere() {
        for (travel in travels) for (from in PlayerStop.entries) {
            assertEquals(PlayerStop.FULL, stop(from, 0.18f, 0f, travel))
            assertEquals(PlayerStop.HALF, stop(from, 0.42f, 0f, travel))
            assertEquals(PlayerStop.HALF, stop(from, 0.62f, 0f, travel))
            assertEquals(PlayerStop.MINI, stop(from, 0.86f, 0f, travel))
        }
    }

    @Test fun aFlickGoesAllTheWayInItsDirection() {
        for (travel in travels) for (from in PlayerStop.entries) {
            assertEquals(PlayerStop.FULL, stop(from, 0.44f, -1.2f, travel))
            assertEquals(PlayerStop.MINI, stop(from, 0.56f, 1.2f, travel))
        }
    }

    @Test fun aSlipOfTheFingerChangesNothing() {
        for (travel in travels) {
            assertEquals(PlayerStop.FULL, stop(PlayerStop.FULL, 0.02f, 8f, travel))
            assertEquals(PlayerStop.HALF, stop(PlayerStop.HALF, 0.52f, -8f, travel))
            assertEquals(PlayerStop.MINI, stop(PlayerStop.MINI, 0.98f, -8f, travel))
        }
    }

    @Test fun nothingIsDecidedFromBrokenNumbersOrWithoutAStop() {
        assertEquals(PlayerStop.HALF, playerStopFor(PlayerStop.HALF, Float.NaN, 0f, 900f, 400f))
        assertEquals(PlayerStop.FULL, playerStopFor(PlayerStop.FULL, 500f, Float.NaN, 900f, 400f))
        assertEquals(PlayerStop.FULL, playerStopFor(PlayerStop.FULL, 500f, 0f, 900f, 0f))
        assertEquals(PlayerStop.FULL, playerStopFor(PlayerStop.FULL, 500f, 0f, 300f, 400f))
    }

    @Test fun thereIsAHalfStopOnlyWithRoomAboveTheMini() {
        val top = playerHalfTop(2000f, 1700f)
        assertTrue(top in 700f..1000f)
        assertEquals(0f, playerHalfTop(2000f, 900f), 0f)
        assertEquals(0f, playerHalfTop(0f, 0f), 0f)
        assertEquals(0f, playerHalfTop(Float.NaN, 1700f), 0f)
    }

    @Test fun theCardIsWholeAtItsStopAndGoneAtBothEndsWithoutAJump() {
        for (stop in listOf(0.40f, 0.50f, 0.60f)) {
            assertEquals(1f, halfCardShare(stop, stop), 0f)
            assertEquals(1f, halfFrameShare(stop, stop), 0f)
            assertEquals(1f, halfScrimShare(stop, stop), 0f)
            for (end in listOf(0f, 1f)) {
                assertEquals(0f, halfCardShare(end, stop), 0f)
                assertEquals(0f, halfScrimShare(end, stop), 0f)
            }
            assertEquals("The edge stays open on the way up", 1f, halfFrameShare(1f, stop), 0f)
            val way = (0..1000).map { halfCardShare(it / 1000f, stop) }
            assertTrue(way.zipWithNext().all { (a, b) -> kotlin.math.abs(a - b) < 0.02f })
        }
        assertEquals("No stop, no card", 0f, halfCardShare(1f, 1f), 0f)
    }
}
