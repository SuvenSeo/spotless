package com.music.spotui.ui.screens

import com.music.spotui.ui.immersive.pages.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    @Test fun wordsMatchWithoutCaseOrAccents() {
        assertTrue(SettingsSearch.matches("ecran", "Garder l'écran allumé", ""))
        assertTrue(SettingsSearch.matches("image  IMAGE", "Image dans l'image", "Quitter l'app"))
        assertTrue(SettingsSearch.matches("pip window", "Picture-in-picture", "keeps it in a small window, pip"))
        assertFalse(SettingsSearch.matches("lyrics video", "Music videos", "Clips in the player"))
        assertFalse(SettingsSearch.matches("   ", "Anything", ""))
    }

    @Test fun titlesComeFirstAndOnce() {
        val text = mapOf(1 to "Lyrics", 2 to "Shows the words", 3 to "Video", 4 to "No lyrics while a video plays", 5 to "Lyrics")
        val entries = listOf(SettingsEntry(3, 4, "Display"), SettingsEntry(1, 2, "Lyrics"), SettingsEntry(5, 0, "Root"))
        val hits = SettingsSearch.search(entries, "lyrics") { text.getValue(it) }
        assertEquals(listOf(1, 3), hits.map { it.title })
    }

    @Test fun indexResolvesAliasesAndLocalizationsOnce() {
        val entries = listOf(SettingsEntry(1, 2, "Playback", listOf(3)), SettingsEntry(4, 0, "Look"))
        val text = mapOf(1 to "Transitions", 2 to "Mix songs", 3 to "Crossfáde", 4 to "Écran")
        var calls = 0
        val index = SettingsSearch.Index(entries) { calls++; text.getValue(it) }
        assertEquals(4, calls)
        assertEquals(listOf("Look", "Playback"), index.find("cr").map { it.place })
        for (q in listOf("cross", "crossfade", "mix  crossfade")) {
            assertEquals(listOf("Playback"), index.find(q).map { it.place })
        }
        assertEquals(listOf("Look"), index.find("ecran").map { it.place })
        assertTrue(index.find("   ").isEmpty())
        assertEquals(4, calls)
        val updated = SettingsSearch.Index(entries) { if (it == 4) "Screen" else text.getValue(it) }
        assertTrue(updated.find("ecran").isEmpty())
        assertEquals(listOf("Look"), updated.find("screen").map { it.place })
    }

    @Test fun everyPlaceIsReachable() {
        val pages = SettingsPage.entries.map { it.name }.toSet()
        val external = setOf("Equalizer", "History")
        val unreachableImmersive = SettingsSearch.immersive.map { it.place }.distinct()
            .filterNot { it in pages || it in external }
        val unreachableClassic = SettingsSearch.classic.map { it.place }.distinct()
            .filterNot { it == "transitions" || it in external || it.toIntOrNull() in 0..6 }
        assertEquals("Unknown Immersive settings destinations", emptyList<String>(), unreachableImmersive)
        assertEquals("Unknown Classic settings destinations", emptyList<String>(), unreachableClassic)
    }
    @Test fun compatibilityAndExactSettingsHaveRealDestinations() {
        fun place(title: Int) = SettingsSearch.immersive.single { it.title == title }
        val compatible = place(app.myspoti.engine.R.string.equalizer_compatible_output)
        assertEquals("Equalizer", compatible.place)
        assertEquals("compatible_output", compatible.group)
        assertEquals("Font", place(app.myspoti.engine.R.string.settings_font_title).place)
        assertEquals("DownloadQuality", place(app.myspoti.engine.R.string.quality_download_title).place)
        assertEquals("StreamingWifi", place(app.myspoti.engine.R.string.quality_streaming_wifi_title).place)
        assertEquals("StreamingCell", place(app.myspoti.engine.R.string.quality_streaming_cell_title).place)
        assertEquals("History", place(app.myspoti.engine.R.string.history_title).place)
    }
}
