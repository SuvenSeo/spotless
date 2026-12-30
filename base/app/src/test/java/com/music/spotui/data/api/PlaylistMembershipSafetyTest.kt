/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import org.junit.Assert.*
import org.junit.Test

class PlaylistMembershipSafetyTest {
    @Test fun resultFromBeforeAnEditCannotOverwriteConfirmedMembership() {
        val cache = PlaylistMembershipCache()
        val old = cache.ticket(1)
        cache.invalidate("same")
        assertFalse(cache.publish(old, 1, "same", setOf("song"), 10))
        assertNull(cache.get(1, "same", 11))
        val new = cache.ticket(1)
        assertTrue(cache.publish(new, 1, "same", emptySet(), 12))
        assertEquals(emptySet<String>(), cache.get(1, "same", 13))
    }

    @Test fun identicalPlaylistIdsDoNotShareMembershipAcrossAccounts() {
        val cache = PlaylistMembershipCache(ttlMs = 100)
        val first = cache.ticket(1)
        assertTrue(cache.publish(first, 1, "same", setOf("a"), 10))
        assertNull(cache.get(2, "same", 11))
        assertFalse(cache.publish(first, 2, "same", setOf("a"), 12))
        assertNull(cache.get(1, "same", 110))
    }
}
