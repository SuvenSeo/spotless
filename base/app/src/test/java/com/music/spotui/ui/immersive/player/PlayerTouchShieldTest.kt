/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerTouchShieldTest {
    @get:Rule val rule = createComposeRule()

    @Test fun transparentPlayerAreaBlocksTapsToThePageButNotToPlayerControls() {
        var pageTaps = 0
        var playerTaps = 0
        rule.setContent {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().clickable { pageTaps++ })
                Box(Modifier.fillMaxSize().playerTouchShield()) {
                    Box(Modifier.align(Alignment.Center).size(72.dp).clickable { playerTaps++ })
                }
            }
        }
        rule.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * .15f, height * .5f)) }
        rule.onRoot().performTouchInput { click(center) }
        rule.runOnIdle {
            assertEquals(0, pageTaps)
            assertEquals(1, playerTaps)
        }
    }
}
