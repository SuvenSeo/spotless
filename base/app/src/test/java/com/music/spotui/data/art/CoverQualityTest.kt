/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.art

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverQualityTest {
    @Test fun theMeasuredUpgradeWinsRatherThanTheBrand() {
        val apple = CoverCandidate("apple", 1000, 0)
        val deezer = CoverCandidate("deezer", 1920, 1)
        assertEquals(deezer, bestCover(listOf(apple, deezer)))
        assertEquals(apple, bestCover(listOf(apple, deezer.copy(shortEdge = 640))))
        assertNull(bestCover(listOf(apple.copy(shortEdge = 600))))
        assertNull(bestCover(emptyList()))
    }

    @Test fun noExtraDownloadCreditForPixelsPastDisplayCap() {
        val apple = CoverCandidate("apple", 2048, 0)
        val other = CoverCandidate("other", 3600, 1)
        assertEquals(apple, bestCover(listOf(other, apple)))
    }

    @Test fun imageProbeMeasuresShortEdgeAndRejectsUnreadableImages() {
        val jpeg = intArrayOf(0xff, 0xd8, 0xff, 0xc2, 0, 11, 8, 0x02, 0x58, 0x07, 0x80, 1, 1, 0x11, 0)
            .map(Int::toByte).toByteArray()
        val png = intArrayOf(0x89, 0x50, 0x4e, 0x47, 0xd, 0xa, 0x1a, 0xa, 0, 0, 0, 13,
            0x49, 0x48, 0x44, 0x52, 0, 0, 8, 0, 0, 0, 6, 0).map(Int::toByte).toByteArray()
        assertEquals(600, coverShortEdge(jpeg))
        assertEquals(1536, coverShortEdge(png))
        assertNull(coverShortEdge(jpeg.copyOf(7)))
        assertNull(coverShortEdge("<html>".toByteArray()))
    }

    @Test fun archiveAndDeezerDoNotWaitForAppleAndTheLargestWins() = runTest {
        val started = mutableListOf<String>()
        val winner = CoverCandidate("archive", 1200, 3)
        val chosen = compareCoverSources(100, StandardTestDispatcher(testScheduler), listOf(
            { started.add("apple"); delay(40); CoverCandidate("apple", 1000, 0) },
            { started.add("deezer"); delay(20); CoverCandidate("deezer", 900, 1) },
            { started.add("archive"); delay(5); assertEquals(3, started.size); winner },
        ))
        assertEquals(winner, chosen)
        assertEquals(40L, testScheduler.currentTime)
    }

    @Test fun lateAndFailedSourcesDoNotDiscardTheBestAvailableCover() = runTest {
        val winner = CoverCandidate("deezer", 1920, 1)
        val chosen = compareCoverSources(100, StandardTestDispatcher(testScheduler), listOf(
            { delay(5); error("network") }, { delay(3); winner },
            { delay(200); CoverCandidate("archive", 2048, 3) },
        ))
        assertEquals(winner, chosen)
        assertEquals(100L, testScheduler.currentTime)
    }

    @Test fun preserveOwnedAndProviderSuppliedCovers() {
        assertTrue(Artwork.canEnhance("https://i.scdn.co/image/abc"))
        assertTrue(Artwork.canEnhance("https://image-cdn-ak.spotifycdn.com/image/abc"))
        assertTrue(Artwork.canEnhance(""))
        assertFalse(Artwork.canEnhance("content://music/albumart/42"))
        assertFalse(Artwork.canEnhance("https://example.org/cover.png"))
        val original = Artwork.lookup("track", "Happier", "Marshmello, Bastille", "Happier")!!
        assertFalse(Artwork.matches(original, "Happier", "Marshmello tribute", "Happier"))
    }

    @Test fun sharedDeadlineCancelsTheActualReadAndIgnoresLateBytes() = runTest {
        val winner = CoverCandidate("match", 1200, 1)
        var cancelled = 0
        var callback: ((ByteArray?) -> Unit)? = null
        val chosen = compareCoverSources(100, StandardTestDispatcher(testScheduler), listOf(
            { delay(5); winner },
            {
                awaitCoverBytes({ cancelled++ }) { callback = it }
                error("a cancelled response cannot win")
            },
        ))
        assertEquals(winner, chosen)
        assertEquals(100L, testScheduler.currentTime)
        assertEquals(1, cancelled)
        checkNotNull(callback)(byteArrayOf(1))
        assertEquals(1, cancelled)
    }
}
