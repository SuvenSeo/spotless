/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.myspoti.engine.R
import com.music.spotui.data.preferences.AdaptiveLiquidGlassPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.immersive.shell.LiquidGlassAvailability
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.screens.SettingsSearch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class AdaptiveLiquidGlassSettingsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app get() = rule.activity.applicationContext

    @After fun reset() {
        rule.runOnUiThread {
            AdaptiveLiquidGlassPref.set(app, true)
            TransparencyPref.set(app, Transparency.GLASS)
            Spotless13LookPref.set(app, false)
            com.music.spotui.data.DataSaver.setOfflineMode(false)
        }
    }

    @Test fun switchChangesOnlyTheOpticsAndRememberedChoice() {
        val reduce = mutableStateOf(false)
        rule.runOnUiThread {
            com.music.spotui.data.DataSaver.setOfflineMode(true)
            AdaptiveLiquidGlassPref.set(app, true)
            TransparencyPref.set(app, Transparency.GLASS)
            Spotless13LookPref.set(app, false)
        }
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduce.value) { AdaptiveLiquidGlassRow() }
        }
        val title = app.getString(R.string.settings_adaptive_liquid_glass_title)
        val node = rule.onNodeWithText(title)
        node.assertIsEnabled().assertIsOn().performClick()
        node.assertIsOff()
        rule.runOnIdle { assertEquals(Transparency.GLASS, TransparencyPref.current) }
        for (material in listOf(Transparency.FROSTED, Transparency.SOLID)) {
            rule.runOnUiThread { TransparencyPref.set(app, material) }
            node.assertIsNotEnabled().assertIsOff()
        }
        rule.runOnUiThread { TransparencyPref.set(app, Transparency.GLASS) }
        node.assertIsEnabled().assertIsOff().performClick()
        node.assertIsOn()
        // "Remove animations" leaves still glass alone.
        rule.runOnUiThread { reduce.value = true }
        node.assertIsEnabled().assertIsOn()
        rule.runOnUiThread { reduce.value = false; Spotless13LookPref.set(app, true) }
        node.assertIsNotEnabled().assertIsOn()
    }

    @Test fun searchableDisplayPathAndLegacySdkFallbackAreExplicit() {
        val results = SettingsSearch.search(SettingsSearch.immersive, "Liquid Glass", app::getString)
        assertEquals("Display", results.single { it.title == R.string.settings_adaptive_liquid_glass_title }.place)
        assertEquals(
            AdaptiveGlassSetting.UNSUPPORTED,
            adaptiveGlassSetting(Transparency.GLASS, false, LiquidGlassAvailability.AVAILABLE, sdk = 32),
        )
    }
}
