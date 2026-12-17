/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import com.music.spotui.di.PlaybackDecision.Action
import org.junit.Assert.*
import org.junit.Test

class TimedPlaybackDecisionTest {
    private var now = 50_000L
    private var occurrence = 1
    private var flacOnly = false
    private var ready = true
    private var routeHere = true
    private val calls = mutableListOf<String>()
    private val session = LosslessFallbackSession()
    private val timer = PlaybackDecision { now }

    private fun choice(offersSpotify: Boolean = true): PlaybackDecision.Choice {
        val requested = occurrence
        return PlaybackDecision.Choice(
            "Lossless unavailable",
            isCurrent = { occurrence == requested },
            retry = { calls.add("retry") },
            next = { calls.add("next") },
            mayUseSpotify = { !flacOnly && routeHere && !session.granted },
            useSpotify = if (offersSpotify) ({ session.grant(); calls.add("manual"); Unit }) else null,
            automaticReady = { ready },
            useSpotifyAutomatically = if (offersSpotify) ({ session.grant(); calls.add("auto"); Unit }) else null,
            stayPaused = { occurrence++; calls.add("paused") },
        )
    }

    @Test fun exactTenSecondBoundaryContinuesTheCurrentSessionOnlyOnce() {
        val choice = choice()
        timer.offer(choice)
        assertEquals(10_000L, timer.remainingAutomaticMs())
        now += 9_999
        assertNull(timer.tick(choice))
        assertEquals(1L, timer.remainingAutomaticMs())
        assertFalse(session.granted)
        now += 1
        timer.tick(choice)?.invoke()
        assertEquals(listOf("auto"), calls)
        assertNull(timer.current)
        assertTrue(session.allows(preferFlac = true, flacOnly = false, canPlayHere = true))
        assertFalse(session.allows(preferFlac = true, flacOnly = true, canPlayHere = true))
        assertFalse(LosslessFallbackSession().granted)
        assertNull(timer.take(choice, Action.SPOTIFY))
        assertNull(timer.tick(choice))
    }

    @Test fun manualAcceptAtDeadlineBeforeTickWinsAndCannotBeFollowedByAuto() {
        val choice = choice()
        timer.offer(choice)
        now += 10_000
        timer.take(choice, Action.SPOTIFY)?.invoke()
        assertNull(timer.tick(choice))
        assertEquals(listOf("manual"), calls)
    }

    @Test fun skipRetryOrExplicitDeclineEachCancelThePendingStart() {
        for ((action, want) in listOf(Action.RETRY to "retry", Action.NEXT to "next", Action.STAY_PAUSED to "paused")) {
            val choice = choice()
            timer.offer(choice)
            now += 9_999
            timer.take(choice, action)?.invoke()
            now += 1
            assertNull(timer.tick(choice))
            assertFalse(session.granted)
            assertEquals(want, calls.last())
        }
    }

    @Test fun sourceModeOrConnectionLossAtExpiryNeverStartsAndDoesNotRearm() {
        for (drop in listOf({ ready = false }, { flacOnly = true }, { routeHere = false })) {
            val choice = choice()
            timer.offer(choice)
            now += 10_000
            drop()
            assertNull(timer.tick(choice))
            assertNull(timer.remainingAutomaticMs())
            assertSame(choice, timer.current)
            ready = true; flacOnly = false; routeHere = true
            timer.offer(choice) // recreate the view, not the playback process
            now += 11_000
            assertNull(timer.tick(choice))
            assertFalse(session.granted)
            assertNotNull(timer.take(choice, Action.RETRY))
        }
        assertTrue(calls.isEmpty())
    }

    @Test fun disabledBackupNoNetworkOrNoSourceAtOfferNeverArms() {
        val noSource = choice(offersSpotify = false)
        timer.offer(noSource)
        assertNull(timer.remainingAutomaticMs())
        assertNull(timer.take(noSource, Action.SPOTIFY))

        flacOnly = true
        val strict = choice()
        timer.offer(strict)
        assertNull(timer.remainingAutomaticMs())
        assertNull(timer.take(strict, Action.SPOTIFY))

        flacOnly = false; ready = false
        val offline = choice()
        timer.offer(offline)
        assertNull(timer.remainingAutomaticMs())
        now += 20_000
        ready = true
        assertNull(timer.tick(offline))
        assertTrue(calls.isEmpty())
    }

    @Test fun replacedOccurrenceOrFreshProcessCannotReceiveTheOldTimer() {
        val first = choice()
        timer.offer(first)
        now += 7_000
        occurrence++
        val next = choice()
        timer.offer(next)
        now += 3_000
        assertNull(timer.tick(first))
        assertNull(timer.tick(next))
        assertNull(PlaybackDecision { now }.tick(first)) // no persisted command/deadline
        assertTrue(calls.isEmpty())
        occurrence++
        now += 7_000
        assertNull(timer.tick(next))
        assertNull(timer.current)
    }
}
