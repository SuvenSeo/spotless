package com.music.spotui.ui.components

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * A search narrows an already sorted list; it never determines the playback order. Carry
 * the original occurrence keys through a filter, even if earlier duplicates are hidden.
 * The caller runs this on a worker and cancels it when the term or source changes.
 */
internal suspend fun <T> Pair<List<T>, List<String>>.findInRows(
    text: String,
    matches: (FindQuery, T) -> Boolean,
): Pair<List<T>, List<String>> {
    val query = FindQuery.compile(text)
    if (query.isEmpty) return this
    val rows = ArrayList<T>()
    val keys = ArrayList<String>()
    val context = currentCoroutineContext()
    first.forEachIndexed { i, item ->
        if (i % 64 == 0) context.ensureActive()
        if (matches(query, item)) {
            rows.add(item)
            keys.add(second[i])
        }
    }
    return rows to keys
}
