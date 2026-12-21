/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.shortcuts

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortcutRefreshWorkerTest {
    @Test fun busyWorkerReadsOnlyTheNewestPendingRequest() = runBlocking {
        withTimeout(3_000) {
            val writes = Channel<String>(Channel.UNLIMITED)
            val unblock = CompletableDeferred<Unit>()
            val worker = ShortcutRefreshWorker(this, { it: String -> it }, { _, value ->
                writes.send(value)
                if (value == "first") unblock.await()
                true
            }, { throw it })
            worker.request("first")
            assertEquals("first", writes.receive())
            worker.request("old")
            worker.request("current")
            unblock.complete(Unit)
            assertEquals("current", writes.receive())
            coroutineContext.cancelChildren()
        }
    }

    @Test fun identicalSuccessfulStateIsSkippedButRateLimitingCanRetry() = runBlocking {
        withTimeout(3_000) {
            val reads = Channel<String>(Channel.UNLIMITED)
            var attempt = 0
            val worker = ShortcutRefreshWorker(this, { value: String -> reads.trySend(value); value }, { _, _ ->
                ++attempt > 1
            }, { throw it })
            repeat(3) {
                worker.request("same")
                assertEquals("same", reads.receive())
            }
            assertEquals(2, attempt)
            coroutineContext.cancelChildren()
        }
    }

    @Test fun aFailedPublicationDoesNotKillTheWorker() = runBlocking {
        withTimeout(3_000) {
            val errors = Channel<String>(Channel.UNLIMITED)
            val writes = Channel<String>(Channel.UNLIMITED)
            var attempt = 0
            val worker = ShortcutRefreshWorker(this, { it: String -> it }, { _, value ->
                if (++attempt == 1) error("temporarily unavailable")
                writes.send(value)
                true
            }, { errors.trySend(it.message.orEmpty()) })
            worker.request("same")
            assertEquals("temporarily unavailable", errors.receive())
            worker.request("same")
            assertEquals("same", writes.receive())
            coroutineContext.cancelChildren()
        }
    }
}
