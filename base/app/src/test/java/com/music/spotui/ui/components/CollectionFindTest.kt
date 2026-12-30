package com.music.spotui.ui.components

import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CollectionFindTest {
    @Test fun filteringCarriesOccurrenceKeysAndUnfilteredOrderIsUnchanged() = runBlocking {
        val all = listOf("First", "Renée", "Other", "Renée") to listOf("a", "a#2", "b", "a#3")
        val found = all.findInRows("renee sky") { q, title -> q.matches(title, "Sky") }
        assertEquals(listOf("Renée", "Renée"), found.first)
        assertEquals(listOf("a#2", "a#3"), found.second)
        assertEquals(4, all.first.size)
        assertSame(all, all.findInRows("  ") { _, _ -> error("must not rescan for Clear") })
    }

    @Test fun typingAgainCancelsBeforeScanningAllTenThousandRows() = runBlocking {
        val all = List(10_000) { it } to List(10_000) { "$it" }
        var scanned = 0
        val task = launch {
            all.findInRows("a") { _, _ ->
                if (++scanned == 10) cancel()
                true
            }
            error("cancelled rows must not be published")
        }
        task.join()
        assertEquals(64, scanned)
    }
}
