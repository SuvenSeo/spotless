/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.navigation

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.look.LocalReduceMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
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
@Config(sdk = [35], application = android.app.Application::class)
class ClassicTabRetapTest {
    @get:Rule val rule = createComposeRule()
    private val taps = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Same MutatePriority used by scroll gestures; the next click must still get a subscription. */
    @Test fun interruptingAnAnimatedReturnDoesNotBreakSubsequentTaps() {
        lateinit var list: LazyListState
        lateinit var scope: CoroutineScope
        var before = 0
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides false) {
                list = rememberLazyListState(initialFirstVisibleItemIndex = 50)
                scope = rememberCoroutineScope()
                ObserveTabReselect(taps, list) { before++ }
                LazyColumn(Modifier.size(240.dp), state = list) {
                    items(200) { Box(Modifier.height(64.dp)) }
                }
            }
        }
        rule.runOnIdle { assertEquals(1, taps.subscriptionCount.value) }
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnUiThread { assertTrue(taps.tryEmit(Unit)) }
            rule.mainClock.advanceTimeBy(48)
            rule.runOnUiThread {
                assertTrue("animation must actually be running before interruption", list.isScrollInProgress)
                scope.launch { list.scroll(MutatePriority.UserInput) { scrollBy(16f) } }
            }
            rule.mainClock.advanceTimeBy(64)
            rule.runOnUiThread {
                assertTrue(list.firstVisibleItemIndex > 0)
                assertEquals(1, taps.subscriptionCount.value)
                assertTrue(taps.tryEmit(Unit))
            }
        } finally { rule.mainClock.autoAdvance = true }
        rule.runOnIdle {
            assertEquals(2, before)
            assertEquals(0, list.firstVisibleItemIndex)
            assertEquals(0, list.firstVisibleItemScrollOffset)
        }
    }

    @Test fun reducedListAndGridRetapsSnapAndFocusWithoutAnAnimation() {
        lateinit var list: LazyListState
        lateinit var grid: LazyGridState
        var focus = 0
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                list = rememberLazyListState(initialFirstVisibleItemIndex = 55)
                grid = rememberLazyGridState(initialFirstVisibleItemIndex = 60)
                ObserveTabReselect(taps, list) { focus++ }
                ObserveTabReselect(taps, grid)
                androidx.compose.foundation.layout.Column {
                    LazyColumn(Modifier.size(160.dp), state = list) {
                        items(200) { Box(Modifier.height(32.dp)) }
                    }
                    LazyVerticalGrid(GridCells.Fixed(2), Modifier.size(160.dp), state = grid) {
                        items(200) { Box(Modifier.height(32.dp)) }
                    }
                }
            }
        }
        rule.runOnIdle {
            assertEquals(55, list.firstVisibleItemIndex)
            assertEquals(60, grid.firstVisibleItemIndex)
            assertEquals(2, taps.subscriptionCount.value)
        }
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnUiThread { assertTrue(taps.tryEmit(Unit)) }
            rule.mainClock.advanceTimeByFrame()
            rule.runOnUiThread {
                assertEquals(0, list.firstVisibleItemIndex)
                assertEquals(0, grid.firstVisibleItemIndex)
                assertEquals(1, focus)
                assertTrue(taps.tryEmit(Unit)) // already at the top: Search must still request focus
            }
            rule.mainClock.advanceTimeByFrame()
            rule.runOnUiThread { assertEquals(2, focus) }
        } finally { rule.mainClock.autoAdvance = true }
    }
}
