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
class LaunchAnimationPrefTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val settings get() = app.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    @After fun restore() {
        settings.edit().remove(LaunchAnimationPref.KEY).commit()
        LaunchAnimationPref.init(app)
    }

    @Test fun missingOrMalformedPreferencePreservesTheExistingIntro() {
        restore()
        assertTrue(LaunchAnimationPref.on)
        settings.edit().putString(LaunchAnimationPref.KEY, "false").commit()
        LaunchAnimationPref.init(app)
        assertTrue(LaunchAnimationPref.on)
    }

    @Test fun disabledPersistsAndBackupRestoresItEvenWithoutAPreexistingKey() {
        LaunchAnimationPref.set(app, false)
        LaunchAnimationPref.init(app)
        assertFalse(LaunchAnimationPref.on)
        val export = SettingsBackup.export(app)
        restore()
        assertTrue(LaunchAnimationPref.on)
        SettingsBackup.apply(app, export.json)
        assertFalse(LaunchAnimationPref.on)
        assertEquals(false, settings.all[LaunchAnimationPref.KEY])
        LaunchAnimationPref.set(app, true)
        LaunchAnimationPref.init(app)
        assertTrue(LaunchAnimationPref.on)
    }

    @Test fun settingsSearchSurfacesTheSameChoiceInBothLooks() {
        assertTrue(SettingsSearch.immersive.any { it.title == R.string.settings_launch_animation_title && it.place == "Display" })
        assertTrue(SettingsSearch.classic.any { it.title == R.string.settings_launch_animation_title && it.place == "4" })
    }
}
