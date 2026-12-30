/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

/** A response started before a playlist edit or account switch cannot seed a future sheet. */
internal class PlaylistMembershipCache(private val max: Int = 64, private val ttlMs: Long = 15_000L) {
    class Ticket internal constructor(val generation: Long, val revision: Long)
    private data class Key(val generation: Long, val playlist: String)
    private data class CachedMembership(val ids: Set<String>, val at: Long)
    private var revision = 0L
    private val entries = object : LinkedHashMap<Key, CachedMembership>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, CachedMembership>) = size > max
    }

    @Synchronized fun ticket(generation: Long) = Ticket(generation, revision)

    @Synchronized fun get(generation: Long, playlist: String, now: Long): Set<String>? {
        val key = Key(generation, playlist)
        val entry = entries[key] ?: return null
        if (now - entry.at !in 0L until ttlMs) {
            entries.remove(key)
            return null
        }
        return entry.ids
    }

    @Synchronized fun publish(ticket: Ticket, generation: Long?, playlist: String, ids: Set<String>, now: Long): Boolean {
        if (generation != ticket.generation || revision != ticket.revision) return false
        entries[Key(ticket.generation, playlist)] = CachedMembership(ids.toSet(), now)
        return true
    }

    @Synchronized fun invalidate(playlist: String) {
        revision++
        entries.keys.removeAll { it.playlist == playlist }
    }

    @Synchronized fun clear() {
        revision++
        entries.clear()
    }
}
