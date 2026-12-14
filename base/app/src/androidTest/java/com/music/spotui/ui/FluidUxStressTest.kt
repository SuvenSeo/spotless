/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.myspoti.engine.R
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.local.LibraryOrder
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.feedback.ImmersiveFeedbackHost
import com.music.spotui.ui.immersive.components.ConnectionCue
import com.music.spotui.ui.immersive.components.FluidConnectionPill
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Offline fixtures only: no signed-in session, network playback or device hardware required. */
@RunWith(AndroidJUnit4::class)
class FluidUxStressTest {
    @get:Rule val rule = createComposeRule()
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

    @Before fun start() {
        rule.runOnUiThread {
            oldSort = LibraryOrder.sort
            oldFluid = FluidMotionPref.on
            oldSurface = TransparencyPref.current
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
            LibraryOrder.saveCustom(level, oldOrder)
            LibraryOrder.choose(oldSort)
        }
    }

    private fun host(content: @Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(
                LocalImmersiveHaze provides rememberImmersiveHazeState(),
                LocalImmersiveBackdrop provides rememberImmersiveBackdrop(),
                LocalImmersiveChrome provides rememberImmersiveChromeState(),
                LocalReduceMotion provides reduced.value,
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
