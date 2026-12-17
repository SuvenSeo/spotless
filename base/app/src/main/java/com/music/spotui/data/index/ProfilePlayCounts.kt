/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.index

/**
 * An ephemeral projection of the history journal. No independent copies survive account removal.
 * Used only by the index FIFO; pending plays can arrive before collection metadata.
 */
internal class ProfilePlayCounts {
    private data class Played(val count: Int, val newest: Long)
    private var generation: Long? = null
    private val rows = HashMap<String, Played>()

    private fun select(token: Long) {
        if (generation == token) return
        generation = token
        rows.clear()
    }

    fun record(token: Long, uri: String, time: Long) {
        select(token)
        val previous = rows[uri]
        rows[uri] = Played((previous?.count ?: 0) + 1, maxOf(previous?.newest ?: 0, time))
    }

    fun hydrate(token: Long, history: Map<String, Pair<Int, Long>>) {
        select(token)
        rows.clear()
        for ((uri, statistic) in history) rows[uri] = Played(statistic.first, statistic.second)
    }

    fun row(token: Long, item: IndexedItem): IndexedItem {
        select(token)
        val value = rows[item.uri]
        val count = value?.count ?: 0
        val newest = value?.newest ?: 0L
        return if (count == item.playCount && newest == item.lastPlayed) item else item.copy(playCount = count, lastPlayed = newest)
    }

    fun clear(token: Long) {
        select(token)
        rows.clear()
    }
}
