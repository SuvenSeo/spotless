/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import app.myspoti.engine.R
import com.music.spotui.data.settings.SettingsBackup
import com.music.spotui.ui.screens.SettingsSearch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class Spotless13LookPrefTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val store get() = app.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    @After fun reset() {
        Spotless13LookPref.set(app, false)
        HomeLayoutPref.set(app, HomeLayout.CURRENT)
        store.edit().remove("spotless_13_look").remove("home_layout").remove("home_layout_last_modern")
            .remove("previous_home_layout").commit()
    }

    @Test fun missingOrMalformedSettingUsesCurrentLook() {
        store.edit().remove("spotless_13_look").commit()
        Spotless13LookPref.init(app)
        assertFalse(Spotless13LookPref.on)
        store.edit().putString("spotless_13_look", "true").commit()
        Spotless13LookPref.init(app)
        assertFalse(Spotless13LookPref.on)
    }

    @Test fun appearanceOverrideNeverRewritesTheSavedLayoutOrHomeOnlySwitch() {
        for (layout in HomeLayout.entries) {
            HomeLayoutPref.set(app, layout)
            val before = store.all - "spotless_13_look"
            Spotless13LookPref.set(app, true)
            Spotless13LookPref.init(app)
            assertTrue(Spotless13LookPref.on)
            assertEquals(HomeLayout.PREVIOUS, Spotless13LookPref.homeLayout(HomeLayoutPref.current))
            assertEquals(layout == HomeLayout.PREVIOUS, PreviousHomeLayoutPref.on)
            assertEquals(before, store.all - "spotless_13_look")
            Spotless13LookPref.set(app, false)
            assertEquals(layout, Spotless13LookPref.homeLayout(HomeLayoutPref.current))
            assertEquals(before, store.all - "spotless_13_look")
        }
    }

    @Test fun backupRestoresTheAppearanceSwitchAndSearchFindsItOnlyInImmersive() {
        Spotless13LookPref.set(app, true)
        val snapshot = SettingsBackup.export(app)
        Spotless13LookPref.set(app, false)
        SettingsBackup.apply(app, snapshot.json)
        assertTrue(Spotless13LookPref.on)
        assertTrue(SettingsSearch.immersive.any {
            it.title == R.string.settings_spotless_13_look_title && it.place == "Display"
        })
        assertFalse(SettingsSearch.classic.any { it.title == R.string.settings_spotless_13_look_title })
    }
}
