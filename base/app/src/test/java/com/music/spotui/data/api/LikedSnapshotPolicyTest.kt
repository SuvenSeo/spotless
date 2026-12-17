/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import org.junit.Assert.*
import org.junit.Test

class LikedSnapshotPolicyTest {
    @Test fun aPartialOrOverlappingLibraryCannotBecomeTheTrustedSnapshot() {
        assertFalse(LikedSnapshotPolicy.verified(listOf("a", "c"), 3) { it })
        assertFalse(LikedSnapshotPolicy.verified(listOf("a", "b", "b"), 3) { it })
        assertFalse(LikedSnapshotPolicy.verified(listOf("a", " ", "c"), 3) { it })
        assertFalse(LikedSnapshotPolicy.verified(emptyList<String>(), -1) { it })
        assertTrue(LikedSnapshotPolicy.verified(listOf("a", "b", "c"), 3) { it })
        assertTrue(LikedSnapshotPolicy.verified(emptyList<String>(), 0) { it })
    }
}
