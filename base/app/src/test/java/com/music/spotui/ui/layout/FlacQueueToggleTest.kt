/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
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
class FlacQueueToggleTest {
    @get:Rule val rule = createComposeRule()

    @Test fun playbackSwitchIsOptInPersistentAndInertOutsideFlacOnly() {
        val ctx = RuntimeEnvironment.getApplication()
        val playback = ctx.getString(R.string.settings_section_playback)
        val only = ctx.getString(R.string.flac_only_title)
        val skip = ctx.getString(R.string.flac_skip_unavailable_title)
        StrictLosslessPref.init(ctx)
        assertFalse(StrictLosslessPref.skipUnavailableEnabled)
        rule.setContent {
            val nav = rememberNavController()
            LayoutChecks.host { ImmersiveSettingsScreen(nav) }
        }
        fun reveal(label: String) {
            rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(label))
        }
        try {
            rule.onNodeWithText(playback).performClick()
            reveal(only)
            rule.onNodeWithText(skip).assertDoesNotExist()
            rule.onNodeWithText(only).assertIsOff().performClick()
            reveal(skip)
            rule.onNodeWithText(skip).assertIsOff().performClick()
            rule.onNodeWithText(skip).assertIsOn()
            rule.runOnIdle {
                StrictLosslessPref.init(ctx)
                assertTrue(StrictLosslessPref.skipUnavailable)
            }
            reveal(only)
            rule.onNodeWithText(only).performClick()
            rule.onNodeWithText(skip).assertDoesNotExist()
            rule.runOnIdle { assertFalse(StrictLosslessPref.skipUnavailable) }
            rule.onNodeWithText(only).performClick()
            reveal(skip)
            rule.onNodeWithText(skip).assertIsOn().performClick()
            rule.runOnIdle {
                StrictLosslessPref.init(ctx)
                assertTrue(StrictLosslessPref.onlyOn)
                assertFalse(StrictLosslessPref.skipUnavailable)
            }
        } finally {
            rule.runOnIdle {
                StrictLosslessPref.setSkipUnavailable(ctx, false)
                StrictLosslessPref.setOnly(ctx, false)
            }
        }
    }
}
