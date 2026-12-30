/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

/** A matching row count alone can hide overlaps from a changed or partially mapped collection. */
internal object LikedSnapshotPolicy {
    fun <T> verified(rows: List<T>, expected: Int, key: (T) -> String): Boolean {
        if (expected < 0 || rows.size != expected) return false
        val ids = HashSet<String>(rows.size)
        return rows.all { row -> val id = key(row); id.isNotBlank() && ids.add(id) }
    }
}
