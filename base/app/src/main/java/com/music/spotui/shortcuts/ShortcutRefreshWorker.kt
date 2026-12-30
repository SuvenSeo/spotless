/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.shortcuts

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** Resolve state when the request is processed, not when it was submitted. */
internal class ShortcutRefreshWorker<C, S : Any>(
    scope: CoroutineScope,
    snapshot: (C) -> S,
    publish: suspend (C, S) -> Boolean,
    onFailure: (Exception) -> Unit,
) {
    private val requests = Channel<C>(Channel.CONFLATED)

    init {
        scope.launch {
            var published: S? = null
            for (request in requests) {
                try {
                    val current = snapshot(request)
                    // A rate limit, a locked profile or another failure must remain retryable.
                    if (current != published && publish(request, current)) published = current
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    onFailure(failure)
                }
            }
        }
    }

    fun request(context: C) {
        requests.trySend(context)
    }
}
