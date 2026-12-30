/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.EqualizerPref
import com.music.spotui.data.preferences.TransitionPref
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.screens.SettingsSearch
import java.util.Locale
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
class SmoothTransitionsSettingsTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val title get() = app.getString(R.string.settings_smooth_transitions_title)
    private val toggle get() = rule.onNodeWithText(title)

    private fun revealSwitch() {
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(title))
        rule.onAllNodesWithText(title).assertCountEquals(1)
        toggle.assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
    }

    @Test fun playbackHasOneSwitchAndLeavesAudioControlsAlone() {
        val previous = TransitionPref.smooth
        val silence = EqualizerPref.skipSilence
        val loudness = EqualizerPref.loudness
        val speed = EqualizerPref.speed
        try {
            rule.runOnIdle {
                TransitionPref.setSmooth(app, false)
                EqualizerPref.setSkipSilence(app, true)
                EqualizerPref.setLoudness(app, true)
            }
            rule.setContent { LayoutChecks.host { ImmersiveSettingsScreen(rememberNavController()) } }
            rule.onNodeWithText(app.getString(R.string.settings_transitions_title)).assertDoesNotExist()
            toggle.assertDoesNotExist()
            rule.onNodeWithText(app.getString(R.string.settings_section_playback)).performClick()
            revealSwitch()
            val blocked = app.getString(R.string.settings_smooth_transitions_blocked)
            rule.onNodeWithText(blocked).assertDoesNotExist()
            toggle.assertIsOff().performClick().assertIsOn()
            rule.runOnIdle { assertTrue(TransitionPref.smooth) }
            rule.onNodeWithText(blocked).assertExists()
            listOf(R.string.settings_automix_intro_title, R.string.settings_automix_title,
                R.string.settings_crossfade_title, R.string.settings_gapless_title,
                R.string.settings_automix_style, R.string.settings_automix_tempo).forEach {
                rule.onNodeWithText(app.getString(it)).assertDoesNotExist()
            }
            toggle.performClick().assertIsOff()
            rule.onNodeWithText(blocked).assertDoesNotExist()
            rule.runOnIdle {
                assertFalse(TransitionPref.smooth)
                assertTrue(EqualizerPref.skipSilence)
                assertTrue(EqualizerPref.loudness)
                assertEquals(speed, EqualizerPref.speed, 0f)
            }
        } finally {
            rule.runOnIdle {
                TransitionPref.setSmooth(app, previous)
                EqualizerPref.setSkipSilence(app, silence)
                EqualizerPref.setLoudness(app, loudness)
            }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    fun oldSearchTermReachesTheSameLiveSwitchAtLargeText() {
        val previous = TransitionPref.smooth
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                LayoutChecks.host { ImmersiveSettingsScreen(rememberNavController()) }
            }
        }
        try {
            rule.onNodeWithContentDescription(app.getString(R.string.settings_search)).performClick()
            rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)).performTextInput("AutoMix")
            rule.onNodeWithText(title).performClick()
            revealSwitch()
            rule.runOnIdle { TransitionPref.setSmooth(app, true) }
            toggle.assertIsOn().performClick().assertIsOff()
            rule.runOnIdle { assertFalse(TransitionPref.smooth) }
        } finally {
            rule.runOnIdle { TransitionPref.setSmooth(app, previous) }
        }
    }

    @Test fun namesAndLegacySearchesResolveToOnePlaybackResultInEachLocale() {
        for (language in listOf("en", "ta", "hi")) {
            val ctx = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(language))
            })
            val localized = ctx.getString(R.string.settings_smooth_transitions_title)
            if (language != "en") assertFalse(localized == "Smooth transitions")
            for (query in listOf(localized, "AutoMix", "Crossfade", "Transitions")) {
                val hits = SettingsSearch.search(SettingsSearch.immersive, query) { ctx.getString(it) }
                assertEquals(listOf(R.string.settings_smooth_transitions_title), hits.map { it.title })
                assertEquals("Playback", hits.single().place)
            }
        }
    }
}
