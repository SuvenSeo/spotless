package com.music.spotui.extensions

import app.myspoti.extensions.AudioStream
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LosslessRoutePolicyTest {
    @Test fun noSpotifyMusicInFlacOnlyMode() {
        assertFalse(LosslessRoutePolicy.allowsSpotifyMusic(true))
        assertTrue(LosslessRoutePolicy.allowsSpotifyMusic(false))
    }

    @Test fun explicitFallbackIsSingleUseAndNeverStartsInFlacOnly() {
        val choice = LosslessRoutePolicy.ExplicitFallback()
        assertFalse(choice.claim(flacOnly = true, sameIntent = true, canPlayHere = true))
        assertFalse(choice.claim(flacOnly = false, sameIntent = false, canPlayHere = true))
        assertFalse(choice.claim(flacOnly = false, sameIntent = true, canPlayHere = false))
        assertTrue(choice.claim(flacOnly = false, sameIntent = true, canPlayHere = true))
        assertFalse(choice.claim(flacOnly = false, sameIntent = true, canPlayHere = true))
    }

    @Test fun catalogOptionalOnlyForWellDescribedRecordings() {
        assertTrue(LosslessRoutePolicy.hasRecordingMetadata("Track", "Artist", 205_000))
        assertFalse(LosslessRoutePolicy.hasRecordingMetadata("Track", "", 205_000))
        assertFalse(LosslessRoutePolicy.hasRecordingMetadata("Track", "Artist", 0))
    }

    @Test fun flacOnlyRetriesOneEarlyConnectivityFailureButNotMissesOrRateLimits() {
        assertTrue(LosslessRoutePolicy.retryEarlyLookup(true, SourceFailure.TEMPORARY, 7_000L))
        assertFalse(LosslessRoutePolicy.retryEarlyLookup(true, SourceFailure.TEMPORARY, 13_000L))
        assertFalse(LosslessRoutePolicy.retryEarlyLookup(false, SourceFailure.TEMPORARY, 7_000L))
        for (reason in listOf(SourceFailure.COOLDOWN, SourceFailure.SIGN_IN, SourceFailure.NO_MATCH, SourceFailure.NO_FLAC))
            assertFalse(LosslessRoutePolicy.retryEarlyLookup(true, reason, 200L))
    }
    @Test fun repeatedTapsDoNotRestartLookupButDifferentSongAndDeliberatePauseStillWork() {
        assertTrue(LosslessRoutePolicy.ignoresRapidLookupToggle(true, true, 226))
        assertFalse(LosslessRoutePolicy.ignoresRapidLookupToggle(true, true, 800))
        assertFalse(LosslessRoutePolicy.ignoresRapidLookupToggle(true, false, 226))
        assertFalse(LosslessRoutePolicy.ignoresRapidLookupToggle(false, true, 226))
        assertTrue(LosslessRoutePolicy.samePendingLookup(true, "a", "list", "a", "list"))
        assertFalse(LosslessRoutePolicy.samePendingLookup(true, "a", "list", "b", "list"))
        assertFalse(LosslessRoutePolicy.samePendingLookup(false, "a", "list", "a", "list"))
    }
    private fun stream(codec: String? = null, mime: String? = null, label: String? = null) =
        AudioStream("https://example.invalid/audio", emptyMap(), mime, null, codec = codec, source = label)

    @Test fun strictAcceptsStructuredFlacAndDoesNotMistakeLabelsForCodec() {
        assertTrue(LosslessRoutePolicy.accept(true, stream(codec = "FLAC", mime = "audio/mp4")))
        assertTrue(LosslessRoutePolicy.accept(true, stream(mime = "audio/x-flac; charset=utf-8")))
        assertFalse(LosslessRoutePolicy.accept(true, stream(mime = "audio/aac", label = "FLAC")))
        assertFalse(LosslessRoutePolicy.accept(true, stream(label = "FLAC")))
        assertFalse(LosslessRoutePolicy.accept(true, stream(codec = "aac", mime = "audio/flac")))
    }

    @Test fun preferenceOffKeepsPriorSourceBehavior() {
        assertTrue(LosslessRoutePolicy.accept(false, stream(codec = "aac")))
        assertTrue(LosslessRoutePolicy.accept(false, stream()))
    }

    @Test fun preferFlacTriesAllEnabledPositionsButAnExplicitSpotifyPickStillWins() {
        val ids = listOf("first", "spotify", "alternative")
        assertEquals(listOf("first", "alternative"), LosslessRoutePolicy.ordered(ids, "spotify", true, false))
        assertEquals(listOf("first"), LosslessRoutePolicy.ordered(ids, "spotify", false, false))
        assertEquals(emptyList<String>(), LosslessRoutePolicy.ordered(listOf("spotify", "alternative"), "spotify", true, true))
    }

    @Test fun anAlreadyFailedProviderDoesNotWinRetryAndAnotherFlacCanPlay() = runBlocking {
        val providers = listOf("failedFlac" to stream("flac"), "aac" to stream("aac"), "alternative" to stream("FLAC"))
        val eligible = LosslessRoutePolicy.alternatives(providers, setOf("failedFlac"))
        val chosen = HookDispatch.firstInOrderWithin(eligible, 20) { (_, result) ->
            result.takeIf { LosslessRoutePolicy.accept(true, it) }
        }
        assertEquals("alternative", chosen?.first?.first)
    }

    @Test fun unboundedProviderIsCancelledAndLossyCandidatesCannotDelayFallbackIndefinitely() = runBlocking {
        val chosen = withTimeoutOrNull(50) {
            HookDispatch.firstInOrderWithin(listOf("aac", "hung"), 10) { id ->
                if (id == "hung") awaitCancellation()
                stream("aac").takeIf { LosslessRoutePolicy.accept(true, it) }
            }
        }
        assertNull(chosen)
    }
    @Test fun failedSourcesAreNotRetriedIndefinitelyAndTheNextQueueEntryGetsAFreshBudget() {
        val recovering = LosslessRoutePolicy.Recovery()
        assertTrue(recovering.failed("first"))
        assertTrue(recovering.failed("second"))
        assertFalse(recovering.failed("third"))
        assertEquals(setOf("first", "second", "third"), recovering.excluded())
        recovering.reset()
        assertEquals(emptySet<String>(), recovering.excluded())
        assertTrue(recovering.failed(null))
    }

    @Test fun canonicalSourceAlwaysNeedsFlacButOtherSourcesKeepTheirDefaultPolicy() {
        assertTrue(LosslessRoutePolicy.requiresFlac(false, "audio.lossless.flac"))
        assertFalse(LosslessRoutePolicy.requiresFlac(false, "fixture.other"))
        assertTrue(LosslessRoutePolicy.requiresFlac(true, "fixture.other"))
    }
    @Test fun aConnectionDropAllowsOneFreshAskButRefusalsAndRepeatFailuresDoNot() {
        val recovering = LosslessRoutePolicy.Recovery()
        assertTrue(recovering.failed("soleFlac", transientConnection = true))
        assertEquals(emptySet<String>(), recovering.excluded())
        assertTrue(recovering.failed("soleFlac", transientConnection = true))
        assertEquals(setOf("soleFlac"), recovering.excluded())
        assertFalse(recovering.failed("other", transientConnection = true))

        recovering.reset()
        assertTrue(recovering.failed("refused"))
        assertEquals(setOf("refused"), recovering.excluded())
        assertTrue(LosslessRoutePolicy.RECOVERY_TIMEOUT_MS >= app.myspoti.extensions.HookBudgets.AUDIO)
    }

}
