/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.navigation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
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
import androidx.compose.ui.text.TextLayoutResult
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
import com.music.spotui.ui.immersive.shell.TabNavigation
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LocalBackdropSourceAlpha
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.theme.SpotuiTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Offline, disposable emulator only. Real tabs, pages, settings stack and header code; no account required. */
class FluidNavStressTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val mode = InstrumentationRegistry.getArguments().getString("mode").orEmpty()
    private val compact = InstrumentationRegistry.getArguments().getString("compact") == "true"
    private val reduced = mode == "reduced"
    private val fluid = mode == "on"
    private lateinit var nav: NavHostController
    private lateinit var tabs: TabNavigation
    private lateinit var back: OnBackPressedDispatcher
    private var density = 0f
    private var actualMotion = false
    private var actualReduce = false
    private var homeAlpha: () -> Float = { 1f }

    // Never alter preferences on a normal phone or on an unrelated connected test run.
    @Before fun requireDedicatedEmulator() {
        assumeTrue(mode in setOf("on", "off", "reduced"))
        assumeTrue(app.packageName.endsWith(".dev"))
        assumeTrue(android.os.Build.HARDWARE in setOf("ranchu", "goldfish") || android.os.Build.MODEL.contains("sdk", ignoreCase = true))
    }

    private fun fixtureCover(index: Int): String {
        val file = File(app.cacheDir, "nav-fixture-$index.png")
        if (!file.exists()) {
            val colors = intArrayOf(0xffd05967.toInt(), 0xff305c84.toInt(), 0xffe2b447.toInt(), 0xff4b8b6c.toInt())
            val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(colors[index % colors.size])
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = 0xffffefa8.toInt()
            canvas.drawCircle(165f + index * 46f, 160f, 96f, paint)
            paint.color = 0xff162642.toInt()
            canvas.drawRect(0f, 214f + index * 16, 512f, 512f, paint)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
        }
        return file.toURI().toString()
    }

    private fun show(start: Routes = Routes.Home) {
        val covers = List(4) { fixtureCover(it) }
        val facet = mutableStateOf("")
        val feed = Response.Success(HomeFeedModel("Good evening", List(18) { group ->
            HomeSection(if (group == 0) "" else "Shelf $group", List(8) { index ->
                HomeItem.Album("fixture-$group-$index", "Record $group.$index", covers[index % 4], "Artist")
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
                val systemReduced = rememberReduceMotion()
                CompositionLocalProvider(
                    LocalLook provides Look.IMMERSIVE,
                    LocalReduceMotion provides systemReduced,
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
                                homeAlpha = LocalBackdropSourceAlpha.current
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

    private fun capture(name: String, idle: Boolean = true) {
        if (idle) rule.waitForIdle()
        val screen = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val dir = File(app.filesDir, "nav-evidence").apply { mkdirs() }
        val profile = if (compact) "compact" else mode
        File(dir, "$profile-$name.png").outputStream().use {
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

    @Test fun secondTapUsesCurrentTabWithoutNavigatingAgain() {
        show()
        val destinations = mutableListOf<String?>()
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, target, _ ->
            destinations.add(target.route)
        }
        rule.runOnIdle {
            nav.addOnDestinationChangedListener(listener)
            val click = tabs.onTabClick
            click(Routes.Library)
            click(Routes.Library)
            nav.removeOnDestinationChangedListener(listener)
        }
        rule.runOnIdle {
            assertEquals(listOf(Routes.Home.route, Routes.Library.route), destinations)
            assertEquals(Routes.Library.route, tabs.selectedTab)
        }
    }

    @Test fun repeatedSettingsBackCannotPopTwiceBeforeTheNextFrame() {
        show()
        rule.runOnIdle { nav.navigate(Routes.Settings.route) }
        rule.onNodeWithText(app.getString(R.string.settings_section_display)).performClick()
        rule.onNodeWithText(app.getString(R.string.settings_previous_home_layout_title)).assertIsDisplayed()
        rule.runOnIdle {
            back.onBackPressed()
            back.onBackPressed()
        }
        rule.onNodeWithText(app.getString(R.string.settings_section_playback)).assertIsDisplayed()
        rule.runOnIdle { assertEquals(Routes.Settings.route, nav.currentDestination?.route) }
    }

    @Test fun returningFromSettingsRestoresTheScrolledFeedAndItsHeader() {
        show()
        val bar = rule.onNodeWithTag("home_aperture_header", useUnmergedTree = true)
        val list = rule.onNodeWithTag("sonnet_home_scroll")
        fun offset() = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        bar.assertIsDisplayed()
        list.performTouchInput { swipeUp(startY = height * .82f, endY = height * .30f, durationMillis = 360) }
        val previous = offset()
        assertTrue(previous > 0f)
        if (reduced) bar.assertIsDisplayed() else bar.assertIsNotDisplayed()
        capture("scrolled")
        rule.runOnIdle { nav.navigate(Routes.Settings.route) }
        rule.onNodeWithText(app.getString(R.string.settings_section_display)).assertIsDisplayed()
        rule.runOnIdle { back.onBackPressed() }
        capture("scrolled-after-back")
        assertEquals("Saved viewport", previous, offset(), .01f)
        if (reduced) bar.assertIsDisplayed() else bar.assertIsNotDisplayed()
        rule.runOnIdle { tabs.onTabClick(Routes.Home) }
        bar.assertIsDisplayed()
        assertEquals(0f, offset(), .01f)
    }

    @Test fun interruptAfterTheFadeDoesNotResurrectTheOutgoingPage() {
        show()
        if (!fluid) return
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnUiThread { tabs.onTabClick(Routes.Library) }
            rule.mainClock.advanceTimeBy(208)
            val before = rule.runOnUiThread { homeAlpha() }
            rule.runOnUiThread { tabs.onTabClick(Routes.Search) }
            rule.mainClock.advanceTimeBy(32)
            val after = rule.runOnUiThread { homeAlpha() }
            Log.i("NavStress", "Outgoing Home alpha: $before -> $after")
            assertTrue("Fading Home flashed back: $before -> $after", after <= before + .02f)
        } finally { rule.mainClock.autoAdvance = true }
        rule.runOnIdle { assertEquals(Routes.Search.route, nav.currentDestination?.route) }
    }

    @Test fun singleRowPopupClosesWithSelectionAndWhenTheHeaderChanges() {
        show()
        rule.runOnIdle { HomeHeaderPref.set(app, HomeHeader.SINGLE_ROW) }
        val button = rule.onNodeWithTag("home_header_select")
        button.assertIsDisplayed().performClick()
        rule.onNodeWithTag("home_header_menu").assertIsDisplayed()
        rule.onNodeWithTag("home_header_filter_music-chip").assertIsDisplayed().performClick()
        rule.onNodeWithTag("home_header_menu").assertDoesNotExist()
        button.performClick()
        rule.onNodeWithTag("home_header_filter_music-chip").assertIsSelected()
        rule.runOnIdle { HomeHeaderPref.set(app, HomeHeader.GLASS_RAIL) }
        rule.onNodeWithTag("home_header_menu").assertDoesNotExist()
        rule.onNodeWithTag("home_header_filter_all").performClick().assertIsSelected()
    }

    private fun assertCompactPreviousTypography() {
        fun layout(text: String): TextLayoutResult {
            val out = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(
                SemanticsActions.GetTextLayoutResult,
            ) { action -> check(action(out)) }
            return out.single()
        }
        val title = layout("Good evening")
        val record = layout("Record 0.0")
        val firstLine = "Record 0.0".take(record.getLineEnd(0, visibleEnd = true))
        Log.i("NavStress", "Compact greeting: ellipsis=${title.isLineEllipsized(0)}, first line: $firstLine")
        assertFalse("Clipped greeting", title.isLineEllipsized(0))
        assertFalse("Short shortcut label ellipsized", record.isLineEllipsized(record.lineCount - 1))
        assertTrue("Broke a short word: $firstLine", firstLine.startsWith("Record"))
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
                if (compact && layout == HomeLayout.PREVIOUS && header == HomeHeader.CURRENT) assertCompactPreviousTypography()
                list.performTouchInput { swipeUp(startY = height * .82f, endY = height * .30f, durationMillis = 360) }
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
        if (InstrumentationRegistry.getArguments().getString("edgeOnly") == "true") {
            capture("home")
            verifySystemEdgeBack()
            return
        }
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
        if (InstrumentationRegistry.getArguments().getString("systemBack") == "true") verifySystemEdgeBack()
    }

    /** Sends actual touchscreen events through Android's input dispatcher, not BackEventCompat. */
    private fun verifySystemEdgeBack() {
        check(android.os.Build.VERSION.SDK_INT >= 34)
        // The CI shell checks the two private OS settings before launching this test.
        Log.i("NavStress", "System gesture setup: mode=$mode")
        val size = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val width = size.width
        val y = size.height * .54f
        size.recycle()
        val display = app.getString(R.string.settings_section_display)
        val originalId = rule.runOnIdle { nav.currentBackStackEntry?.id }
        val intent = SongPlayer.playbackIntentVersion
        for (side in listOf("left", "right")) {
            rule.runOnIdle { nav.navigate(Routes.Settings.route) }
            rule.onNodeWithText(display).assertIsDisplayed()
            val settingsId = rule.runOnIdle { nav.currentBackStackEntry?.id }
            val prefix = "system-$side"
            capture("$prefix-before")
            for (cancel in listOf(true, false)) {
                val started = SystemClock.uptimeMillis()
                fun send(action: Int, progress: Float) {
                    val distance = 2f + (width - 4f) * progress
                    val x = if (side == "left") distance else width - distance
                    val event = MotionEvent.obtain(started, SystemClock.uptimeMillis(), action, x, y, 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { check(instrumentation.uiAutomation.injectInputEvent(event, true)) }
                    finally { event.recycle() }
                }
                send(MotionEvent.ACTION_DOWN, 0f)
                try {
                    for (n in 1..14) {
                        SystemClock.sleep(16)
                        send(MotionEvent.ACTION_MOVE, n * .035f)
                    }
                    // Keep the pointer down for a compositor frame while the prior destination peeks.
                    SystemClock.sleep(80)
                    if (cancel) capture("$prefix-peek", idle = false)
                    val visible = rule.runOnUiThread {
                        assertEquals(settingsId, nav.currentBackStackEntry?.id)
                        nav.visibleEntries.value.map { it.destination.route }
                    }
                    Log.i("NavStress", "System $side cancel=$cancel during gesture: $visible")
                    if (cancel) {
                        // Reverse to the edge and lift the finger, just like a canceled Back.
                        for (n in 13 downTo 0) {
                            SystemClock.sleep(16)
                            send(MotionEvent.ACTION_MOVE, n * .035f)
                        }
                    } else {
                        for (n in 15..20) {
                            SystemClock.sleep(16)
                            send(MotionEvent.ACTION_MOVE, n * .035f)
                        }
                    }
                } finally {
                    send(MotionEvent.ACTION_UP, if (cancel) 0f else .70f)
                }
                // The system, not Compose, owns the time between lift and Back delivery.
                if (cancel) SystemClock.sleep(475)
                if (cancel) {
                    rule.runOnIdle { assertEquals(settingsId, nav.currentBackStackEntry?.id) }
                    rule.onNodeWithText(display).assertIsDisplayed()
                    capture("$prefix-canceled")
                } else {
                    rule.waitUntil(4_000) { rule.runOnUiThread { nav.currentBackStackEntry?.id == originalId } }
                    rule.onNodeWithTag("sonnet_home_scroll").assertIsDisplayed()
                    rule.runOnIdle {
                        assertEquals(listOf(Routes.Home.route), nav.visibleEntries.value.map { it.destination.route })
                        assertEquals(intent, SongPlayer.playbackIntentVersion)
                    }
                    capture("$prefix-committed")
                }
                Log.i("NavStress", "PASS system edge $mode $side cancel=$cancel")
            }
        }
    }
}
