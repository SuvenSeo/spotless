/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

import com.music.spotui.ui.screens.WelcomeRevealNanos
import com.music.spotui.ui.screens.welcomeArrival
import com.music.spotui.ui.screens.welcomeGlintPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrivalPolicyTest {
    @Test fun aColdFeedRevealsOnceAndARefreshNeverRearmsIt() {
        val waiting = feedArrival(null, loading = true, ready = false)
        assertEquals(FeedArrival.WAIT, waiting)
        assertEquals(waiting, feedArrival(waiting, loading = true, ready = false))
        assertEquals(FeedArrival.REVEAL, feedArrival(waiting, loading = false, ready = true))
        for (loading in listOf(true, false)) for (ready in listOf(true, false)) {
            assertEquals(FeedArrival.SETTLED, feedArrival(FeedArrival.SETTLED, loading, ready))
        }
    }

    @Test fun cachedFeedsErrorsAndEditionsNeverGetAnExtraLift() {
        assertEquals(FeedArrival.SETTLED, feedArrival(null, loading = false, ready = true))
        assertEquals(FeedArrival.SETTLED, feedArrival(null, loading = true, ready = true))
        val empty = feedArrival(FeedArrival.WAIT, loading = false, ready = false)
        assertEquals(FeedArrival.SETTLED, empty)
        assertEquals(FeedArrival.SETTLED, feedArrival(empty, loading = false, ready = true))
    }

    @Test fun policyAndNetworkLossAreDifferentMessages() {
        assertEquals(ConnectionCue.NONE, connectionCue(networkUp = true, offlineMode = false, restricted = false))
        assertEquals(ConnectionCue.LOST, connectionCue(networkUp = false, offlineMode = false, restricted = false))
        assertEquals(ConnectionCue.DATA_SAVER, connectionCue(networkUp = true, offlineMode = false, restricted = true))
        assertEquals(ConnectionCue.OFFLINE_MODE, connectionCue(networkUp = true, offlineMode = true, restricted = true))
        assertEquals(ConnectionCue.OFFLINE_MODE, connectionCue(networkUp = false, offlineMode = true, restricted = true))
    }

    @Test fun noConnectionSuccessOnStartupHandoffsOrPolicyChanges() {
        for (last in ConnectionCue.entries) for (next in ConnectionCue.entries) for (shown in listOf(true, false)) {
            assertEquals(last == ConnectionCue.LOST && shown && next == ConnectionCue.NONE, showNetworkReturn(last, shown, next))
        }
    }

    @Test fun oneRevealAndOneGlintEvenAfterSeveralMarqueeCycles() {
        var previous = 0f
        for (ms in 0L..1_000L) {
            val p = welcomeArrival(ms * 1_000_000L)
            assertTrue(p in previous..1f)
            previous = p
        }
        assertEquals(0f, welcomeArrival(0), 0f)
        assertEquals(1f, welcomeArrival(WelcomeRevealNanos), 0f)
        assertTrue(welcomeGlintPosition(0) < 0f)
        assertTrue(welcomeGlintPosition(1_000_000_000L) in 0f..1f)
        for (time in listOf(5L, 40L, 100L, 3_600L)) {
            assertEquals(1f, welcomeArrival(time * 1_000_000_000L), 0f)
            assertTrue(welcomeGlintPosition(time * 1_000_000_000L) > 1f)
        }
    }
}
