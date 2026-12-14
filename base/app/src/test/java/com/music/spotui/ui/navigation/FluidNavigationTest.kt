/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.navigation

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.motion.ImmersiveAlbumCoverHost
import com.music.spotui.ui.immersive.motion.ImmersiveMotion.Pages
import com.music.spotui.ui.immersive.motion.rememberImmersiveAlbumDestinationCover
import com.music.spotui.ui.immersive.motion.rememberImmersiveHomeAlbumCover
import com.music.spotui.ui.immersive.shell.TabNavigation
import com.music.spotui.ui.immersive.shell.rememberTabNavigation
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercise the real NavHost dispatcher and tab implementation, not an imitation of the stack. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class FluidNavigationTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var nav: NavHostController
    private lateinit var back: OnBackPressedDispatcher
    private lateinit var tabs: TabNavigation
    private lateinit var home: LazyListState
    private lateinit var library: LazyListState

    private fun show() {
        rule.setContent {
            CompositionLocalProvider(LocalLook provides Look.IMMERSIVE, LocalReduceMotion provides false) {
                nav = rememberNavController()
                back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                tabs = rememberTabNavigation(nav)
                ImmersiveAlbumCoverHost(enabled = true, fluid = true) {
                    NavHost(
                        nav, startDestination = Routes.Home.route, modifier = Modifier.fillMaxSize(),
                        enterTransition = Pages.enter(false, true, true),
                        exitTransition = Pages.exit(false, true, true),
                        popEnterTransition = Pages.popEnter(false, true, true),
                        popExitTransition = Pages.popExit(false, true, true),
                    ) {
                        page(Routes.Home.route, tabHost = nav) {
                            home = rememberLazyListState()
                            LazyColumn(Modifier.fillMaxSize(), state = home) {
                                items(50) { index ->
                                    if (index == 8) {
                                        val cover = checkNotNull(rememberImmersiveHomeAlbumCover("Alpha", "fixture"))
                                        Box(Modifier.size(100.dp).testTag("sleeve")
                                            .clickable { cover.navigate(nav, "album/Alpha") }
                                            .then(cover.artworkModifier()).background(Color.Magenta))
                                    } else Box(Modifier.height(80.dp))
                                }
                            }
                        }
                        page("album/{albumId}") { entry ->
                            val id = entry.arguments?.getString("albumId").orEmpty()
                            val cover = checkNotNull(rememberImmersiveAlbumDestinationCover(id))
                            Box(Modifier.size(300.dp).testTag(cover.coverUrl)
                                .clickable { nav.navigateUp() }
                                .then(cover.artworkModifier()).background(Color.Magenta))
                        }
                        page(Routes.Library.route, tabHost = nav) {
                            library = rememberLazyListState()
                            LazyColumn(Modifier.fillMaxSize(), state = library) {
                                items(60) { Box(Modifier.height(80.dp)) }
                            }
                        }
                    }
                }
            }
        }
        rule.runOnIdle { home.requestScrollToItem(7, 19) }
        rule.onNodeWithTag("sleeve").assertIsDisplayed()
    }

    private fun swipe(cancel: Boolean) {
        val id = rule.runOnIdle { nav.currentBackStackEntry?.id }
        fun event(p: Float) = BackEventCompat(240f * p, 500f, p, BackEventCompat.EDGE_LEFT)
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnUiThread { back.dispatchOnBackStarted(event(0f)) }
            rule.mainClock.advanceTimeByFrame()
            for (p in listOf(.18f, .57f, if (cancel) .23f else .82f)) {
                rule.runOnUiThread { back.dispatchOnBackProgressed(event(p)) }
                rule.mainClock.advanceTimeBy(64)
                rule.runOnUiThread { assertEquals(id, nav.currentBackStackEntry?.id) }
            }
            rule.runOnUiThread { if (cancel) back.dispatchOnBackCancelled() else back.onBackPressed() }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.waitForIdle()
        if (cancel) rule.runOnIdle { assertEquals(id, nav.currentBackStackEntry?.id) }
    }

    @Test fun cancelledPeekKeepsTheAlbumThenCommitAndUpRestoreTheSameShelf() {
        show()
        val homeId = rule.runOnIdle { nav.currentBackStackEntry?.id }
        rule.onNodeWithTag("sleeve").performClick()
        rule.onNodeWithTag("fixture").assertIsDisplayed()
        swipe(cancel = true)
        rule.onNodeWithTag("fixture").assertIsDisplayed()
        swipe(cancel = false)
        rule.onNodeWithTag("sleeve").assertIsDisplayed()
        rule.onNodeWithTag("sleeve").performClick()
        rule.onNodeWithTag("fixture").performClick()
        rule.onNodeWithTag("sleeve").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(homeId, nav.currentBackStackEntry?.id)
            assertNull(nav.previousBackStackEntry)
            assertEquals(7, home.firstVisibleItemIndex)
            assertEquals(19, home.firstVisibleItemScrollOffset)
        }
    }

    @Test fun returningToEitherTabRestoresItsOwnPixelOffset() {
        show()
        rule.runOnIdle { tabs.onTabClick(Routes.Library) }
        rule.runOnIdle { library.requestScrollToItem(15, 37) }
        rule.runOnIdle { tabs.onTabClick(Routes.Home) }
        rule.runOnIdle {
            assertEquals(7, home.firstVisibleItemIndex)
            assertEquals(19, home.firstVisibleItemScrollOffset)
            tabs.onTabClick(Routes.Library)
        }
        rule.runOnIdle {
            assertEquals(15, library.firstVisibleItemIndex)
            assertEquals(37, library.firstVisibleItemScrollOffset)
        }
    }
}
