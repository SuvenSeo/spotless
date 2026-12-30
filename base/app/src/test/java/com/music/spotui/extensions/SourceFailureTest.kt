package com.music.spotui.extensions

import app.myspoti.extensions.Outcome
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceFailureTest {
    @Test fun typedFailuresDoNotBecomeNoMatch() {
        assertEquals(SourceFailure.TIMEOUT, SourceFailure.from(Outcome.Network("Timeout: budget elapsed")))
        assertEquals(SourceFailure.UNVERIFIED, SourceFailure.from(Outcome.Network("Unverified: no result")))
        assertEquals(SourceFailure.COOLDOWN, SourceFailure.from(Outcome.RateLimited()))
        assertEquals(SourceFailure.COOLDOWN, SourceFailure.from(Outcome.ServerDown()))
        assertEquals(SourceFailure.BUSY, SourceFailure.from(Outcome.Skipped("busy: another speculative call")))
        assertEquals(SourceFailure.UNVERIFIED, SourceFailure.from(Outcome.Skipped("source returned no explicit availability result")))
        assertEquals(SourceFailure.INACTIVE, SourceFailure.from(Outcome.Skipped("inactive: not ready")))
        assertEquals(SourceFailure.NO_FLAC, SourceFailure.from(Outcome.QualityUnavailable(listOf("AAC"))))
        assertEquals(SourceFailure.NO_MATCH, SourceFailure.from(Outcome.NotFound))
    }

    @Test fun transientSourceFailureKeepsTrackEligibleForFutureLookup() {
        assertEquals(SourceFailure.TIMEOUT, SourceFailure.aggregate(listOf(SourceFailure.NO_MATCH, SourceFailure.TIMEOUT)))
        assertEquals(SourceFailure.UNVERIFIED, SourceFailure.aggregate(listOf(SourceFailure.NO_MATCH, SourceFailure.UNVERIFIED)))
        assertEquals(SourceFailure.NO_FLAC, SourceFailure.aggregate(listOf(SourceFailure.NO_MATCH, SourceFailure.NO_FLAC)))
        assertEquals(SourceFailure.NO_MATCH, SourceFailure.aggregate(listOf(SourceFailure.NO_MATCH, SourceFailure.NO_MATCH)))
        assertEquals(SourceFailure.INACTIVE, SourceFailure.aggregate(emptyList()))
    }
    @org.junit.Test fun onlyVerifiedNegativeAllowsAutomaticSpotifyFallback() {
        for (failure in SourceFailure.entries) {
            org.junit.Assert.assertEquals(failure.name, failure in setOf(SourceFailure.NO_MATCH, SourceFailure.NO_FLAC), failure.confirmsFlacUnavailable)
        }
        org.junit.Assert.assertFalse(SourceFailure.aggregate(listOf(SourceFailure.NO_MATCH, SourceFailure.TIMEOUT)).confirmsFlacUnavailable)
        org.junit.Assert.assertFalse(SourceFailure.aggregate(listOf(SourceFailure.NO_FLAC, SourceFailure.SIGN_IN)).confirmsFlacUnavailable)
        org.junit.Assert.assertTrue(SourceFailure.aggregate(listOf(SourceFailure.NO_MATCH, SourceFailure.NO_FLAC)).confirmsFlacUnavailable)
    }
}
