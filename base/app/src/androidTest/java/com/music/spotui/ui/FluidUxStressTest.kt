/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui

import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.myspoti.engine.R
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.local.LibraryOrder
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.data.preferences.GlassIntensity
import com.music.spotui.data.preferences.GlassIntensityPref
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.components.pressScale
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.feedback.ImmersiveFeedbackHost
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ConnectionCue
import com.music.spotui.ui.immersive.components.FluidConnectionPill
import com.music.spotui.ui.immersive.components.ImmersiveSearchField
import com.music.spotui.ui.immersive.components.fluidFeedArrival
import com.music.spotui.ui.immersive.screens.LibraryGrid
import com.music.spotui.ui.immersive.screens.LibraryList
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.LocalImmersiveChrome
import com.music.spotui.ui.immersive.shell.LocalImmersiveHaze
import com.music.spotui.ui.immersive.shell.rememberImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.rememberImmersiveChromeState
import com.music.spotui.ui.immersive.shell.rememberImmersiveHazeState
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.screens.WelcomeScreen
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Offline fixtures only: no signed-in session, network playback or device hardware required. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FluidUxStressTest {
    private val timing = object : MotionDurationScale {
        override var scaleFactor = 1f
    }
    @get:Rule val rule = createComposeRule(effectContext = timing)
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val level = "test:fluidUX"
    private val reduced = mutableStateOf(false)
    private val haptics = mutableListOf<HapticFeedbackType>()
    private val feedback = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            haptics.add(hapticFeedbackType)
        }
    }
    private var oldFluid = false
    private var oldSort = LibraryOrder.Sort.CUSTOM
    private var oldSurface = Transparency.GLASS
    private var oldOrder = emptyList<String>()
    private var oldTheme = ThemeMode.DARK
    private var oldIntensity = GlassIntensity.BALANCED

    @Before fun start() {
        rule.runOnUiThread {
            oldSort = LibraryOrder.sort
            oldFluid = FluidMotionPref.on
            oldSurface = TransparencyPref.current
            oldTheme = ThemeModePref.mode
            oldIntensity = GlassIntensityPref.level
            oldOrder = LibraryOrder.custom(level)
            FluidMotionPref.set(context, true)
            LibraryOrder.saveCustom(level, emptyList())
            LibraryOrder.choose(LibraryOrder.Sort.ALPHABETICAL)
        }
    }

    @After fun stop() {
        rule.runOnUiThread {
            Feedback.clear()
            FluidMotionPref.set(context, oldFluid)
            TransparencyPref.set(context, oldSurface)
            ThemeModePref.set(context, oldTheme)
            GlassIntensityPref.set(context, oldIntensity)
            LibraryOrder.saveCustom(level, oldOrder)
            LibraryOrder.choose(oldSort)
        }
    }

    private fun host(systemPolicy: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(
                LocalImmersiveHaze provides rememberImmersiveHazeState(),
                LocalImmersiveBackdrop provides rememberImmersiveBackdrop(),
                LocalImmersiveChrome provides rememberImmersiveChromeState(),
                LocalReduceMotion provides (if (systemPolicy) null else reduced.value),
                LocalHapticFeedback provides feedback,
            ) {
                Box(Modifier.fillMaxSize()) {
                    content()
                    ImmersiveFeedbackHost()
                }
            }
        }
        rule.runOnIdle { assertTrue(Feedback.cardsOn) }
    }

    @Test fun honorsAndroidAnimationScaleAndLivePreference() {
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        host(systemPolicy = true) {
            Text(if (rememberFluidMotion()) "Enhanced" else "Baseline")
        }
        repeat(4) {
            rule.runOnIdle { FluidMotionPref.set(context, false) }
            rule.onNodeWithText("Baseline").assertIsDisplayed()
            rule.runOnIdle { FluidMotionPref.set(context, true) }
            rule.onNodeWithText(if (scale == 0f) "Baseline" else "Enhanced").assertIsDisplayed()
        }
    }

    @Test fun outgoingAndRepeatedActionsCannotFire() {
        host {}
        var calls = 0
        fun callback(label: String) = rule.onNodeWithText(label).fetchSemanticsNode()
            .config[SemanticsActions.OnClick].action!!
        rule.runOnIdle {
            Feedback.show(context, "First", action = Feedback.Action("Old") { calls += 100 })
        }
        val old = callback("Old")
        rule.runOnIdle {
            Feedback.show(context, "Second", Feedback.Kind.ERROR, Feedback.Action("Retry now") { calls++ })
            old()
        }
        val current = callback("Retry now")
        rule.runOnIdle {
            current()
            current()
            assertEquals(1, calls)
            assertEquals(listOf(HapticFeedbackType.Reject), haptics)
        }
        rule.onNodeWithText("Old").assertDoesNotExist()
        rule.onNodeWithText("Retry now").assertDoesNotExist()
    }

    @Test fun slowDownwardSwipeDismissesExactlyOnce() {
        host {}
        rule.runOnIdle {
            Feedback.show(context, "Swipe down", action = Feedback.Action("Apply") { error("unexpected tap") })
            Feedback.show(context, "Queued")
        }
        rule.onNodeWithText("Swipe down").performTouchInput {
            down(center)
            repeat(32) { moveBy(Offset(0f, 2.dp.toPx()), delayMillis = 8) }
            up()
        }
        rule.onNodeWithText("Swipe down").assertDoesNotExist()
        rule.onNodeWithText("Queued").assertIsDisplayed()
    }

    @Test fun interruptedRecoveryNeverBlinksOrMakesAFalseAnnouncement() {
        val cue = mutableStateOf(ConnectionCue.NONE)
        val offline = context.getString(R.string.fluid_no_network)
        val available = context.getString(R.string.fluid_network_returned)
        host { FluidConnectionPill(cue.value) }
        rule.mainClock.autoAdvance = false
        fun step(next: ConnectionCue, ms: Long) {
            rule.runOnUiThread { cue.value = next }
            rule.mainClock.advanceTimeBy(ms)
            rule.waitForIdle()
        }
        repeat(6) {
            step(ConnectionCue.LOST, 80)
            step(ConnectionCue.NONE, 80)
            rule.onNodeWithText(offline).assertDoesNotExist()
            rule.onNodeWithText(available).assertDoesNotExist()
        }
        step(ConnectionCue.LOST, 600)
        rule.onNodeWithText(offline).assertIsDisplayed()
        repeat(4) {
            step(ConnectionCue.NONE, 80)
            step(ConnectionCue.LOST, 240)
            rule.onNodeWithText(offline).assertIsDisplayed()
            rule.onNodeWithText(available).assertDoesNotExist()
        }
        step(ConnectionCue.OFFLINE_MODE, 600)
        rule.onNodeWithText(context.getString(R.string.offline_mode_title)).assertIsDisplayed()
        step(ConnectionCue.NONE, 500)
        rule.onNodeWithText(available).assertDoesNotExist()
        step(ConnectionCue.LOST, 600)
        step(ConnectionCue.NONE, 500)
        rule.onNodeWithText(available).assertIsDisplayed()
        step(ConnectionCue.NONE, 1600)
        rule.onNodeWithText(available).assertDoesNotExist()
    }

    @Test fun fastAnimationsDoNotShortenNetworkDebounceOrReadingTime() {
        timing.scaleFactor = .2f
        val cue = mutableStateOf(ConnectionCue.NONE)
        val offline = context.getString(R.string.fluid_no_network)
        val available = context.getString(R.string.fluid_network_returned)
        host { FluidConnectionPill(cue.value) }
        rule.mainClock.autoAdvance = false
        fun step(next: ConnectionCue, ms: Long) {
            rule.runOnUiThread { cue.value = next }
            rule.mainClock.advanceTimeBy(ms)
            rule.waitForIdle()
        }
        step(ConnectionCue.LOST, 128)
        rule.onNodeWithText(offline).assertDoesNotExist()
        step(ConnectionCue.NONE, 320)
        rule.onNodeWithText(available).assertDoesNotExist()
        step(ConnectionCue.LOST, 500)
        rule.onNodeWithText(offline).assertIsDisplayed()
        step(ConnectionCue.NONE, 560)
        rule.onNodeWithText(available).assertIsDisplayed()
        step(ConnectionCue.NONE, 1000)
        rule.onNodeWithText(available).assertDoesNotExist()
    }

    @Test fun feedArrivalSettlesAndDoesNotReplayAcrossRefresh() {
        val loading = mutableStateOf(true)
        host {
            val arrival = fluidFeedArrival(loading.value, !loading.value)
            Box(arrival) { Text(if (loading.value) "Loading" else "Results") }
        }
        rule.mainClock.autoAdvance = false
        fun showLoading(value: Boolean, ms: Long) {
            rule.runOnUiThread { loading.value = value }
            rule.mainClock.advanceTimeBy(ms)
            rule.waitForIdle()
        }
        fun top() = rule.onNodeWithText("Results").fetchSemanticsNode().boundsInRoot.top
        showLoading(false, 32)
        val start = top()
        showLoading(false, 400)
        val end = top()
        assertTrue("Expected a single lift, got $start to $end", start > end)
        repeat(8) {
            showLoading(true, 32)
            showLoading(false, 32)
            assertEquals(end, top(), 0.5f)
        }
    }


    @Test fun pressMatchesItsOwnReleaseAndYieldsToReducedMotion() {
        val source = MutableInteractionSource()
        host {
            Box(Modifier.size(80.dp).testTag("press").background(Color.Black)
                .pressScale(source, .6f).background(Color.White))
        }
        val first = PressInteraction.Press(Offset.Zero)
        val second = PressInteraction.Press(Offset(1f, 1f))
        fun isPressed(): Boolean {
            val pixels = rule.onNodeWithTag("press").captureToImage().toPixelMap()
            assertTrue(pixels[pixels.width / 2, pixels.height / 2].red > .9f)
            return pixels[pixels.width / 12, pixels.height / 2].red < .1f
        }
        rule.runOnIdle { source.tryEmit(first) }
        assertTrue(isPressed())
        rule.runOnIdle {
            source.tryEmit(second)
            source.tryEmit(PressInteraction.Cancel(first))
        }
        rule.mainClock.advanceTimeBy(650)
        assertTrue(isPressed())
        rule.runOnIdle { reduced.value = true }
        assertTrue(!isPressed())
        rule.runOnIdle { source.tryEmit(PressInteraction.Release(second)) }
        rule.runOnIdle { source.tryEmit(first) }
        assertTrue(!isPressed())
        rule.runOnIdle { source.tryEmit(PressInteraction.Cancel(first)) }
        rule.runOnIdle { reduced.value = false }
        assertTrue(!isPressed())
    }

    @Test fun disabledControlsCannotTriggerAHintOrClick() {
        var touches = 0
        host {
            Text("Unavailable", modifier = Modifier.pressable(enabled = false, onPressHint = { touches++ }) { touches++ })
        }
        rule.onNodeWithText("Unavailable").performTouchInput { down(center); up() }
        rule.runOnIdle { assertEquals(0, touches) }
    }

    @Test fun searchFocusAndClearSurviveAppearanceChanges() {
        val query = mutableStateOf("")
        var submitted = 0
        host {
            ImmersiveSearchField(query.value, { query.value = it }, { submitted++ })
        }
        val field = rule.onNode(hasSetTextAction())
        repeat(6) { index ->
            field.performClick().performTextInput("abc")
            rule.runOnIdle {
                ThemeModePref.set(context, if (index % 2 == 0) ThemeMode.LIGHT else ThemeMode.DARK)
                TransparencyPref.set(context, Transparency.entries[index % 3])
                FluidMotionPref.set(context, index % 3 != 1)
                reduced.value = index % 3 == 2
            }
            field.assertIsFocused()
            rule.onNodeWithContentDescription(context.getString(R.string.immersive_shell_search_clear)).performClick()
            field.assertIsFocused().performTextInput("new")
            field.performImeAction()
            field.assertIsNotFocused()
            rule.runOnIdle {
                assertEquals("new", query.value)
                assertEquals(index + 1, submitted)
                query.value = ""
            }
        }
    }

    @Test fun earlyLoginDoesNotJumpOrReplayTheWelcomeEntrance() {
        rule.mainClock.autoAdvance = false
        val visible = mutableStateOf(true)
        var taps = 0
        host { WelcomeScreen(visible = visible.value) { taps++; visible.value = false } }
        rule.mainClock.advanceTimeBy(64)
        val button = rule.onNodeWithText(context.getString(R.string.welcome_intro_continue))
        val atPress = button.fetchSemanticsNode().boundsInRoot.top
        button.performClick()
        rule.mainClock.advanceTimeBy(64)
        val onPause = button.fetchSemanticsNode().boundsInRoot.top
        assertEquals(1, taps)
        assertEquals(atPress, onPause, 1.25f)
        rule.mainClock.advanceTimeBy(900)
        assertEquals(onPause, button.fetchSemanticsNode().boundsInRoot.top, 0.5f)
        rule.runOnUiThread { visible.value = true }
        rule.mainClock.advanceTimeBy(800)
        val settled = button.fetchSemanticsNode().boundsInRoot.top
        assertTrue(settled < onPause)
        button.performClick()
        rule.mainClock.advanceTimeBy(64)
        rule.runOnUiThread { visible.value = true }
        rule.mainClock.advanceTimeBy(160)
        assertEquals(2, taps)
        assertEquals(settled, button.fetchSemanticsNode().boundsInRoot.top, 0.5f)
    }

    @Test fun recoveryCardReflowsWithoutHidingItsReasonOrDuplicatingItsAction() {
        val width = mutableStateOf(360.dp)
        val scale = mutableStateOf(1f)
        var calls = 0
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, scale.value),
                LocalReduceMotion provides false,
            ) {
                Box(Modifier.width(width.value)) { ImmersiveFeedbackHost() }
            }
        }
        for ((index, language) in listOf("en", "ta", "hi").withIndex()) {
            val config = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
            val localized = context.createConfigurationContext(config)
            val reason = localized.getString(R.string.flac_queue_paused)
            val label = localized.getString(R.string.flac_play_spotify_once)
            rule.runOnIdle {
                Feedback.show(context, reason, Feedback.Kind.ERROR, Feedback.Action(label) { calls++ })
            }
            val body = rule.onNodeWithText(reason)
            val action = rule.onNodeWithText(label)
            for ((w, font) in listOf(360.dp to 1f, 300.dp to 2f, 320.dp to 1.5f, 300.dp to 2f)) {
                rule.runOnIdle { width.value = w; scale.value = font }
                val message = body.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val button = action.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val detail = "$language $w $font body=$message button=$button"
                assertTrue(detail, message.width >= with(rule.density) { 122.dp.toPx() })
                assertTrue(detail, !message.overlaps(button))
                if (font >= 1.5f) assertTrue(detail, button.top >= message.bottom)
            }
            action.performClick()
            rule.runOnIdle { assertEquals(index + 1, calls) }
        }
    }

    @Test fun aSolidFeedbackCardIsOpaqueOnBothThemes() {
        host { Box(Modifier.fillMaxSize().background(Color.Magenta)) }
        rule.runOnIdle {
            Feedback.show(context, "Example", action = Feedback.Action("Save") {})
        }
        for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            rule.runOnIdle {
                ThemeModePref.set(context, theme)
                TransparencyPref.set(context, Transparency.SOLID)
            }
            val bounds = rule.onNodeWithText("Example").fetchSemanticsNode().boundsInRoot
            val pixels = rule.onRoot().captureToImage().toPixelMap()
            val x = bounds.left.toInt() - with(rule.density) { 6.dp.roundToPx() }
            val ink = pixels[x, bounds.center.y.toInt()]
            assertEquals(Immersive.Raised.red, ink.red, .02f)
            assertEquals(Immersive.Raised.green, ink.green, .02f)
            assertEquals(Immersive.Raised.blue, ink.blue, .02f)
        }
    }

    @Test fun releasingBetweenRowsReturnsToTheSlotWithoutASnap() {
        val entries = List(6) { LibraryEntry("id$it", "Row $it", "", "", true, folderUri = "test:$it") }
        host {
            LibraryList(rememberLazyListState(), {}, false, entries, emptyList(), false, {}, rememberNavController(), level, 1, {})
        }
        val held = rule.onNodeWithText("Row 2")
        fun y() = held.fetchSemanticsNode().boundsInRoot.center.y
        val initial = y()
        rule.mainClock.autoAdvance = false
        held.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(800)
        held.performTouchInput { advanceEventTime(800); moveBy(Offset(0f, 18.dp.toPx())) }
        rule.mainClock.advanceTimeBy(48)
        val lifted = y()
        assertTrue("Finger did not lift the row: $initial -> $lifted", lifted > initial + 4f)
        held.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(48)
        val landing = y()
        assertTrue("Release snapped from $lifted to $landing (target $initial)", landing > initial && landing < lifted)
        rule.mainClock.advanceTimeBy(350)
        assertEquals(initial, y(), .5f)
        assertEquals(LibraryOrder.Sort.ALPHABETICAL, LibraryOrder.sort)
    }

    @Test fun dragList() = exerciseLibrary(false)
    @Test fun dragGrid() = exerciseLibrary(true)

    private fun exerciseLibrary(grid: Boolean) {
        val entries = List(9) { LibraryEntry("id$it", "Row $it", "", "", true, folderUri = "test:$it") }
        host {
            val nav = rememberNavController()
            val sorted = LibraryOrder.arrange(entries, LibraryOrder.sort, LibraryOrder.custom(level), 1)
            if (grid) {
                LibraryGrid(rememberLazyGridState(), {}, sorted, emptyList(), false, {}, nav, level, 1, {})
            } else {
                LibraryList(rememberLazyListState(), {}, false, sorted, emptyList(), false, {}, nav, level, 1, {})
            }
            check(rememberFluidMotion() == (FluidMotionPref.on && !reduced.value))
        }
        fun row(i: Int) = rule.onNodeWithText("Row $i")
        for ((mode, surface) in listOf(true to Transparency.GLASS, false to Transparency.SOLID, true to Transparency.FROSTED)) {
            rule.runOnIdle {
                reduced.value = surface == Transparency.FROSTED
                FluidMotionPref.set(context, mode)
                TransparencyPref.set(context, surface)
                haptics.clear()
            }
            val displacement = row(2).fetchSemanticsNode().boundsInRoot.center - row(1).fetchSemanticsNode().boundsInRoot.center
            fun hold() {
                row(1).performTouchInput { down(center) }
                rule.mainClock.advanceTimeBy(800)
                row(1).performTouchInput { advanceEventTime(800) }
            }
            hold()
            row(1).performTouchInput { moveBy(displacement); cancel() }
            rule.runOnIdle {
                assertEquals(LibraryOrder.Sort.ALPHABETICAL, LibraryOrder.sort)
                assertTrue(LibraryOrder.custom(level).isEmpty())
                assertEquals(listOf(HapticFeedbackType.LongPress), haptics)
            }
            hold()
            row(1).performTouchInput { moveBy(displacement); up() }
            rule.runOnIdle {
                assertEquals(LibraryOrder.Sort.CUSTOM, LibraryOrder.sort)
                assertEquals("test:2", LibraryOrder.custom(level).first())
                assertEquals(2, haptics.count { it == HapticFeedbackType.LongPress })
            }
            if (mode && !reduced.value) {
                rule.onNodeWithText(context.getString(R.string.undo)).performClick()
            } else {
                rule.runOnIdle {
                    assertEquals(null, Feedback.current)
                    LibraryOrder.saveCustom(level, emptyList())
                    LibraryOrder.choose(LibraryOrder.Sort.ALPHABETICAL)
                }
            }
            rule.runOnIdle { assertEquals(LibraryOrder.Sort.ALPHABETICAL, LibraryOrder.sort) }
        }
    }
}
