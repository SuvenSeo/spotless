package com.music.spotui.extensions.opensources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenSourcesTest {

    @Test fun requireHttpsBlocksPlainHttpAndLocalAddresses() {
        assertNull(OpenSourceHttp.requireHttps("http://example.com/manifest.json"))
        assertNull(OpenSourceHttp.requireHttps("https://localhost/manifest.json"))
        assertNull(OpenSourceHttp.requireHttps("https://127.0.0.1/manifest.json"))
        assertNull(OpenSourceHttp.requireHttps("https://192.168.1.50/manifest.json"))
        assertNotNull(OpenSourceHttp.requireHttps("https://example.com/manifest.json"))
    }

    @Test fun streamLengthFloorRejects30sPreviewButKeepsHiResFlac() {
        val flac = OpenSourceStreamFormat(codec = "flac", bitDepth = 24, sampleRateHz = 96_000)
        assertTrue(OpenSourceHttp.isTooShortForDuration(bytes = 750_000L, format = flac, expectedSec = 200, toleranceSec = 10))
        assertFalse(OpenSourceHttp.isTooShortForDuration(bytes = 70_000_000L, format = flac, expectedSec = 200, toleranceSec = 10))
        assertFalse(OpenSourceHttp.isTooShortForDuration(bytes = 6_000_000L, format = flac, expectedSec = 200, toleranceSec = 10))
    }

    @Test fun addonManifestParsesPolicyAndFlagsBitChordAuthWithoutSpoofing() {
        val open = AddonProtocolClient.parseAddonManifest(
            "https://addon.example.com",
            """{"id":"open","name":"Open FLAC","resources":["search","stream"],"allowDownloads":false,"checkValidLossless":true,"quality":[{"value":"flac","label":"FLAC"}]}""",
        )
        assertNotNull(open)
        assertEquals("Open FLAC", open!!.name)
        assertFalse(open.allowDownloads)
        assertTrue(open.checkValidLossless)
        assertFalse(open.requiresExternalAuth)
        assertEquals(listOf(OpenSourceQualityOption("flac", "FLAC")), open.qualityOptions)

        val gated = AddonProtocolClient.parseAddonManifest(
            "https://gated.example.com",
            """{"id":"gated","name":"Gated","resources":["search","stream"],"bitchordAuth":true}""",
        )
        assertNotNull(gated)
        assertTrue(gated!!.requiresExternalAuth)
        assertTrue(AddonProtocolClient.isBitChordAuthChallenge(mapOf("WWW-Authenticate" to "BitChord realm=\"addons\"")))
    }

    @Test fun moduleIndexParsesHttpsModulesAndSkipsPlainHttp() {
        val parsed = ModuleIndexClient.parseIndex(
            "https://mods.example.com/dir/index.json",
            """{"name":"Mods","category:audio":[{"id":"a","name":"Mod A","scriptUrl":"a.js"},{"id":"b","name":"Mod B","scriptUrl":"http://insecure.example.com/b.js"}]}""",
        )
        assertEquals(1, parsed.size)
        assertEquals("https://mods.example.com/dir/a.js", parsed.first().scriptUrl)
    }

    @Test fun trackMatcherHonorsConfigurableToleranceAndEditionSafety() {
        val list = listOf(
            OpenSourceTrackCandidate("1", "Cafe\u0301 Song (Live)", "Artist", durationSec = 200),
            OpenSourceTrackCandidate("2", "Café Song", "Artist", durationSec = 209),
            OpenSourceTrackCandidate("3", "Café Song", "Artist", durationSec = 213),
        )
        val tol10 = OpenSourceTrackMatcher.pickBest(list, "Cafe Song", "Artist", 200, "", 10)
        assertEquals("2", tol10?.id)

        val tol4 = OpenSourceTrackMatcher.pickBest(list, "Cafe Song", "Artist", 200, "", 4)
        assertNull(tol4)

        val isrcConflict = OpenSourceTrackMatcher.pickBest(
            listOf(OpenSourceTrackCandidate("9", "Cafe Song", "Artist", durationSec = 200, isrc = "USXX10000002")),
            "Cafe Song", "Artist", 200, "USXX10000001", 10,
        )
        assertNull(isrcConflict)
    }

    @Test fun parseStreamResponseInfersFlacAndRejectsHttpUrls() {
        val cfg = OpenSourceConfig(id = "c1", kind = OpenSourceKind.ADDON, baseUrl = "https://addon.example.com")
        val ok = AddonProtocolClient.parseStreamResponse(
            cfg,
            """{"url":"https://cdn.example.com/song.flac","bitDepth":24,"sampleRate":96,"bitrate":2800}""",
        )
        assertNotNull(ok)
        assertTrue(ok!!.format.isStrictFlac)
        assertEquals(96_000, ok.format.sampleRateHz)
        assertEquals(24, ok.format.bitDepth)

        val httpRejected = AddonProtocolClient.parseStreamResponse(cfg, """{"url":"http://cdn.example.com/song.flac"}""")
        assertNull(httpRejected)
    }
}
