/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.screens.WelcomePhoneContent
import org.junit.Assert.assertEquals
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
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
class SettingsVisualAuditTest {
    @get:Rule val rule = createComposeRule()
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test fun sourceNameRetainsInkAcrossDarkToLight() = sourceLook(ThemeMode.DARK, ThemeMode.LIGHT)
    @Test fun sourceNameRetainsInkAcrossLightToDark() = sourceLook(ThemeMode.LIGHT, ThemeMode.DARK)

    private fun sourceLook(before: ThemeMode, after: ThemeMode) {
        ThemeModePref.set(ctx, before)
        lateinit var back: OnBackPressedDispatcher
        rule.setContent {
            CompositionLocalProvider(LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides true) {
                back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                LayoutChecks.host { ImmersiveSettingsScreen(rememberNavController()) }
            }
        }
        openPlaybackAndCheckLabel()
        rule.runOnIdle { back.onBackPressed() }
        rule.runOnIdle { ThemeModePref.set(ctx, after) }
        openPlaybackAndCheckLabel()
    }

    private fun openPlaybackAndCheckLabel() {
        rule.onNodeWithText(ctx.getString(R.string.settings_section_playback), useUnmergedTree = false)
            .assertIsDisplayed().performClick()
        val name = ctx.getString(R.string.sources_flac_name)
        rule.waitUntil(12000) { rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        val actual = rule.onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        var min = 1f
        var max = 0f
        for (y in actual.top.toInt().coerceAtLeast(0) until actual.bottom.toInt().coerceAtMost(bitmap.height))
            for (x in actual.left.toInt().coerceAtLeast(0) until actual.right.toInt().coerceAtMost(bitmap.width)) {
                val luma = Color(bitmap.getPixel(x, y)).luminance()
                min = minOf(min, luma)
                max = maxOf(max, luma)
            }
        val ratio = (max + .05f) / (min + .05f)
        assertTrue("No visible label ink or insufficient contrast: $ratio", ratio >= 4.5f)
    }

    @Test @Config(qualifiers = "w740dp-h360dp-land-xhdpi", fontScale = 1.7f)
    fun welcomeEntryControlsFitShortWideWindow() {
        var login = 0
        var about = 0
        rule.setContent {
            LayoutChecks.host { WelcomePhoneContent(false, true, { login++ }, { about++ }) }
        }
        rule.onNodeWithText(ctx.getString(R.string.welcome_intro_continue)).assertIsDisplayed()
            .performTouchInput { click(center) }
        rule.onNodeWithText(ctx.getString(R.string.welcome_intro_about)).assertIsDisplayed()
            .performTouchInput { click(center) }
        assertEquals(1, login)
        assertEquals(1, about)
    }
}
