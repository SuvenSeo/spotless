/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.music.spotui.data.DataSaver
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.StudioLayoutPref
import com.music.spotui.di.Graph
import com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer
import com.music.spotui.ui.immersive.player.ImmersivePlayerOverlay
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.Routes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercise the actual overlay and AndroidX dispatcher, over a route the second Back could pop. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
class PlayerBackOwnershipTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dispatcher get() = rule.activity.onBackPressedDispatcher
    private val mini get() = rule.onNodeWithTag("spotless_mini_player")
    private val player get() = rule.onNodeWithTag("spotless_player")
    private val underPlayer = "Library is still here"
    private val reduced = mutableStateOf(false)

    @After fun finish() = rule.runOnUiThread {
        PlayerSheet.close()
        PlayerSheet.covering.value = false
        Graph.currentSongState.updateSongState("", "", "", false, 0, 0, "")
    }

    @Test fun fullBleedWithFluidOffDoesNotLeakSecondBack() =
        keepRouteWhenDismissing(fluid = false, style = PlayerStyle.FULL_BLEED)

    @Test fun originalWithFluidOnDoesNotLeakSecondBack() =
        keepRouteWhenDismissing(fluid = true, style = PlayerStyle.ORIGINAL)

    @Test fun reduceMotionAppliesToPredictiveProgressCancelAndCommit() {
        mount(fluid = true, style = PlayerStyle.FULL_BLEED, reduce = true)
        mini.performClick()
        player.assertIsDisplayed()
        val top = player.fetchSemanticsNode().boundsInRoot.top
        for (fraction in listOf(0.25f, 0.50f, 0.75f)) {
            rule.runOnUiThread {
                dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 430f, 0f, BackEventCompat.EDGE_LEFT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(300f, 430f, fraction, BackEventCompat.EDGE_LEFT))
            }
            assertEquals(top, player.fetchSemanticsNode().boundsInRoot.top, .001f)
            rule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
            player.assertIsDisplayed()
            assertTrue(rule.runOnIdle { PlayerSheet.open.value })
        }
        pressBack()
        player.assertDoesNotExist()
        rule.onNodeWithText(underPlayer).assertIsDisplayed()
    }

    @Test fun aSecondTapOnTheMiniCannotHitAnInvisibleHandle() {
        mount(fluid = true, style = PlayerStyle.FULL_BLEED)
        // Let native drawing populate the actual mini artwork layer before opening.
        rule.onRoot().captureToImage()
        val seat = mini.fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        try {
            repeat(3) {
                rule.onRoot().performTouchInput { click(seat) }
                repeat(2) {
                    rule.mainClock.advanceTimeByFrame()
                    rule.waitForIdle()
                }
                assertTrue("Invisible dismiss control intercepted the mini tap", rule.runOnIdle { PlayerSheet.open.value })
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        player.assertIsDisplayed()
    }

    @Test fun theHalfStopOpensGrowsAndClosesWithBack() {
        mount(fluid = true, style = PlayerStyle.FULL_BLEED)
        val half = rule.onNodeWithTag("spotless_half_player")
        rule.runOnUiThread { PlayerSheet.showHalf() }
        half.assertIsDisplayed()
        assertTrue(rule.runOnIdle { PlayerSheet.open.value && PlayerSheet.half.value })
        rule.runOnUiThread { PlayerSheet.showFromGesture() }
        half.assertDoesNotExist()
        player.assertIsDisplayed()
        rule.runOnUiThread { PlayerSheet.showHalf() }
        half.assertIsDisplayed()
        pressBack()
        player.assertDoesNotExist()
        assertFalse(rule.runOnIdle { PlayerSheet.half.value })
        rule.onNodeWithText(underPlayer).assertIsDisplayed()
    }

    private fun keepRouteWhenDismissing(fluid: Boolean, style: PlayerStyle) {
        mount(fluid, style)
        mini.performClick()
        player.assertIsDisplayed()
        rule.mainClock.autoAdvance = false
        try {
            pressBack()
            repeat(8) {
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
            }
            // When the second Back arrives the overlay really is still visible/present.
            player.assertExists()
            pressBack()
        } finally {
            rule.mainClock.autoAdvance = true
        }
        player.assertDoesNotExist()
        rule.onNodeWithText(underPlayer).assertIsDisplayed()
        assertFalse(rule.activity.isFinishing)
    }

    private fun pressBack() = rule.runOnUiThread { dispatcher.onBackPressed() }

    private fun mount(fluid: Boolean, style: PlayerStyle, reduce: Boolean = false) {
        rule.runOnUiThread {
            val context = rule.activity.applicationContext
            reduced.value = reduce
            LookPref.set(context, Look.IMMERSIVE)
            FluidMotionPref.set(context, fluid)
            PlayerStylePref.set(context, style)
            StudioLayoutPref.set(context, false)
            Spotless13LookPref.set(context, false)
            DataSaver.setOfflineMode(true)
            Graph.currentSongState.updateSongState("", "A local player test", "Spotless QA", false, 1, 0, "")
        }
        rule.setContent {
            val nav = rememberNavController()
            CompositionLocalProvider(LocalReduceMotion provides reduced.value) {
                LayoutChecks.host {
                    Box(Modifier.fillMaxSize()) {
                        NavHost(nav, startDestination = Routes.Home.route) {
                            composable(Routes.Home.route) { Text("Home") }
                            composable(Routes.Library.route) { Text(underPlayer) }
                        }
                        ImmersiveMiniPlayer(Modifier.align(Alignment.BottomCenter))
                        ImmersivePlayerOverlay(nav)
                    }
                }
            }
            LaunchedEffect(nav) { nav.navigate(Routes.Library.route) }
        }
        rule.onNodeWithText(underPlayer).assertIsDisplayed()
        mini.assertIsDisplayed()
    }
}
