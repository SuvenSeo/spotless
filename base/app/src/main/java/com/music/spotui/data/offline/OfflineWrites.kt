/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.offline

import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred

/**
 * Single writer for *complete, immutable* snapshots of one file. Never cancel an in-progress
 * atomic replacement. If edits arrive while it is writing, only the latest still queued snapshot
 * is needed. A worker can await durable admission without making the caller wait on fsync.
 */
internal class OfflineWrites(name: String) {
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, name).apply { isDaemon = true } }
    private class Draft(var write: () -> Unit) { val done = CompletableDeferred<Unit>() }
    private var queued: Draft? = null
    private var latest: CompletableDeferred<Unit>? = null

    @Synchronized fun save(write: () -> Unit) {
        queued?.let { it.write = write; return }
        val next = Draft(write)
        queued = next
        latest = next.done
        writer.execute {
            synchronized(this) { queued = null }
            try { next.write() } finally { next.done.complete(Unit) }
        }
    }

    suspend fun awaitSaved() { synchronized(this) { latest }?.await() }

    /** Only for blocking readers on IO, e.g. before a folder swap. */
    fun drain() {
        val barrier = synchronized(this) { writer.submit {} }
        barrier.get()
    }
}

/** Preserve the old "<id>." prefix rule, including dotted ids, without one folder scan per id. */
internal fun downloadedFileIds(names: Collection<String>): Set<String> = buildSet {
    for (name in names) {
        var dot = name.indexOf('.')
        while (dot >= 0) {
            add(name.substring(0, dot))
            dot = name.indexOf('.', dot + 1)
        }
    }
}

/** Key by a persistent map's immutable snapshot. A hash collision must not pick the wrong song. */
internal class LocalDownloadIndex<T : Any>(private val idOf: (String) -> Long) {
    private class Index<T>(val source: Map<String, T>, val ids: Map<Long, T?>)
    @Volatile private var cached: Index<T>? = null

    fun find(snapshot: Map<String, T>, id: Long): T? {
        cached?.let { if (it.source === snapshot) return it.ids[id] }
        val index = HashMap<Long, T?>(snapshot.size)
        for ((trackId, track) in snapshot) {
            val key = idOf(trackId)
            index[key] = if (index.containsKey(key)) null else track
        }
        cached = Index(snapshot, index)
        return index[id]
    }

    fun clear() { cached = null }
}
