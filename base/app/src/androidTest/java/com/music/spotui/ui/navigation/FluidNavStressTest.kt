/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.navigation

import android.graphics.Bitmap
import android.provider.Settings
import android.util.Log
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import app.myspoti.engine.R
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.preferences.*
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.motion.ImmersiveAlbumCoverHost
import com.music.spotui.ui.immersive.motion.ImmersiveMotion.Pages
import com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen
import com.music.spotui.ui.immersive.screens.*
import com.music.spotui.ui.immersive.shell.*
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.theme.SpotuiTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Offline, disposable emulator only. Real tabs, pages, settings stack and header code; no account required. */
class FluidNavStressTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val mode = InstrumentationRegistry.getArguments().getString("mode") ?: "on"
    private val reduced = mode == "reduced"
    private val fluid = mode == "on"
    private lateinit var nav: NavHostController
    private lateinit var tabs: TabNavigation
    private lateinit var back: OnBackPressedDispatcher
    private var density = 0f
    private var actualMotion = false
    private var actualReduce = false

    private fun show(start: Routes = Routes.Home) {
        check(app.packageName.endsWith(".dev"))
        val facet = mutableStateOf("")
        val feed = Response.Success(HomeFeedModel("Good evening", List(18) { group ->
            HomeSection(if (group == 0) "" else "Shelf $group", List(8) { index ->
                HomeItem.Album("fixture-$group-$index", "Record $group.$index", "", "Artist")
            })
        }))
        rule.runOnUiThread {
            DataSaver.setOfflineMode(true)
            LookPref.set(app, Look.IMMERSIVE)
            FluidMotionPref.set(app, mode != "off")
            HomeLayoutPref.set(app, HomeLayout.APERTURE)
            HomeHeaderPref.set(app, HomeHeader.CURRENT)
        }
        rule.setContent {
            SpotuiTheme {
                nav = rememberNavController()
                density = LocalDensity.current.density
                back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                CompositionLocalProvider(
                    LocalLook provides Look.IMMERSIVE,
                    LocalImmersiveBackdrop provides rememberImmersiveBackdrop(),
                    LocalImmersiveChrome provides rememberImmersiveChromeState(),
                    LocalImmersiveHaze provides rememberImmersiveHazeState(),
                ) {
                    actualMotion = rememberFluidMotion()
                    actualReduce = rememberReduceMotion()
                    tabs = rememberTabNavigation(nav)
                    ImmersiveAlbumCoverHost(enabled = !actualReduce, fluid = actualMotion) {
                        NavHost(
                            nav, startDestination = start.route, modifier = Modifier.fillMaxSize(),
                            enterTransition = Pages.enter(actualReduce, true, actualMotion),
                            exitTransition = Pages.exit(actualReduce, true, actualMotion),
                            popEnterTransition = Pages.popEnter(actualReduce, true, actualMotion),
                            popExitTransition = Pages.popExit(actualReduce, true, actualMotion),
                        ) {
                            page(Routes.Home.route, tabHost = nav) {
                                ImmersiveHomeContent(nav, feed, facet.value, null, emptyList(), { facet.value = it }, {},
                                    editionLibrary = HomeEditionLibrary())
                            }
                            page(Routes.Library.route, tabHost = nav) { ImmersiveLibraryScreen(nav) }
                            page(Routes.Search.route, tabHost = nav) { ImmersiveSearchScreen(nav) }
                            page(Routes.Settings.route) { ImmersiveSettingsScreen(nav) }
                        }
                    }
                }
            }
        }
        rule.runOnIdle {
            assertEquals(reduced, actualReduce)
            assertEquals(fluid, actualMotion)
            assertEquals(if (reduced) 0f else 1f, Settings.Global.getFloat(app.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE), 0.001f)
        }
        Log.i("NavStress", "mode=$mode actualReduce=$actualReduce actualMotion=$actualMotion")
    }

    private fun capture(name: String) {
        rule.waitForIdle()
        val screen = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(app.getExternalFilesDir(null), "$mode-$name.png").outputStream().use {
            check(screen.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        screen.recycle()
    }

    @Test fun rapidSettingsOpenBackIsOneLevel() {
        show(Routes.Settings)
        val display = app.getString(R.string.settings_section_display)
        val previous = app.getString(R.string.settings_previous_home_layout_title)
        val open = checkNotNull(rule.onNodeWithText(display).assertIsDisplayed().fetchSemanticsNode()
            .config[SemanticsActions.OnClick].action)
        // Two taps delivered in one frame must not push a second invisible copy of Display.
        rule.runOnUiThread { open(); open() }
        rule.onNodeWithText(previous).assertIsDisplayed()
        capture("display")
        rule.runOnIdle { back.onBackPressed() }
        capture("after-one-back")
        rule.onNodeWithText(previous).assertDoesNotExist()
        rule.onNodeWithText(display).assertIsDisplayed()
    }

    @Test fun allHomeLayoutsScrollAndReturn() {
        show()
        val intent = SongPlayer.playbackIntentVersion
        fun bounds(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        fun offset() = rule.onNodeWithTag("sonnet_home_scroll").fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()
        for (layout in HomeLayout.entries) {
            rule.runOnIdle { HomeLayoutPref.set(app, layout) }
            for (header in HomeHeader.entries) {
                rule.runOnIdle { HomeHeaderPref.set(app, header) }
                val list = rule.onNodeWithTag("sonnet_home_scroll").assertIsDisplayed()
                assertEquals("At start: $layout $header", 0f, offset(), .01f)
                if (layout == HomeLayout.APERTURE) {
                    val bar = bounds("home_aperture_header")
                    val art = bounds("home_aperture_art")
                    assertEquals("Art clearance $header", 8f * density, art.top - bar.bottom, 1.01f)
                    if (header == HomeHeader.GLASS_RAIL) {
                        rule.onNodeWithTag("home_aperture").performTouchInput { swipeLeft() }
                        rule.onNodeWithTag("home_aperture").performTouchInput { swipeRight() }
                        rule.onNodeWithTag("home_header_filter_music-chip").performClick().assertIsSelected()
                        rule.onNodeWithTag("home_header_filter_all").performClick().assertIsSelected()
                    }
                }
                if (layout == HomeLayout.PREVIOUS) {
                    rule.onNodeWithText("Good evening").assertIsDisplayed()
                    rule.onNodeWithTag("home-v13-shortcuts").assertIsDisplayed()
                }
                if (layout == HomeLayout.APERTURE || header == HomeHeader.CURRENT) capture("$layout-$header")
                list.performTouchInput { swipeUp() }
                assertTrue("List failed to move: $layout $header", offset() > 0f)
                rule.runOnIdle { tabs.onTabClick(Routes.Home) }
                assertEquals("Return: $layout $header", 0f, offset(), .01f)
                Log.i("NavStress", "PASS $mode $layout $header")
            }
        }
        rule.runOnIdle { assertEquals(intent, SongPlayer.playbackIntentVersion) }
    }

    @Test fun interruptedTabsAndGestureBackLeaveOneHome() {
        show()
        fun route(target: Routes) = rule.runOnIdle {
            assertEquals(target.route, nav.currentDestination?.route)
            assertEquals(target.route, tabs.selectedTab)
            assertEquals(listOf(target.route), nav.visibleEntries.value.map { it.destination.route })
        }
        val intent = SongPlayer.playbackIntentVersion
        for (target in listOf(Routes.Library, Routes.Search, Routes.Home)) {
            rule.runOnIdle { tabs.onTabClick(target) }
            route(target)
            capture(target.route)
        }
        repeat(3) { cycle ->
            val ms = 16L shl cycle
            rule.mainClock.autoAdvance = false
            try {
                for (target in listOf(Routes.Search, Routes.Library, Routes.Home, Routes.Library, Routes.Search, Routes.Home)) {
                    rule.runOnUiThread { tabs.onTabClick(target) }
                    rule.mainClock.advanceTimeBy(ms)
                }
            } finally { rule.mainClock.autoAdvance = true }
            route(Routes.Home)
            rule.onNodeWithTag("sonnet_home_scroll").assertIsDisplayed()
            Log.i("NavStress", "PASS interrupted tabs $mode $ms ms")
        }
        rule.runOnIdle { nav.navigate(Routes.Settings.route) }
        rule.onNodeWithText(app.getString(R.string.settings_section_display)).assertIsDisplayed()
        if (!reduced) {
            fun event(p: Float) = BackEventCompat(230f * p, 450f, p, BackEventCompat.EDGE_LEFT)
            rule.mainClock.autoAdvance = false
            try {
                rule.runOnUiThread { back.dispatchOnBackStarted(event(0f)) }
                rule.mainClock.advanceTimeByFrame()
                for (p in listOf(.17f, .72f, .29f)) {
                    rule.runOnUiThread { back.dispatchOnBackProgressed(event(p)) }
                    rule.mainClock.advanceTimeBy(64)
                }
                rule.runOnUiThread { back.dispatchOnBackCancelled() }
            } finally { rule.mainClock.autoAdvance = true }
            rule.runOnIdle { assertEquals(Routes.Settings.route, nav.currentDestination?.route) }
        }
        rule.runOnIdle { back.onBackPressed() }
        route(Routes.Home)
        rule.onNodeWithTag("sonnet_home_scroll").assertIsDisplayed()
        rule.runOnIdle { assertEquals(intent, SongPlayer.playbackIntentVersion) }
    }
}
