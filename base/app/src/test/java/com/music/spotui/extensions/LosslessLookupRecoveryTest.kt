/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.extensions

import com.music.spotui.di.LosslessFallbackSession
import com.music.spotui.extensions.LosslessLookupRecovery.Result.Offered
import com.music.spotui.extensions.LosslessLookupRecovery.Result.Unavailable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LosslessLookupRecoveryTest {
    @Test fun fastConnectionBusyAndStartupFailuresCanRecoverTheSameSelection() = runTest {
        for (reason in listOf(SourceFailure.TEMPORARY, SourceFailure.BUSY, SourceFailure.STARTING)) {
            val budgets = mutableListOf<Long?>()
            val note = mutableListOf<SourceFailure>()
            val from = currentTime
            val played = LosslessLookupRecovery.lookUp(true, { currentTime }, onRetry = note::add) { budget ->
                budgets += budget
                if (budget == null) {
                    delay(120)
                    Unavailable(reason)
                } else Offered("same recording")
            }
            assertEquals(listOf(null, 2_100L), budgets)
            assertEquals(listOf(reason), note)
            assertEquals(Offered("same recording"), played)
            assertEquals(470L, currentTime - from)
        }
    }

    @Test fun noRepeatOnCompletedMissUnverifiedRefusalOrRateLimit() = runTest {
        val retryable = setOf(SourceFailure.TEMPORARY, SourceFailure.BUSY, SourceFailure.STARTING)
        for (reason in SourceFailure.entries.filterNot { it in retryable }) {
            var calls = 0
            val result = LosslessLookupRecovery.lookUp<String>(true, { currentTime }) {
                calls++
                Unavailable(reason)
            }
            assertEquals(reason.name, 1, calls)
            assertEquals(Unavailable(reason), result)
        }
    }

    @Test fun disabledStaleAndSlowLookupsDoNotRetry() = runTest {
        suspend fun assertSingle(enabled: Boolean, latest: Boolean, ms: Long) {
            var calls = 0
            val result = LosslessLookupRecovery.lookUp<String>(enabled, { currentTime }, current = { latest }) {
                calls++
                delay(ms)
                Unavailable(SourceFailure.TEMPORARY)
            }
            assertEquals(1, calls)
            assertEquals(Unavailable(SourceFailure.TEMPORARY), result)
        }
        assertSingle(false, true, 30)
        assertSingle(true, false, 30)
        assertSingle(true, true, 3_751)
    }

    @Test fun leavingSelectionWhileWaitingDoesNotMakeNewRequest() = runTest {
        var requests = 0
        var latest = true
        val job = launch {
            LosslessLookupRecovery.lookUp<String>(true, { currentTime }, current = { latest }) {
                requests++
                Unavailable(SourceFailure.TEMPORARY)
            }
        }
        runCurrent()
        advanceTimeBy(150)
        latest = false
        job.join()
        assertEquals(1, requests)
    }

    @Test fun stalledRetryEndsBeforeSpotifyBackupDeadlineAndNeverConfirmsAbsence() = runTest {
        val calls = mutableListOf<Long?>()
        var cancelled = false
        val result = LosslessLookupRecovery.lookUp<String>(true, { currentTime }) { budget ->
            calls += budget
            if (budget == null) {
                delay(3_750)
                Unavailable(SourceFailure.TEMPORARY)
            } else try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
        assertTrue(cancelled)
        assertEquals(listOf(null, 2_100L), calls)
        assertEquals(6_200L, currentTime)
        assertTrue(currentTime < LosslessFallbackSession.START_BUDGET_MS)
        assertEquals(Unavailable(SourceFailure.TIMEOUT), result)
        assertFalse((result as Unavailable).reason.confirmsFlacUnavailable)
    }

    @Test fun explicitPauseCancelsTheRetryInsteadOfResolvingLate() = runTest {
        var resumed = false
        var calls = 0
        val job = launch {
            LosslessLookupRecovery.lookUp(true, { currentTime }) { budget ->
                calls++
                if (budget == null) Unavailable(SourceFailure.TEMPORARY)
                else { delay(1_700); Offered("too late") }
            }
            resumed = true
        }
        advanceTimeBy(500)
        job.cancel()
        job.join()
        assertEquals(2, calls)
        assertFalse(resumed)
    }

    @Test fun completedSecondLookupCanProveAbsenceButDoesNotRecurseAgain() = runTest {
        for (end in listOf(SourceFailure.NO_FLAC, SourceFailure.UNVERIFIED, SourceFailure.TEMPORARY)) {
            var calls = 0
            val result = LosslessLookupRecovery.lookUp<String>(true, { currentTime }) { budget ->
                calls++
                Unavailable(if (budget == null) SourceFailure.TEMPORARY else end)
            }
            assertEquals(2, calls)
            assertEquals(Unavailable(end), result)
        }
    }
}
