package com.music.spotui.di

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlaybackDecisionTest {
    private val decision = PlaybackDecision()
    private val actions = mutableListOf<String>()
    private var session = 3
    private var intent = 17
    private var flacOnly = false
    private var connected = true
    private val consent = LosslessFallbackSession()

    private fun choice(): PlaybackDecision.Choice {
        val owner = session
        val occurrence = intent
        return PlaybackDecision.Choice(
            "Source unavailable", isCurrent = { session == owner && intent == occurrence },
            retry = { actions += "retry" }, next = { actions += "next" },
            mayUseSpotify = { !flacOnly && connected && !consent.granted },
            useSpotify = { consent.grant(); actions += "spotify" },
        )
    }

    @Test fun choiceHasNoForegroundOrTimeDependency() {
        val first = choice()
        decision.offer(first)
        assertSame(first, decision.current)
        assertEquals(false, consent.granted)
        assertEquals(emptyList<String>(), actions)
        decision.take(first, PlaybackDecision.Action.SPOTIFY)?.invoke()
        assertEquals(true, consent.granted)
        assertNull(decision.current)
        assertNull(decision.take(first, PlaybackDecision.Action.SPOTIFY))
        assertEquals(listOf("spotify"), actions)
    }

    @Test fun changingAccountOrSelectingTheSameRecordingAgainDoesNotKeepOldChoice() {
        val first = choice()
        decision.offer(first)
        intent++
        val second = choice()
        decision.offer(second)
        assertNull(decision.take(first, PlaybackDecision.Action.SPOTIFY))
        session++
        assertNull(decision.take(second, PlaybackDecision.Action.SPOTIFY))
        assertNull(decision.current)
        assertEquals(false, consent.granted)
    }

    @Test fun retryAndNextDoNotGrantConsent() {
        val first = choice()
        decision.offer(first)
        decision.take(first, PlaybackDecision.Action.RETRY)?.invoke()
        val second = choice()
        decision.offer(second)
        decision.take(second, PlaybackDecision.Action.NEXT)?.invoke()
        assertEquals(listOf("retry", "next"), actions)
        assertEquals(false, consent.granted)
    }

    @Test fun unsupportedSpotifyActionCannotBeGrantedEvenIfClickWasAlreadyQueued() {
        val first = choice()
        decision.offer(first)
        assertEquals(true, first.allowsSpotify)
        flacOnly = true
        assertEquals(false, first.allowsSpotify)
        assertNull(decision.take(first, PlaybackDecision.Action.SPOTIFY))
        assertSame(first, decision.current)
        flacOnly = false
        connected = false
        assertNull(decision.take(first, PlaybackDecision.Action.SPOTIFY))
        assertEquals(false, consent.granted)
        assertNotNull(decision.take(first, PlaybackDecision.Action.RETRY))
    }
}
