package com.music.spotui.data.scrobble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Last.fm's signature and the parameters its scrobbles go out as. */
class LastFmTest {
    @Test fun theSignatureIsTheSortedParametersThenTheSecret() {
        assertEquals(
            "71f41704ad4f8a20aa8abf541b91276a",
            LastFm.signature(mapOf("method" to "auth.getToken", "api_key" to "abc"), "sekrit"),
        )
    }

    @Test fun aScrobbleSignsEveryParameterOfTheBatch() {
        val params = mapOf(
            "method" to "track.scrobble", "api_key" to "K", "sk" to "S",
            "artist[0]" to "A", "track[0]" to "T", "timestamp[0]" to "100",
        )
        assertEquals("dc530769922ffa1e29ff92abd8463709", LastFm.signature(params, "X"))
    }

    @Test fun formatAndCallbackAreNotSigned() {
        val plain = mapOf("method" to "auth.getToken", "api_key" to "abc")
        val decorated = plain + ("format" to "json") + ("callback" to "https://x") + ("api_sig" to "old")
        assertEquals(LastFm.signature(plain, "sekrit"), LastFm.signature(decorated, "sekrit"))
    }

    @Test fun signingAddsTheSignature() {
        val signed = LastFm.signed(mapOf("method" to "auth.getToken", "api_key" to "abc"), "sekrit")
        assertEquals("71f41704ad4f8a20aa8abf541b91276a", signed["api_sig"])
        assertEquals("abc", signed["api_key"])
    }

    @Test fun theAuthUrlCarriesTheKeyAndTheCallback() {
        val url = LastFm.authUrl("key with space")
        assertTrue(url.startsWith(LastFm.AUTH_URL + "?api_key=key+with+space&cb="))
        assertTrue(url.contains("cb=" + java.net.URLEncoder.encode(app.myspoti.engine.BuildConfig.APPLICATION_ID + "://lastfm", "UTF-8")))
    }

    @Test fun aScrobbleBatchIsIndexedFromZero() {
        val entries = listOf(
            ScrobbleEntry("a", "Artist A", "Song A", "Album A", 240, 1_700_000_000L, "SPOTIFY"),
            ScrobbleEntry("b", "Artist B", "Song B", "", 0, 1_700_000_100L, "DOWNLOAD"),
        )
        val params = LastFm.scrobbleParams("key", "session", entries)
        assertEquals("Artist A", params["artist[0]"])
        assertEquals("Song A", params["track[0]"])
        assertEquals("1700000000", params["timestamp[0]"])
        assertEquals("240", params["duration[0]"])
        assertEquals("Album A", params["album[0]"])
        assertEquals("Artist B", params["artist[1]"])
        // Nothing to say is left out rather than sent empty.
        assertFalse(params.containsKey("album[1]"))
        assertFalse(params.containsKey("duration[1]"))
        assertEquals("session", params["sk"])
    }

    @Test fun theBatchIsCappedAtTheApiLimit() {
        val many = (0 until 60).map { ScrobbleEntry("$it", "A", "T", "", 200, it.toLong(), "SPOTIFY") }
        assertEquals(LastFm.BATCH, LastFm.scrobbleParams("k", "s", many).keys.count { it.startsWith("artist[") })
    }
}
