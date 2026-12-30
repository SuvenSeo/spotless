/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.offline

/** Buttons use the visible results. A tap on a blocked row must never start the nearest other song. */
internal data class DownloadSelection<T>(val rows: List<T>, val index: Int)

internal inline fun <T> selectDownloadQueue(
    shown: List<T>, picked: T?, shuffle: Boolean, eligible: (T) -> Boolean,
): DownloadSelection<T>? {
    val rows = shown.filter(eligible)
    if (rows.isEmpty()) return null
    val index = when {
        picked != null -> rows.indexOf(picked)
        shuffle -> rows.indices.random()
        else -> 0
    }
    return if (index < 0) null else DownloadSelection(rows, index)
}
