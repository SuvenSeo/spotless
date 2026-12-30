/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Card, full-screen view, offline copy and prefetch may share one lookup. Its last owner
 * leaving must cancel the work; a disappearing card must not cancel an active listener. */
internal class LyricsReads<T>(private val scope: CoroutineScope) {
    private class Flight<T>(val answer: Deferred<T>, var waiters: Int = 0)
    private val active = mutableMapOf<String, Flight<T>>()

    suspend fun read(key: String, block: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        val flight = synchronized(active) {
            active.getOrPut(key) {
                Flight(scope.async(start = CoroutineStart.LAZY) { block() })
            }.also { it.waiters++ }
        }
        try {
            return flight.answer.await()
        } finally {
            val last = synchronized(active) {
                flight.waiters--
                if (flight.waiters == 0) active.remove(key) else null
            }
            last?.answer?.cancel()
        }
    }
}

/** Keep one speculative chain. Start a replacement through its first suspension before
 * retiring the old one, so promotion from "next" to "current" joins the existing flight. */
internal class LyricsWarmup<T>(
    private val scope: CoroutineScope,
    private val key: (T) -> String,
    private val read: suspend (T) -> Unit,
) {
    private var active: Job? = null
    private var order: Pair<String, String?>? = null

    @Synchronized fun start(current: T, next: T?) {
        val plan = key(current) to next?.let(key)
        if (active?.isActive == true && order == plan) return
        val previous = active
        order = plan
        active = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            warm(current)
            ensureActive()
            if (next != null && plan.second != plan.first) warm(next)
        }
        previous?.cancel()
    }

    private suspend fun warm(track: T) {
        try { read(track) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Opportunistic; an explicit read can try again. */ }
    }

    @Synchronized fun stop() {
        active?.cancel()
        active = null
        order = null
    }
}
