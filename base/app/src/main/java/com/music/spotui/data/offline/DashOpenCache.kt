/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.offline

import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException

/** A cold DASH open builds a virtual file and probes all of its segments. Share that expensive
 * index across overlapping warm/player/analysis requests, never across different request contexts.
 * No lock is held during network I/O. A cancelled waiter leaves the owner's job untouched.
 * All entries stay in memory. Failed, interrupted and expired opens can be retried. */
internal class DashOpenCache<T : Any>(
    private val limit: Int,
    private val ttlMs: Long,
    private val now: () -> Long,
) {
    private class Key(val manifest: String, val headers: Map<String, String>, val agent: String) {
        override fun equals(other: Any?) = other is Key &&
            manifest == other.manifest && agent == other.agent && headers == other.headers
        override fun hashCode() = (31 * manifest.hashCode() + headers.hashCode()) * 31 + agent.hashCode()
    }

    private data class Entry<T>(val value: T, val at: Long)
    private val cache = LinkedHashMap<Key, Entry<T>>(16, .75f, true)
    private val pending = HashMap<Key, CompletableFuture<T>>()
    private val lock = Any()

    private class OwnerInterrupted(cause: Throwable) : InterruptedIOException("DASH preparation interrupted") {
        init { initCause(cause) }
    }

    fun open(manifest: String, headers: Map<String, String>, agent: String, build: (Map<String, String>) -> T): T {
        val key = Key(manifest, headers.toMap(), agent)
        return joinOrBuild(key, allowHandoff = true, build = build)
    }

    private fun joinOrBuild(key: Key, allowHandoff: Boolean, build: (Map<String, String>) -> T): T {
        var owner = false
        val flight = synchronized(lock) {
            cache[key]?.let {
                if (now() - it.at in 0L until ttlMs) return it.value
                cache.remove(key)
            }
            pending.getOrPut(key) { owner = true; CompletableFuture() }
        }
        if (!owner) return try {
            flight.get()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("DASH open interrupted").apply { initCause(e) }
        } catch (e: ExecutionException) {
            // A prefetch owner can disappear while the foreground playback loader still wants
            // the same recording. A surviving follower gets one shared handoff, not the failed
            // prefetch's interrupt. Genuine network errors (including socket timeout) are not retried.
            val cause = e.cause ?: IOException(e)
            if (cause is OwnerInterrupted && allowHandoff && !Thread.currentThread().isInterrupted)
                joinOrBuild(key, allowHandoff = false, build = build)
            else throw cause
        }

        return try {
            val value = build(key.headers)
            synchronized(lock) {
                cache[key] = Entry(value, now())
                while (cache.size > limit) cache.remove(cache.keys.first())
                pending.remove(key)
            }
            flight.complete(value)
            value
        } catch (t: Throwable) {
            val cause = if (t is InterruptedException ||
                (t is IOException && Thread.currentThread().isInterrupted)) {
                Thread.currentThread().interrupt()
                OwnerInterrupted(t)
            } else t
            synchronized(lock) { pending.remove(key) }
            flight.completeExceptionally(cause)
            throw cause
        }
    }
}
