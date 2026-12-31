/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.nfc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NfcStickerTest {
    private val id = "4aawyAB9vmqN3uQ7FjRGTy"

    @Test fun anAlbumAndAPlaylistHaveAPlainLink() {
        assertEquals("https://open.spotify.com/album/$id", NfcSticker.link("spotify:album:$id"))
        assertEquals("https://open.spotify.com/playlist/$id", NfcSticker.link("spotify:playlist:$id"))
    }

    @Test fun nothingElseIsWritten() {
        listOf("", "spotify:track:$id", "spotify:collection:tracks", "local:abc", "spotify:album:$id/../x", "https://example.com")
            .forEach { assertNull(it, NfcSticker.link(it)) }
    }

    @Test fun onlyTheLinkTheAppWritesPlays() {
        for (uri in listOf("spotify:album:$id", "spotify:playlist:$id")) assertEquals(uri, NfcSticker.toPlay(listOf(NfcSticker.link(uri)!!)))
        val link = "https://open.spotify.com/album/$id"
        listOf(
            emptyList(), listOf(link, link), listOf("$link?si=1"), listOf("$link/"), listOf("http://open.spotify.com/album/$id"),
            listOf("https://open.spotify.com/track/$id"), listOf("https://open.spotify.com.example.org/album/$id"),
        ).forEach { assertNull(it.toString(), NfcSticker.toPlay(it)) }
    }
}
