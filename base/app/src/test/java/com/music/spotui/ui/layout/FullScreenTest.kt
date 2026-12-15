/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.content.res.Configuration
import android.graphics.Insets
import android.graphics.Rect
import android.view.DisplayCutout
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.FullScreenPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.ui.components.installPhoneFullScreen
import com.music.spotui.ui.components.phoneSidePadding
import com.music.spotui.ui.components.safeTopPadding
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.immersive.shell.ImmersiveBarInsets
import com.music.spotui.ui.immersive.shell.ImmersiveTopBarContentHeight
import com.music.spotui.ui.immersive.shell.immersiveTopBarHeight
import com.music.spotui.ui.screens.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class FullScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun install(tv: Boolean = false) {
        rule.runOnUiThread {
            val activity = rule.activity
            LookPref.set(activity, Look.IMMERSIVE)
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
            activity.window.insetsController!!.show(WindowInsets.Type.systemBars())
            activity.installPhoneFullScreen(tv)
        }
    }

    private fun assertBars(visible: Boolean) {
        rule.runOnIdle {
            val window = rule.activity.window
            val insets = window.decorView.rootWindowInsets
            assertEquals(visible, insets.isVisible(WindowInsets.Type.statusBars()))
            assertTrue(insets.isVisible(WindowInsets.Type.navigationBars()))
            assertEquals(
                if (visible) WindowInsetsController.BEHAVIOR_DEFAULT else WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
                window.insetsController!!.systemBarsBehavior,
            )
        }
    }

    @Test fun displayToggleAppliesImmediatelyAndPersistsBothChoices() {
        val ctx = rule.activity
        assertTrue(FullScreenPref.read(ctx))
        val label = ctx.getString(R.string.settings_full_screen_title)
        for (query in listOf(label, "status bar")) {
            val hit = SettingsSearch.search(SettingsSearch.immersive, query, ctx::getString)
            assertEquals("Display", hit.single { it.title == R.string.settings_full_screen_title }.place)
        }
        install()
        rule.setContent { LayoutChecks.host { ImmersiveSettingsScreen(rememberNavController()) } }
        assertBars(visible = false)
        rule.onNodeWithText(ctx.getString(R.string.settings_section_display)).performClick()
        rule.onNodeWithTag("spotless_display_settings_list").performScrollToKey("group:display")
        val toggle = rule.onNodeWithText(label)
        toggle.performScrollTo().assertIsOn().performClick()
        toggle.assertIsOff()
        assertFalse(FullScreenPref.read(ctx))
        assertBars(visible = true)
        toggle.performClick()
        toggle.assertIsOn()
        assertTrue(FullScreenPref.read(ctx))
        assertBars(visible = false)
    }

    @Test fun resumingAndChangingWindowModeRestoreOnlyTheRequestedBar() {
        install()
        assertBars(visible = false)
        val scenario = rule.activityRule.scenario
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.onActivity { it.window.insetsController!!.show(WindowInsets.Type.statusBars()) }
        scenario.moveToState(Lifecycle.State.RESUMED)
        assertBars(visible = false)
        fun multiWindow(active: Boolean) = rule.runOnIdle {
            val activity = rule.activity
            shadowOf(activity).setInMultiWindowMode(active)
            activity.onConfigurationChanged(Configuration(activity.resources.configuration))
        }
        multiWindow(true)
        assertBars(visible = true)
        multiWindow(false)
        assertBars(visible = false)
    }

    @Test fun tvKeepsBothBars() {
        install(tv = true)
        assertBars(visible = true)
    }

    @Test fun controlsAvoidTheCameraButtonsAndKeyboardWithoutASpacerOnPlainDisplays() {
        lateinit var host: View
        var headroom = 0.dp
        rule.setContent {
            host = LocalView.current
            headroom = immersiveTopBarHeight() - ImmersiveTopBarContentHeight
            Box(Modifier.fillMaxSize().phoneSidePadding()) {
                Box(Modifier.safeTopPadding().size(52.dp).testTag("header"))
                Box(Modifier.align(Alignment.BottomEnd).windowInsetsPadding(ImmersiveBarInsets).size(52.dp).testTag("tabs"))
                Box(Modifier.align(Alignment.BottomStart).navigationBarsPadding().imePadding().size(52.dp).testTag("input"))
            }
        }
        fun insets(left: Int = 0, top: Int = 0, right: Int = 0, buttons: Int = 0, keyboard: Int = 0, clock: Int = 0) {
            rule.runOnIdle {
                val camera = DisplayCutout(Insets.of(left, top, 0, 0),
                    if (left > 0) Rect(0, 100, left, 150) else null,
                    if (top > 0) Rect(520, 0, 560, top) else null, null, null)
                host.dispatchApplyWindowInsets(
                    WindowInsets.Builder()
                        .setDisplayCutout(camera)
                        .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, clock, 0, 0))
                        .setVisible(WindowInsets.Type.statusBars(), clock > 0)
                        .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, right, buttons))
                        .setInsets(WindowInsets.Type.tappableElement(), Insets.of(0, 0, right, buttons))
                        .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboard))
                        .setVisible(WindowInsets.Type.ime(), keyboard > 0)
                        .build(),
                )
            }
            rule.waitForIdle()
        }
        fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val window = LayoutChecks.root(rule).size
        insets()
        assertEquals(0f, bounds("header").top, 1f)
        insets(top = 84, buttons = 144)
        assertEquals(84f, bounds("header").top, 1f)
        assertEquals(84f, with(rule.density) { headroom.toPx() }, 1f)
        assertEquals(window.height - 144f, bounds("tabs").bottom, 1f)
        insets(top = 84, clock = 108, keyboard = 810, buttons = 144)
        assertEquals(108f, bounds("header").top, 1f)
        assertEquals(window.height - 810f, bounds("input").bottom, 1f)
        insets(left = 96, right = 144)
        assertEquals(96f, bounds("header").left, 1f)
        assertEquals(window.width - 144f, bounds("tabs").right, 1f)
    }
}
