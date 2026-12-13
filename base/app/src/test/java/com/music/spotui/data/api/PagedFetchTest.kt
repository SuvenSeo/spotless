/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import app.myspoti.api.Page
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PagedFetchTest {
    private fun page(offset: Int, size: Int, total: Int) = (offset until minOf(total, offset + size)).toList()

    @Test fun pagesComeInOrderFourAtATime() = runBlocking {
        val total = 523
        val running = AtomicInteger(); var most = 0
        val batches = mutableListOf<Int>()
        val all = PagedFetch.inOrder(page(0, 50, total), total, 50, fetch = { o ->
            most = maxOf(most, running.incrementAndGet())
            delay((50 - o % 50 + (o / 50) * 7 % 13).toLong()) // answers out of order
            running.decrementAndGet()
            page(o, 50, total)
        }, onBatch = { batches += it.size })
        assertEquals((0 until total).toList(), all)
        assertTrue("at most 4 at a time, saw $most", most in 2..4)
        // The first page, then one update per round of four: 1 + ceil(10 / 4).
        assertEquals(listOf(50, 250, 450, 523), batches)
    }

    @Test fun aShortFirstPageIsTheWholeList() = runBlocking {
        var asked = 0
        val all = PagedFetch.inOrder(page(0, 50, 30), total = 400, pageSize = 50, fetch = { asked++; emptyList<Int>() })
        assertEquals(30, all.size); assertEquals(0, asked)
    }

    @Test fun aListShorterThanItsTotalStops() = runBlocking {
        val all = PagedFetch.inOrder(page(0, 50, 120), total = 1000, pageSize = 50, fetch = { o -> page(o, 50, 120) })
        assertEquals((0 until 120).toList(), all)
    }

    @Test fun rawCursorSurvivesAFilteredFirstMiddleOrEntirePage() = runBlocking {
        for (missing in listOf(setOf(12), setOf(88), setOf(355), (50..99).toSet(), emptySet())) {
            fun batch(offset: Int) = Page(page(offset, 50, 500).filterNot { it in missing }, offset, 500,
                (offset + 50).takeIf { it < 500 })
            val rows = PagedFetch.byCursor(batch(0), 50, fetch = ::batch)
            assertEquals((0 until 500).filterNot { it in missing }, rows)
        }
    }

    @Test fun followsVariableRawOffsetsPastOldTwoThousandLimit() = runBlocking {
        val total = 2247
        fun batch(o: Int): Page<Int> {
            val items = page(o, if (o == 50) 31 else 50, total)
            return Page(items, o, total, (o + items.size).takeIf { it < total })
        }
        assertEquals((0 until total).toList(), PagedFetch.byCursor(batch(0), 50, fetch = ::batch))
    }
}
