/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.offline

import org.junit.Assert.*
import org.junit.Test

class CollectionIntegrityTest {
    private val saved = (1..300).map { it.toString() }.toSet()

    @Test fun failedSecondPageAndCachedResultsNeverDelete() {
        val first = saved.take(100).toSet()
        for (fresh in listOf(false, true)) {
            val verified = CollectionIntegrity.authoritative(fresh, true, 300, first.size)
            assertNull(CollectionIntegrity.removals(saved, first, true, verified))
            assertNull(CollectionIntegrity.removals(saved, first, false, fresh))
        }
        assertFalse(CollectionIntegrity.authoritative(false, false, 100, first.size))
        assertFalse(CollectionIntegrity.authoritative(true, false, 300, first.size))
    }

    @Test fun authoritativeSingleRemovalAndGenuineEmptyList() {
        val updated = saved - "12"
        val verified = CollectionIntegrity.authoritative(true, false, 299, updated.size)
        assertEquals(setOf("12"), CollectionIntegrity.removals(saved, updated, true, verified))
        assertTrue(CollectionIntegrity.authoritative(true, false, 0, 0))
        assertEquals(saved, CollectionIntegrity.removals(saved, emptySet(), true, true))
    }
}
