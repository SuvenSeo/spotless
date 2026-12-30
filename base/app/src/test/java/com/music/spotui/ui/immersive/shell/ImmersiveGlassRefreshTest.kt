/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.github.takahirom.roborazzi.captureRoboImage
import com.music.spotui.data.preferences.SolidSurfacesPref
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
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class ImmersiveGlassRefreshTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun reset() {
        SolidSurfacesPref.set(app, false)
    }

    @Test fun browsingChromeKeepsItsGeometryAndSearchNavigation() {
        SolidSurfacesPref.set(app, false)
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                val nav = rememberNavController()
                Box(Modifier.fillMaxSize().background(Color(0xFF191E2E))) {
                    NavHost(nav, startDestination = Routes.Home.route, modifier = Modifier.fillMaxSize()) {
                        composable(Routes.Home.route) { Text("Home fixture", color = Color.White) }
                        composable(Routes.Library.route) { Text("Library fixture", color = Color.White) }
                        composable(Routes.Search.route) { Text("Search fixture", color = Color.White) }
                    }
                    ImmersiveBottomChrome(
                        nav,
                        miniPlayer = { modifier ->
                            // A synthetic mini player avoids media/network initialization and uses
                            // the exact same material helper through the real shell layout.
                            Box(
                                modifier.fillMaxWidth().height(56.dp)
                                    .testTag("miniFixture").immersiveBrowsingChromeSurface(CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { Text("Evening Signal", color = Color.White) }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        val capsule = rule.onNodeWithTag("miniFixture")
        val bounds = capsule.fetchSemanticsNode().boundsInRoot
        // Solid surfaces gives the plain material; it keeps the capsule exactly where it was.
        rule.runOnIdle { SolidSurfacesPref.set(app, true) }
        assertEquals(bounds, capsule.fetchSemanticsNode().boundsInRoot)
        rule.runOnIdle { SolidSurfacesPref.set(app, false) }
        rule.onRoot().captureRoboImage("src/test/screenshots/glass-refresh-chrome-on.png")
        rule.onNodeWithContentDescription(app.getString(R.string.navigationbar_musicappitems_search_title)).performClick()
        rule.onNodeWithText("Search fixture").assertIsDisplayed()
        rule.onNodeWithTag("miniFixture").assertIsDisplayed()
        rule.onRoot().captureRoboImage("src/test/screenshots/glass-refresh-chrome-search.png")
    }
}
