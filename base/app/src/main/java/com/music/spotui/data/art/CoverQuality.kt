/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.art

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull

internal data class CoverCandidate(val url: String, val shortEdge: Int, val preference: Int)

/** Beat the native Spotify cover rather than trusting a CDN URL or a stretched thumbnail. */
internal fun bestCover(candidates: List<CoverCandidate>): CoverCandidate? = candidates.asSequence()
    .filter { it.shortEdge >= 800 }
    .minWithOrNull(compareByDescending<CoverCandidate> { it.shortEdge.coerceAtMost(2048) }.thenBy { it.preference })

/** Minimum dimension of ordinary PNG or JPEG data, to reject banners and tiny images. */
internal fun coverShortEdge(bytes: ByteArray): Int? {
    fun octet(i: Int) = bytes[i].toInt() and 255
    fun word(i: Int) = (octet(i) shl 8) or octet(i + 1)
    fun int(i: Int) = (word(i) shl 16) or word(i + 2)
    if (bytes.size >= 24 && word(0) == 0x8950 && word(2) == 0x4e47 &&
        int(4) == 0x0d0a1a0a && int(8) == 13 && int(12) == 0x49484452
    ) return minOf(int(16), int(20)).takeIf { it > 0 }
    if (bytes.size < 4 || word(0) != 0xffd8) return null
    var p = 2
    while (p + 3 < bytes.size && octet(p) == 0xff) {
        while (p < bytes.size && octet(p) == 0xff) p++
        if (p + 2 >= bytes.size) break
        val marker = octet(p++)
        if (marker == 0xda || marker == 0xd9 || marker == 0) break
        if (marker == 0x01 || marker in 0xd0..0xd7) continue
        val length = word(p)
        if (length < 2 || p + length > bytes.size) break
        if (marker in 0xc0..0xcf && marker !in setOf(0xc4, 0xc8, 0xcc) && length >= 8) {
            return minOf(word(p + 3), word(p + 5)).takeIf { it > 0 }
        }
        p += length
    }
    return null
}

/** Compare every completed lane within one shared deadline. A failed source cannot erase a good result. */
internal suspend fun compareCoverSources(
    budgetMs: Long,
    dispatcher: CoroutineDispatcher,
    sources: List<suspend () -> CoverCandidate?>,
): CoverCandidate? = supervisorScope {
    val results = Channel<CoverCandidate?>(sources.size)
    val jobs = sources.map { source ->
        launch(dispatcher) {
            val candidate = try {
                source()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            results.send(candidate)
        }
    }
    val found = mutableListOf<CoverCandidate>()
    try {
        withTimeoutOrNull(budgetMs) { repeat(sources.size) { results.receive()?.let(found::add) } }
    } finally {
        jobs.forEach { it.cancel() }
    }
    bestCover(found)
}


/** A response is delivered once by the transport. Cancel the underlying socket, not just
 * its waiter, so supervisorScope can leave promptly even while the peer drips bytes. */
internal suspend fun awaitCoverBytes(
    cancel: () -> Unit,
    enqueue: ((ByteArray?) -> Unit) -> Unit,
): ByteArray? = suspendCancellableCoroutine { waiter ->
    waiter.invokeOnCancellation { cancel() }
    if (waiter.isActive) enqueue { answer -> if (waiter.isActive) waiter.resume(answer) }
}
