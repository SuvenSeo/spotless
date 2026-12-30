/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.music.spotui.ui.immersive.shell.FloatingTabBar
import com.music.spotui.ui.immersive.shell.GlassPillMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class HomeTabMotionTest {
    @get:Rule val rule = createComposeRule()

    @Test fun addedTabAppearsWithoutReselectingHomeOrChangingLabels() {
        val radio = mutableStateOf(false)
        rule.setContent {
            val items = if (radio.value) listOf("Home", "Library", "Radio") else listOf("Home", "Library")
            FloatingTabBar(selectedTabKey = "Home", reduceMotion = true, contentKey = "Home" to true) {
                items.forEach { title -> tab(title, { Text(title) }, {}, {}) }
            }
        }
        rule.onNodeWithText("Radio").assertDoesNotExist()
        rule.runOnIdle { radio.value = true }
        rule.onNodeWithText("Radio").assertIsDisplayed()
        rule.runOnIdle { radio.value = false }
        rule.onNodeWithText("Radio").assertDoesNotExist()
    }

    @Test fun reducedMotionFollowsTheFingerDirectlyAndCancelsFlat() {
        lateinit var pill: GlassPillMotion
        rule.setContent {
            val scope = rememberCoroutineScope()
            pill = remember { GlassPillMotion(scope, 0) }
        }
        rule.runOnIdle {
            pill.reduceMotion = true
            pill.stepDp = 90f
            pill.startDrag()
            pill.dragTo(.76f)
            assertTrue(pill.isFlat)
            assertEquals(.76f, pill.position, 0f)
            assertEquals(0f, pill.material, 0f)
            assertEquals(0f, pill.deviation, 0f)
            pill.release(0)
            assertEquals(0f, pill.position, 0f)
            pill.animateTo(1)
            assertEquals(1f, pill.position, 0f)
            assertTrue(pill.isFlat)
        }
    }
}
