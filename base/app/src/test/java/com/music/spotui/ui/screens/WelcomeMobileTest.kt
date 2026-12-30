/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.screens

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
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
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h891dp-xhdpi", application = Application::class)
class WelcomeMobileTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun entryButtonsUseTheirOwnActions() {
        compose.mainClock.autoAdvance = false
        var openedLogin = 0
        var openedAbout = 0
        compose.setContent {
            WelcomePhoneContent(animate = false, reduced = true, onLogin = { openedLogin++ }, onAbout = { openedAbout++ })
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("What is Spotless?").performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(1, openedAbout)
            assertEquals(0, openedLogin)
        }
        compose.onNodeWithText("Continue with Spotify").performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(1, openedAbout)
            assertEquals(1, openedLogin)
        }
    }

    @Test
    fun fluidEntranceNeverBlocksEitherActionOrChangesTheirSize() {
        compose.mainClock.autoAdvance = false
        var logins = 0
        var about = 0
        compose.setContent {
            WelcomePhoneContent(animate = true, reduced = false, onLogin = { logins++ }, onAbout = { about++ }, fluid = true)
        }
        compose.mainClock.advanceTimeBy(80)
        val login = compose.onNodeWithText("Continue with Spotify")
        val info = compose.onNodeWithText("What is Spotless?")
        val loginSize = login.fetchSemanticsNode().boundsInRoot
        val infoSize = info.fetchSemanticsNode().boundsInRoot
        login.performSemanticsAction(SemanticsActions.OnClick)
        info.performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(600)
        assertEquals(loginSize.height, login.fetchSemanticsNode().boundsInRoot.height, 0.1f)
        assertEquals(loginSize.width, login.fetchSemanticsNode().boundsInRoot.width, 0.1f)
        assertEquals(infoSize.height, info.fetchSemanticsNode().boundsInRoot.height, 0.1f)
        assertEquals(infoSize.width, info.fetchSemanticsNode().boundsInRoot.width, 0.1f)
        compose.runOnIdle {
            assertEquals(1, logins)
            assertEquals(1, about)
        }
    }

    @Test
    fun marqueeRunsOnlyWhenControlsAreVisibleAndMotionIsAllowed() {
        for (flags in 0..15) {
            val active = welcomeMotionActive(
                visible = flags and 1 != 0,
                reduced = flags and 2 != 0,
                aboutOpen = flags and 4 != 0,
                resumed = flags and 8 != 0,
            )
            assertEquals(flags == 9, active)
        }
    }

    @Test
    fun coverPhaseWrapsAfterCompleteCycleAndAlternatesDirection() {
        val start = 0.47f
        assertEquals(start, welcomeMarqueePhase(0f, start, reversing = false), 0.0001f)
        assertEquals(start, welcomeMarqueePhase(1f, start, reversing = false), 0.0001f)
        assertEquals(start, welcomeMarqueePhase(1f, start, reversing = true), 0.0001f)
        assertTrue(welcomeMarqueePhase(0.1f, start, reversing = false) > start)
        assertTrue(welcomeMarqueePhase(0.1f, start, reversing = true) < start)
        assertTrue(welcomeMarqueePhase(0.9f, start, reversing = true) in 0f..<1f)
    }
}
