/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import app.myspoti.engine.R
import com.music.spotui.data.settings.SettingsBackup
import com.music.spotui.ui.immersive.StudioLayout
import com.music.spotui.ui.immersive.StudioRoute
import com.music.spotui.ui.immersive.studioMusicTrack
import com.music.spotui.ui.screens.SettingsSearch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class StudioLayoutPrefTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val store get() = app.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
    private val ready = StudioLayout(homeReady = true, miniReady = true, playerReady = true)

    @After fun reset() {
        StudioLayoutPref.set(app, false)
        Spotless13LookPref.set(app, false)
        HomeLayoutPref.set(app, HomeLayout.CURRENT)
        PlayerStylePref.set(app, PlayerStyle.ORIGINAL)
        PlayerBackdropPref.setStyle(app, PlayerBackdrop.MESH)
        store.edit().remove(StudioLayoutPref.KEY).remove("spotless_13_look")
            .remove("home_layout").remove("home_layout_last_modern").remove("previous_home_layout")
            .remove("player_style").remove("player_backdrop").commit()
    }

    @Test fun missingOrCorruptValuesDoNotOptIn() {
        store.edit().remove(StudioLayoutPref.KEY).commit()
        StudioLayoutPref.init(app)
        assertFalse(StudioLayoutPref.requested)
        store.edit().putString(StudioLayoutPref.KEY, "true").commit()
        StudioLayoutPref.init(app)
        assertFalse(StudioLayoutPref.requested)
        assertEquals(StudioRoute.EXISTING, ready.route(Look.IMMERSIVE, 390, 844, true))
    }

    @Test fun anImportedOptInCannotEnableAnIncompleteLayoutAndIsImmersiveOnly() {
        StudioLayoutPref.set(app, true)
        for (mask in 0..7) {
            val gate = StudioLayout(mask and 1 != 0, mask and 2 != 0, mask and 4 != 0)
            assertEquals(mask == 7, gate.available)
            assertEquals(mask == 7, gate.selected)
            assertEquals(mask == 7, gate.route(Look.IMMERSIVE, 390, 844, true).home)
            assertEquals(mask == 7, gate.route(Look.IMMERSIVE, 390, 844, true).musicPlayer)
        }
        assertEquals(StudioLayout.current.available, SettingsSearch.immersive.any {
            it.title == R.string.settings_studio_layout_title && it.place == "Display"
        })
        assertFalse(SettingsSearch.classic.any { it.title == R.string.settings_studio_layout_title })
    }

    @Test fun onlySupportedPortraitMusicSessionsUseBothPlayerSurfaces() {
        StudioLayoutPref.set(app, true)
        for ((w, h) in listOf(320 to 640, 390 to 844, 412 to 915, 599 to 900)) {
            assertEquals(StudioRoute.HOME_AND_MUSIC_PLAYER, ready.route(Look.IMMERSIVE, w, h, true))
            assertEquals(StudioRoute.HOME_ONLY, ready.route(Look.IMMERSIVE, w, h, false))
            assertEquals(StudioRoute.EXISTING, ready.route(Look.CLASSIC, w, h, true))
        }
        for ((w, h) in listOf(0 to 0, 319 to 640, 320 to 479, 600 to 960, 844 to 390, 500 to 500)) {
            assertEquals(StudioRoute.EXISTING, ready.route(Look.IMMERSIVE, w, h, true))
        }
    }

    @Test fun adsEpisodesRadioAndEmptySessionsNeverUseTheStudioMusicPlayer() {
        assertTrue(studioMusicTrack("spotify:track:fixture", ad = false, local = false, localMusic = false))
        assertTrue(studioMusicTrack("local:1", ad = false, local = true, localMusic = true))
        assertTrue(studioMusicTrack("spotify:track:downloaded", ad = false, local = true, localMusic = true))
        assertFalse(studioMusicTrack("spotify:track:ad", ad = true, local = false, localMusic = false))
        assertFalse(studioMusicTrack("spotify:episode:fixture", ad = false, local = false, localMusic = false))
        assertFalse(studioMusicTrack("spotify:episode:downloaded", ad = false, local = true, localMusic = true))
        assertFalse(studioMusicTrack("local:radio", ad = false, local = true, localMusic = false))
        assertFalse(studioMusicTrack("local:speech", ad = false, local = true, localMusic = false))
        assertFalse(studioMusicTrack("spotify:track:stale", ad = false, local = true, localMusic = false))
        assertFalse(studioMusicTrack("local:stale", ad = false, local = false, localMusic = true))
        assertFalse(studioMusicTrack("", ad = false, local = false, localMusic = false))
        assertFalse(studioMusicTrack("spotify:track:", ad = false, local = false, localMusic = false))
    }

    @Test fun studioNeverRewritesPreviousHomeSpotless13OrPlayerChoices() {
        for (old in listOf(false, true)) for (layout in HomeLayout.entries) {
            Spotless13LookPref.set(app, old)
            HomeLayoutPref.set(app, layout)
            for (player in PlayerStyle.entries) for (background in PlayerBackdrop.entries) {
                PlayerStylePref.set(app, player)
                PlayerBackdropPref.setStyle(app, background)
                val before = store.all - StudioLayoutPref.KEY
                for (on in listOf(true, false)) {
                    StudioLayoutPref.set(app, on)
                    StudioLayoutPref.init(app)
                    assertEquals(on, StudioLayoutPref.requested)
                    assertEquals(on, ready.route(Look.IMMERSIVE, 390, 844, true).musicPlayer)
                    assertEquals(old, Spotless13LookPref.on)
                    assertEquals(layout, HomeLayoutPref.current)
                    assertEquals(layout == HomeLayout.PREVIOUS, PreviousHomeLayoutPref.on)
                    assertEquals(player, PlayerStylePref.style)
                    assertEquals(background, PlayerBackdropPref.style)
                    assertEquals(before, store.all - StudioLayoutPref.KEY)
                }
            }
        }
    }

    @Test fun changingBaseChoicesDuringStudioRestoresTheLatestChoicesNotAnOldSnapshot() {
        HomeLayoutPref.set(app, HomeLayout.APERTURE)
        PlayerStylePref.set(app, PlayerStyle.ORIGINAL)
        StudioLayoutPref.set(app, true)
        HomeLayoutPref.set(app, HomeLayout.PRISM)
        PreviousHomeLayoutPref.set(app, true)
        PlayerStylePref.set(app, PlayerStyle.FULL_BLEED)
        Spotless13LookPref.set(app, true)
        assertEquals(StudioRoute.HOME_AND_MUSIC_PLAYER, ready.route(Look.IMMERSIVE, 390, 844, true))
        StudioLayoutPref.set(app, false)
        assertEquals(StudioRoute.EXISTING, ready.route(Look.IMMERSIVE, 390, 844, true))
        assertTrue(Spotless13LookPref.on)
        assertTrue(PreviousHomeLayoutPref.on)
        PreviousHomeLayoutPref.set(app, false)
        assertEquals(HomeLayout.PREVIOUS, Spotless13LookPref.homeLayout(HomeLayoutPref.current))
        Spotless13LookPref.set(app, false)
        assertEquals(HomeLayout.PRISM, Spotless13LookPref.homeLayout(HomeLayoutPref.current))
        assertEquals(PlayerStyle.FULL_BLEED, PlayerStylePref.style)
    }

    @Test fun olderBackupWithoutStudioCannotTurnTheOverlayOnOrOff() {
        val legacy = """{"app":"sonnet","version":1,"prefs":{"settings_prefs":{"spotless_13_look":true}}}"""
        for (on in listOf(false, true)) {
            StudioLayoutPref.set(app, on)
            SettingsBackup.apply(app, legacy)
            StudioLayoutPref.init(app)
            assertEquals(on, StudioLayoutPref.requested)
            assertTrue(Spotless13LookPref.on)
        }
    }

    @Test fun settingsImportRehydratesBothValuesAndRejectsMalformedInputBeforeWriting() {
        StudioLayoutPref.set(app, true)
        val on = SettingsBackup.export(app).json
        StudioLayoutPref.set(app, false)
        val off = SettingsBackup.export(app).json
        SettingsBackup.apply(app, on)
        assertTrue(StudioLayoutPref.requested)
        SettingsBackup.apply(app, off)
        assertFalse(StudioLayoutPref.requested)
        val before = store.all.toMap()
        for (bad in listOf("\"true\"", "1", "null", "{}", "[]")) {
            assertThrows(IllegalArgumentException::class.java) {
                SettingsBackup.apply(app, """{"app":"sonnet","version":1,"prefs":{"settings_prefs":{
                    "spotless_13_look":true,"spotless_studio_layout":$bad}}}""")
            }
            assertEquals(before, store.all)
            assertFalse(StudioLayoutPref.requested)
        }
    }
}
