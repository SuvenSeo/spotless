/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.immersive.ImmersiveIdentity
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.navigation.Routes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w600dp-h900dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
class Spotless13ShellTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun reset() {
        Spotless13LookPref.set(app, false)
    }

    @Test fun likedArtworkFollowsTheSwitchInBothDirections() {
        Spotless13LookPref.set(app, false)
        val modern = ImmersiveIdentity.LikedSleeve
        assertEquals(Color(0xFF8C2A4A), ImmersiveIdentity.LikedTint)
        Spotless13LookPref.set(app, true)
        assertEquals(
            Brush.linearGradient(listOf(Color(0xFF450AF5), Color(0xFF8E8EE5), Color(0xFFC4EFD9))),
            ImmersiveIdentity.LikedSleeve,
        )
        assertEquals(Color(0xFF4A3FA8), ImmersiveIdentity.LikedTint)
        assertEquals(Color(0xFF26195C), ImmersiveIdentity.LikedWash.last())
        Spotless13LookPref.set(app, false)
        assertEquals(modern, ImmersiveIdentity.LikedSleeve)
        assertEquals(Color(0xFF3A1222), ImmersiveIdentity.LikedWash.last())
    }

    @Test fun smallestTabletSwapsRailForFloatingTabsAndKeepsSearchAndPlayer() {
        Spotless13LookPref.set(app, false)
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                val nav = rememberNavController()
                Box(Modifier.fillMaxSize()) {
                    NavHost(nav, startDestination = Routes.Home.route, modifier = Modifier.fillMaxSize()) {
                        composable(Routes.Home.route) { Text("Home fixture") }
                        composable(Routes.Library.route) { Text("Library fixture") }
                        composable(Routes.Search.route) { Text("Search fixture") }
                    }
                    ImmersiveNavRail(nav, Modifier.testTag("rail"))
                    ImmersiveBottomChrome(
                        nav,
                        miniPlayer = { modifier ->
                            Box(modifier.fillMaxWidth().height(56.dp).testTag("mini")
                                .immersiveBrowsingChromeSurface(CircleShape))
                        },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        rule.onNodeWithTag("rail").assertIsDisplayed()
        rule.runOnIdle { Spotless13LookPref.set(app, true) }
        rule.onNodeWithTag("rail").assertDoesNotExist()
        rule.onNodeWithTag("mini").assertIsDisplayed().assertWidthIsAtLeast(239.dp)
        rule.onNodeWithContentDescription(app.getString(R.string.navigationbar_musicappitems_search_title)).performClick()
        rule.onNodeWithText("Search fixture").assertIsDisplayed()
        rule.runOnIdle { Spotless13LookPref.set(app, false) }
        rule.onNodeWithTag("rail").assertIsDisplayed()
        rule.onNodeWithTag("mini").assertIsDisplayed()
        rule.onNodeWithText("Search fixture").assertIsDisplayed()
    }
}
