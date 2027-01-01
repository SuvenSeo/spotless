/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.graphics.Insets
import android.graphics.Rect
import android.view.DisplayCutout
import android.view.View
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.KeepTabsPref
import com.music.spotui.data.preferences.OneDockPref
import com.music.spotui.data.preferences.RadioTabPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.StudioLayoutPref
import com.music.spotui.ui.immersive.shell.CHROME_MARGIN
import com.music.spotui.ui.immersive.shell.ImmersiveBottomChrome
import com.music.spotui.ui.immersive.shell.ImmersiveChromeState
import com.music.spotui.ui.immersive.shell.ImmersiveTabBar
import com.music.spotui.ui.immersive.shell.LocalImmersiveChrome
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.navigation.Routes
import org.junit.After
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
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi", application = app.myspoti.MyspotiApplication::class)
class CompactDockLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var host: View
    private lateinit var chrome: ImmersiveChromeState
    private val showOriginalBar = mutableStateOf(true)
    private lateinit var originalSearch: ComposeRect
    private val mini get() = rule.onNodeWithTag("mini-dock-probe")
    private val home get() = tab("Home")
    private val library get() = tab("Library", "Your Library")
    private val search get() = tab("Search")
    private val fold get() = rule.onNode(
        hasClickAction() and hasContentDescription(rule.activity.getString(R.string.immersive_expand_tab_bar)),
    )

    private fun tab(label: String, description: String = label) =
        rule.onNode(hasClickAction() and (hasText(label) or hasContentDescription(description)))

    /** The one-piece dock is a setting; it is off unless a test asks for it. */
    private fun mount(oneDock: Boolean = true) {
        rule.runOnUiThread {
            val context = rule.activity.applicationContext
            OneDockPref.set(context, oneDock)
            RadioTabPref.set(context, false)
            StudioLayoutPref.set(context, false)
            Spotless13LookPref.set(context, false)
        }
        rule.setContent {
            val view = LocalView.current
            val nav = rememberNavController()
            CompositionLocalProvider(LocalReduceMotion provides true) {
                LayoutChecks.host {
                    val state = requireNotNull(LocalImmersiveChrome.current)
                    SideEffect { host = view; chrome = state }
                    Box(Modifier.fillMaxSize()) {
                        NavHost(nav, startDestination = Routes.Home.route) {
                            listOf(Routes.Home, Routes.Library, Routes.Search).forEach { route ->
                                composable(route.route) { Text("destination: ${route.route}") }
                            }
                        }
                        if (showOriginalBar.value) {
                            ImmersiveTabBar(nav, Modifier.align(Alignment.BottomCenter))
                        } else {
                            ImmersiveBottomChrome(nav, miniPlayer = { modifier ->
                                Box(modifier) { Box(Modifier.fillMaxWidth().height(48.dp).testTag("mini-dock-probe")) }
                            }, modifier = Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
        // Measure the original glyphs before switching the same window to the bold dock.
        // Native font metrics can round the line differently across Android test runners.
        originalSearch = search.bounds()
        rule.runOnIdle { showOriginalBar.value = false }
        rule.waitForIdle()
    }

    @After fun oneDockOff() = rule.runOnUiThread { OneDockPref.set(rule.activity.applicationContext, false) }

    @Test fun byDefaultTheMiniPlayerAndTheTabsArePiecesOfTheirOwn() {
        mount(oneDock = false)
        assertEquals(pixels(8.dp), search.bounds().top - mini.bounds().bottom, 1f)
        rule.runOnIdle { chrome.minimize() }
        // Folded, the current tab, the mini player and Search share one row.
        val pill = fold.bounds()
        val inline = mini.bounds()
        val button = search.bounds()
        assertEquals(rule.onRoot().bounds().right - pixels(CHROME_MARGIN), button.right, 1f)
        assertEquals(pixels(48.dp), button.width, 1f)
        assertEquals(pixels(8.dp), button.left - inline.right, 1f)
        assertEquals(pixels(8.dp), inline.left - pill.right, 1f)
        assertEquals(inline.bottom, button.bottom, 1f)
        search.performClick()
        rule.onNodeWithText("destination: ${Routes.Search.route}").assertIsDisplayed()
    }

    private fun SemanticsNodeInteraction.bounds() = assertIsDisplayed().fetchSemanticsNode().boundsInRoot
    private fun pixels(size: Dp) = with(rule.density) { size.toPx() }

    private fun assertSharedEdges(): ComposeRect {
        val miniBounds = mini.bounds()
        val start = home.bounds()
        val end = search.bounds()
        // The Home button sits inside the 4 dp pill padding; Search is its own outer box.
        assertEquals(start.left - pixels(4.dp), miniBounds.left, 1f)
        assertEquals(end.right, miniBounds.right, 1f)
        assertEquals(end.width, end.height, 1f)
        assertEquals(start.height + pixels(8.dp), end.height, 1f)
        assertEquals("Search height matches the original icon bar", originalSearch.height, end.height, 0f)
        assertEquals("Search width matches the original icon bar", originalSearch.width, end.width, 0f)
        // One dock: the mini player sits right on the tabs, with no gap between two pieces of glass.
        assertEquals(0f, end.top - miniBounds.bottom, 1f)
        listOf(home, library, search).forEach { it.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp) }
        return miniBounds
    }

    @Test fun expandedDockAlignsAndEveryDestinationStillOpens() {
        mount()
        val expanded = assertSharedEdges()
        val root = rule.onRoot().bounds()
        assertEquals(root.left + pixels(CHROME_MARGIN), expanded.left, 1f)
        assertEquals(root.right - pixels(CHROME_MARGIN), expanded.right, 1f)
        for ((node, route) in listOf(search to Routes.Search, library to Routes.Library, home to Routes.Home)) {
            node.performClick()
            rule.onNodeWithText("destination: ${route.route}").assertIsDisplayed()
            assertSharedEdges()
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h710dp-xhdpi")
    fun narrowDockFoldsAndUnfoldsWithoutChangingOuterEdges() {
        mount()
        val expanded = assertSharedEdges()
        rule.runOnIdle { chrome.minimize() }
        val pill = fold.bounds()
        val inline = mini.bounds()
        assertEquals(expanded.left, pill.left, 1f)
        // Parted: the current tab, the mini player and Search share the row, out to the same edges.
        val searchButton = search.bounds()
        assertEquals(expanded.right, searchButton.right, 1f)
        assertEquals(pixels(48.dp), searchButton.width, 1f)
        assertEquals(pixels(8.dp), searchButton.left - inline.right, 1f)
        assertEquals(inline.bottom, searchButton.bottom, 1f)
        assertEquals(pixels(48.dp), pill.width, 1f)
        assertEquals(pixels(48.dp), pill.height, 1f)
        assertEquals(pixels(8.dp), inline.left - pill.right, 1f)
        assertEquals(inline.bottom, pill.bottom, 1f)
        fold.performClick()
        assertEquals(expanded, assertSharedEdges())
    }

    @Test fun partedSearchOpensSearchAndTheDockRejoins() {
        mount()
        rule.runOnIdle { chrome.minimize() }
        search.performClick()
        rule.onNodeWithText("destination: ${Routes.Search.route}").assertIsDisplayed()
        assertSharedEdges()
        // On Search the current tab's button already is Search, so the mini player has that room.
        rule.runOnIdle { chrome.minimize() }
        val right = rule.onRoot().bounds().right - pixels(CHROME_MARGIN)
        assertEquals(right, mini.bounds().right, 1f)
    }

    @Test fun keepTabsVisibleKeepsTheDockJoined() {
        mount()
        rule.runOnIdle { KeepTabsPref.set(rule.activity.applicationContext, true) }
        try {
            rule.runOnIdle { chrome.minimize() }
            assertSharedEdges()
        } finally {
            rule.runOnIdle { KeepTabsPref.set(rule.activity.applicationContext, false) }
        }
    }

    @Test fun spotless13KeepsTheMiniPlayerAndTheTabsApart() {
        mount()
        rule.runOnIdle { Spotless13LookPref.set(rule.activity.applicationContext, true) }
        try {
            assertEquals(pixels(8.dp), search.bounds().top - mini.bounds().bottom, 1f)
            rule.runOnIdle { chrome.minimize() }
            assertEquals(rule.onRoot().bounds().right - pixels(CHROME_MARGIN), mini.bounds().right, 1f)
        } finally {
            rule.runOnIdle { Spotless13LookPref.set(rule.activity.applicationContext, false) }
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xhdpi")
    fun landscapeCentersTheExistingCapInsideSideCutoutsAndNavigationInsets() {
        mount()
        val root = rule.onRoot().bounds()
        val centered = assertSharedEdges()
        assertEquals(root.center.x, centered.center.x, 1f)
        assertEquals(pixels(424.dp), centered.width, 1f)

        rule.runOnIdle {
            host.dispatchApplyWindowInsets(
                WindowInsets.Builder()
                    .setDisplayCutout(DisplayCutout(Insets.of(72, 0, 0, 0), Rect(0, 100, 72, 220), null, null, null))
                    .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 136, 0))
                    .setInsets(WindowInsets.Type.tappableElement(), Insets.of(0, 0, 136, 0))
                    .setVisible(WindowInsets.Type.navigationBars(), true)
                    .build(),
            )
        }
        val inset = assertSharedEdges()
        assertTrue(inset.left >= root.left + 72 && inset.right <= root.right - 136)
        assertEquals(root.center.x + (72f - 136f) / 2f, inset.center.x, 1f)
        assertEquals(centered.width, inset.width, 1f)
    }
}
