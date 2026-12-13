/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import app.myspoti.api.Page
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * The pages of a list whose size the first page told: the rest asked [parallel] at a time and
 * kept in order. A 3,000-song Liked Songs was 60 requests one after the other (15 to 20 s); four
 * at a time it is 15 rounds. [onBatch] gets the whole list so far after the first page and after
 * each round (not after each page: a screen redrawn 60 times for one list).
 */
internal object PagedFetch {
    /** Only raw cursors indicate the next position. A mapped page can have zero playable
     * rows and still lead to many more pages. Never treat a cursor gap as a real deletion. */
    suspend fun <T> byCursor(
        first: Page<T>,
        pageSize: Int,
        parallel: Int = 4,
        fetch: suspend (Int) -> Page<T>,
        onBatch: (suspend (List<T>) -> Unit)? = null,
    ): List<T> = coroutineScope {
        require(pageSize > 0 && first.offset == 0 && first.total >= first.items.size)
        val out = ArrayList(first.items)
        onBatch?.invoke(out.toList())
        var cursor = first.nextOffset
        var previous = 0
        while (cursor != null) {
            val start = cursor
            check(start > previous && start < first.total) { "Invalid list cursor" }
            val offsets = (start until first.total step pageSize).asSequence().take(parallel.coerceAtLeast(1)).toList()
            val pages = offsets.map { o -> async { fetch(o) } }.awaitAll()
            for (page in pages) {
                // A short raw response changes all following offsets; discard those speculative reads.
                if (cursor == null || page.offset != cursor) break
                check(page.total == first.total) { "List changed while loading" }
                previous = page.offset
                out.addAll(page.items)
                cursor = page.nextOffset
            }
            check(previous >= start) { "List cursor did not advance" }
            onBatch?.invoke(out.toList())
        }
        out
    }

    /** For sources without a raw cursor only (short final page). */
    suspend fun <T> inOrder(
        first: List<T>, total: Int, pageSize: Int, parallel: Int = 4,
        fetch: suspend (Int) -> List<T>, onBatch: (suspend (List<T>) -> Unit)? = null,
    ): List<T> {
        fun page(offset: Int, items: List<T>) = Page(items, offset, total,
            (offset + items.size).takeIf { items.size >= pageSize && it < total })
        return byCursor(page(0, first), pageSize, parallel, { page(it, fetch(it)) }, onBatch)
    }
}
