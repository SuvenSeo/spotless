/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.screens.SettingsSearch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class FluidMotionSwitchTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = RuntimeEnvironment.getApplication()
    private val store get() = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    @org.junit.Before fun everySetting() = com.music.spotui.data.preferences.SettingsEssentialsPref.set(context, false)

    @After fun clean() {
        com.music.spotui.data.preferences.SettingsEssentialsPref.set(context, true)
        FluidMotionPref.set(context, true)
        store.edit().remove("fluid_motion").commit()
    }

    @Test fun missingAndMalformedPreferencesAreOnAndOffIsKept() {
        store.edit().remove("fluid_motion").commit()
        assertTrue(FluidMotionPref.read(context))
        store.edit().putString("fluid_motion", "false").commit()
        assertTrue(FluidMotionPref.read(context))
        FluidMotionPref.init(context)
        assertTrue(FluidMotionPref.on)
        store.edit().putBoolean("fluid_motion", false).commit()
        FluidMotionPref.init(context)
        assertFalse(FluidMotionPref.on)
    }

    @Test fun displaySwitchChangesLivePolicyAndAndroidReduceMotionOverridesIt() {
        FluidMotionPref.set(context, false)
        val showSettings = mutableStateOf(true)
        val reduced = mutableStateOf(false)
        rule.setContent {
            val nav = rememberNavController()
            CompositionLocalProvider(LocalReduceMotion provides reduced.value) {
                LayoutChecks.host {
                    if (showSettings.value) ImmersiveSettingsScreen(nav)
                    else Text(if (rememberFluidMotion()) "enhanced" else "baseline")
                }
            }
        }
        rule.onNodeWithText(context.getString(R.string.settings_section_display)).performClick()
        rule.onNodeWithTag("spotless_display_settings_list").performScrollToKey("group:display")
        rule.onNodeWithText(context.getString(R.string.settings_fluid_motion_title))
            .performScrollTo().assertIsOff().performClick().assertIsOn()
        rule.runOnIdle {
            assertTrue(FluidMotionPref.read(context))
            showSettings.value = false
        }
        rule.onNodeWithText("enhanced").assertExists()
        rule.runOnIdle { reduced.value = true }
        rule.onNodeWithText("baseline").assertExists()
        rule.runOnIdle {
            assertTrue(FluidMotionPref.read(context))
            reduced.value = false
            FluidMotionPref.set(context, false)
        }
        rule.onNodeWithText("baseline").assertExists()
    }

    @Test fun settingsSearchFindsOneSwitchInDisplay() {
        val title = R.string.settings_fluid_motion_title
        val results = SettingsSearch.search(SettingsSearch.immersive, context.getString(title)) { context.getString(it) }
        assertEquals("Display", results.single { it.title == title }.place)
    }
}
