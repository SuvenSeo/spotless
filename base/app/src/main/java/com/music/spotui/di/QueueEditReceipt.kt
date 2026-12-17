/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

/** Verify acceptance from the actual queue, not a player's optimistic command response. */
internal object QueueEditReceipt {
    data class Row(val uri: String, val uid: String?)

    fun insertion(before: List<Row>, after: List<Row>, requested: List<String>, next: Boolean): IntRange? {
        if (requested.isEmpty() || after.size != before.size + requested.size) return null
        val start = if (next) 0 else before.size
        val inserted = start until (start + requested.size)
        if (after.slice(inserted).map(Row::uri) != requested) return null
        val retained = if (next) after.drop(requested.size) else after.take(before.size)
        if (!before.zip(retained).all { (a, b) -> a.uri == b.uri && (a.uid.isNullOrBlank() || a.uid == b.uid) }) return null
        val known = before.mapNotNull(Row::uid).filter(String::isNotBlank).toSet()
        val newUids = after.slice(inserted).mapNotNull(Row::uid).filter(String::isNotBlank)
        if (newUids.any { it in known } || newUids.size != newUids.distinct().size) return null
        return inserted
    }
}
