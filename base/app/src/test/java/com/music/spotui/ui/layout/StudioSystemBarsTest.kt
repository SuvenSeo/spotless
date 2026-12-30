/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import com.music.spotui.ui.components.ClearSystemBars
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StudioSystemBarsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun darkAndLightPlayersRestoreTheVisiblePageThenTheActivitiesOwnBars() {
        val home = mutableStateOf(true)
        val player = mutableStateOf(false)
        val lightHome = mutableStateOf(true)
        val lightPlayer = mutableStateOf(false)
        rule.runOnUiThread {
            val window = rule.activity.window
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = true
        }
        fun assertIcons(status: Boolean, navigation: Boolean) = rule.runOnIdle {
            val window = rule.activity.window
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            assertEquals(status, controller.isAppearanceLightStatusBars)
            assertEquals(navigation, controller.isAppearanceLightNavigationBars)
        }
        rule.setContent {
            if (home.value) ClearSystemBars(darkIcons = lightHome.value)
            if (player.value) ClearSystemBars(darkIcons = lightPlayer.value)
        }
        assertIcons(true, true)
        rule.runOnIdle { player.value = true }
        assertIcons(false, false)
        rule.runOnIdle { player.value = false }
        assertIcons(true, true)

        // A light Studio player above dark legacy content must restore in the opposite direction,
        // including if the underlying screen changes appearance while covered.
        rule.runOnIdle { lightPlayer.value = true; player.value = true }
        rule.runOnIdle { lightHome.value = false }
        assertIcons(true, true)
        rule.runOnIdle { player.value = false }
        assertIcons(false, false)
        rule.runOnIdle { home.value = false }
        assertIcons(false, true)
    }
}
