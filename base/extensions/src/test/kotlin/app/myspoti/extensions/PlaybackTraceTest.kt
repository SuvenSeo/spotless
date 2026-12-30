package app.myspoti.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTraceTest {
    @Test fun acceptsOnlyKnownFieldsAndNoPayload() {
        val event = PlaybackTrace.parse("[Lossless FLAC] trace-v1 23 netease 4382 upstream-503+transport-timeout")!!
        assertEquals(23L, event.first)
        assertEquals(4382, event.second.elapsedMs)
        assertEquals(listOf("upstream-503", "transport-timeout"), event.second.reasons)
        for (line in listOf(
            "[Lossless FLAC] trace-v1 23 netease 2 https://test.invalid?token=secret",
            "[Lossless FLAC] trace-v1 23 netease 2 Bearer-secret",
            "[Lossless FLAC] trace-v1 23 untrusted 2 descriptor",
            "[Lossless FLAC] trace-v1 23 netease 2 descriptor\nextra",
        )) assertNull(PlaybackTrace.parse(line))
    }

    @Test fun keepsCatalogEvidenceApartFromDecodeAndHidesStreamAddresses() {
        val a = PlayAttempt(1L, 0L, "tracking-id", "தமிழ்\nSong",
            asked = listOf(PlayAttempt.Ask("audio.lossless.flac", "unverified", 400, detail = "private payload")),
            lanes = listOf(PlaybackTrace.Lane("tidal", 400, listOf("match-artist", "catalog-no-verified-match"))))
        val b = a.copy(id = 2L, chosen = "audio.lossless.flac", announced = "FLAC", lanes = emptyList(),
            open = PlayAttempt.Open(true, 91, 206, url = "https://test.invalid/secret"))
        val c = a.copy(id = 3L, ahead = true, title = "Not in foreground")
        val report = PlaybackTrace.report(listOf(b, a, c)).joinToString("\n")
        assertTrue(report.contains("2 recent foreground; 1 prefetch"))
        assertTrue(report.contains("stream opened; decoder not reported"))
        assertTrue(report.contains("lookup ended without a playable descriptor"))
        assertTrue(report.contains("match-artist+catalog-no-verified-match"))
        assertTrue(report.contains("#1 தமிழ் Song"))
        for (value in listOf("tracking-id", "private payload", "test.invalid", "Not in foreground")) {
            assertFalse(report.contains(value))
        }
    }
}
