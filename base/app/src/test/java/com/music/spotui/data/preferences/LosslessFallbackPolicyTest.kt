package com.music.spotui.data.preferences

import com.music.spotui.data.offline.LocalPlayPlan
import com.music.spotui.data.offline.allowsDownloadedTrackInFlacOnly
import org.junit.Assert.*
import org.junit.Test

class LosslessFallbackPolicyTest {
    @Test fun fallbackRespectsMobileLowEvenForPremium() {
        assertEquals(StreamingQuality.LOW, spotifyFallbackQuality(StreamingQuality.LOW, true))
        assertEquals(StreamingQuality.AUTO, spotifyFallbackQuality(StreamingQuality.AUTO, null))
        assertEquals(StreamingQuality.VERY_HIGH, spotifyFallbackQuality(StreamingQuality.VERY_HIGH, true))
        assertEquals(StreamingQuality.HIGH, spotifyFallbackQuality(StreamingQuality.VERY_HIGH, false))
    }

    @Test fun aSmallDownloadDoesNotInterceptAFlacOnlyLookup() {
        val file = mapOf("aac" to "aac.m4a", "flac" to "flac.flac")
        val eligible = { id: String -> file[id]?.let { allowsDownloadedTrackInFlacOnly(it, false) } == true }
        assertNull(LocalPlayPlan.downloads(listOf("aac", "flac"), 0, true, false, false, eligible))
        assertEquals(listOf("flac"), LocalPlayPlan.downloads(listOf("aac", "flac"), 1, true, true, false, eligible)?.rows)
        assertTrue(allowsDownloadedTrackInFlacOnly("episode.mp3", episode = true))
        assertFalse(allowsDownloadedTrackInFlacOnly("lossy.mp3", episode = false))
    }
}
