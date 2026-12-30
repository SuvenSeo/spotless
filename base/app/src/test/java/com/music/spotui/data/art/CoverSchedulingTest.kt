/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.art

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CoverSchedulingTest {
    @Test fun unbeatableCoverReleasesSlowerSocketsImmediately() = runTest {
        val winner = CoverCandidate("match", 2048, 0)
        var stopped = 0
        val chosen = compareCoverSources(6000, StandardTestDispatcher(testScheduler), listOf(
            { delay(20); winner },
            { awaitCoverBytes({ stopped++ }) {}; null },
        ))
        assertEquals(winner, chosen)
        assertEquals(20L, testScheduler.currentTime)
        assertEquals(1, stopped)
    }

    @Test fun atTheCapALowerPriorityMatchStillWaitsForTheTieBreaker() = runTest {
        val winner = CoverCandidate("preferred", 2048, 0)
        val chosen = compareCoverSources(6000, StandardTestDispatcher(testScheduler), listOf(
            { delay(25); winner },
            { delay(20); CoverCandidate("large", 3000, 1) },
        ))
        assertEquals(winner, chosen)
        assertEquals(25L, testScheduler.currentTime)
    }

    @Test fun extensionlessAndNumberedArchiveUrlsUseSupportedTiersOnly() {
        val base = "https://coverartarchive.org/release/a"
        assertEquals("$base/front-500", archiveThumbnail("$base/front-1200", 640))
        assertEquals("$base/front-250", archiveThumbnail("$base/front-1200", 160))
        assertEquals("$base/front-1200", archiveThumbnail("$base/front-500", 1200, frontOnly = true))
        assertEquals("$base/123-500.jpg", archiveThumbnail("$base/123-1200.jpg", 640))
        assertEquals("$base/123-250.jpg", archiveThumbnail("$base/123.jpg", 180))
        assertEquals("$base/123.jpg", archiveThumbnail("$base/123.jpg", 1200, frontOnly = true))
        assertEquals("$base/other", archiveThumbnail("$base/other", 640))
    }
}
