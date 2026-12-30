/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LyricsReadsTest {
    @Test fun skipCancelsObsoleteProviderAndNeverStartsItsNextTrack() = runTest {
        val reads = LyricsReads<String>(backgroundScope)
        val started = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        val warmer = LyricsWarmup<String>(backgroundScope, { it }) { song ->
            reads.read(song) {
                started += song
                if (song == "a") try { awaitCancellation() } finally { cancelled += song }
                song
            }
        }
        warmer.start("a", "old-next")
        runCurrent()
        warmer.start("b", "new-next")
        runCurrent()
        assertEquals(listOf("a", "b", "new-next"), started)
        assertEquals(listOf("a"), cancelled)
    }

    @Test fun aCancelledCardDoesNotInterruptAnOfflineOrVisibleOwner() = runTest {
        val reads = LyricsReads<String>(backgroundScope)
        val gate = CompletableDeferred<String>()
        var calls = 0
        val one = async { reads.read("a") { calls++; gate.await() } }
        val two = async { reads.read("a") { calls++; gate.await() } }
        runCurrent()
        one.cancelAndJoin()
        gate.complete("ready")
        assertEquals("ready", two.await())
        assertEquals(1, calls)
        assertEquals("retry", reads.read("a") { "retry" })
    }

    @Test fun nextPromotedToCurrentKeepsItsSingleLookup() = runTest {
        val reads = LyricsReads<String>(backgroundScope)
        val started = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val warmer = LyricsWarmup<String>(backgroundScope, { it }) { song ->
            reads.read(song) {
                started += song
                if (song == "b") gate.await()
                song
            }
        }
        warmer.start("a", "b")
        runCurrent()
        warmer.start("b", "c")
        warmer.start("b", "c")
        runCurrent()
        assertEquals(listOf("a", "b"), started)
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("a", "b", "c"), started)
    }
}
