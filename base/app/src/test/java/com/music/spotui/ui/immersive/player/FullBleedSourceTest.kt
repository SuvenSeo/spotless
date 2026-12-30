/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import org.junit.Assert.assertEquals
import org.junit.Test

class FullBleedSourceTest {
    @Test fun recognisesOnlyCurrentLosslessInputs() {
        for (mime in listOf("audio/flac", "audio/x-flac", "audio/ALAC", "audio/x-alac; param=1")) {
            assertEquals(SourceMark.LOSSLESS, sourceMark(true, true, "spotify:track:id", "id", mime))
            assertEquals(SourceMark.LOSSLESS, sourceMark(true, true, "local:42", "", mime))
        }
        for (mime in listOf(null, "", "audio/raw", "audio/mp4", "audio/aac", "audio/opus", "not-flac", "song.flac")) {
            assertEquals(SourceMark.NONE, sourceMark(true, true, "spotify:track:id", "id", mime))
        }
    }

    @Test fun spotifyIdentityDoesNotOverrideAnExtensionOrStalePlayback() {
        assertEquals(SourceMark.SPOTIFY, sourceMark(true, false, "spotify:track:id", "id", null))
        assertEquals(SourceMark.SPOTIFY, sourceMark(true, false, "spotify:episode:id", "", null))
        assertEquals(SourceMark.NONE, sourceMark(true, false, "local:42", "", null))
        assertEquals(SourceMark.NONE, sourceMark(true, true, "spotify:track:id", "id", null))
        for (local in listOf(true, false)) {
            assertEquals(SourceMark.NONE, sourceMark(false, local, "spotify:track:id", "id", "audio/flac"))
            assertEquals(SourceMark.NONE, sourceMark(true, local, "spotify:track:old", "new", "audio/flac"))
            assertEquals(SourceMark.NONE, sourceMark(true, local, "spotify:track:id", "", "audio/flac"))
            assertEquals(SourceMark.NONE, sourceMark(true, local, "", "", "audio/flac"))
        }
    }
}
