/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.extensions

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** A selected song may get one short retry for a fast, recoverable failure, not for
 * an unverified match, a completed absence, or a provider that asked us to wait. */
internal object LosslessLookupRecovery {
    private const val EARLY_MS = 3_750L
    private const val BACKOFF_MS = 350L
    private const val RETRY_MS = 2_100L

    sealed interface Result<out T> {
        data class Offered<T>(val value: T) : Result<T>
        data class Unavailable(val reason: SourceFailure) : Result<Nothing>
    }

    suspend fun <T : Any> lookUp(
        enabled: Boolean,
        nowMs: () -> Long,
        current: () -> Boolean = { true },
        onRetry: (SourceFailure) -> Unit = {},
        once: suspend (retryBudgetMs: Long?) -> Result<T>,
    ): Result<T> {
        val begun = nowMs()
        val first = once(null)
        if (!enabled || first !is Result.Unavailable || nowMs() - begun !in 0L..EARLY_MS ||
            !canRetry(first.reason) || !current()) return first
        // Stay inside the existing session backup window. Cancellation propagates through
        // the delay and the lookup. Never turn a timeout into a completed catalog miss.
        delay(BACKOFF_MS)
        if (!current() || nowMs() - begun !in 0L..(EARLY_MS + BACKOFF_MS)) return first
        onRetry(first.reason)
        return withTimeoutOrNull(RETRY_MS) { once(RETRY_MS) } ?: Result.Unavailable(SourceFailure.TIMEOUT)
    }

    private fun canRetry(reason: SourceFailure): Boolean =
        reason == SourceFailure.TEMPORARY || reason == SourceFailure.BUSY || reason == SourceFailure.STARTING
}
