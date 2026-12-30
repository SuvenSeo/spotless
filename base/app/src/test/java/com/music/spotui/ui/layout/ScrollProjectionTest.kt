/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.immersive.podcast.rememberHeaderCollapse
import com.music.spotui.ui.immersive.screens.gridCollapse
import com.music.spotui.ui.immersive.screens.rememberHeaderTop
import com.music.spotui.ui.immersive.screens.rememberImmersiveArtworkCollapse
import com.music.spotui.ui.immersive.shell.rememberTopBarCollapse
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
class ScrollProjectionTest {
    @get:Rule val rule = createComposeRule()

    /** Counts only isolated layer evaluations, not backdrop draws, frame timing, or UI recompositions. */
    @Test fun parkedLayersStayStillUntilTheFirstPixelBackIntoView() {
        val list = LazyListState()
        val grid = LazyGridState()
        val page = ScrollState(0)
        val titleY = mutableFloatStateOf(500f)
        val counts = IntArray(7)
        val values = FloatArray(7)
        var parkedY = 0f
        var headerUpdates = 0
        rule.setContent {
            Box {
                Row {
                    LazyColumn(state = list, modifier = Modifier.size(100.dp, 200.dp)) {
                        items(5_000) { Spacer(Modifier.size(48.dp)) }
                    }
                    LazyVerticalGrid(columns = GridCells.Fixed(2), state = grid, modifier = Modifier.size(100.dp, 200.dp)) {
                        items(5_000) { Spacer(Modifier.size(48.dp)) }
                    }
                    Box(Modifier.size(100.dp, 200.dp).verticalScroll(page)) { Spacer(Modifier.size(48.dp, 6000.dp)) }
                }
                val reads = listOf(
                    rememberTopBarCollapse(list, 24.dp),
                    rememberTopBarCollapse(list),
                    rememberTopBarCollapse(page),
                    gridCollapse(grid),
                    rememberHeaderCollapse(list),
                    rememberImmersiveArtworkCollapse(titleY),
                    rememberImmersiveArtworkCollapse(titleY, listState = list),
                )
                reads.forEachIndexed { index, read ->
                    Box(Modifier.size(16.dp).graphicsLayer {
                        alpha = read()
                        values[index] = alpha
                        counts[index]++
                    })
                }
                val header = list.rememberHeaderTop(400f)
                Box(Modifier.size(16.dp).graphicsLayer {
                    translationY = header()
                    parkedY = translationY
                    headerUpdates++
                })
            }
        }

        fun move(row: Int, offset: Int) {
            rule.runOnIdle {
                list.requestScrollToItem(row, offset)
                grid.requestScrollToItem(row * 2, offset)
                val position = row * 96 + offset // 48 dp at xhdpi
                page.dispatchRawDelta((position - page.value).toFloat())
                titleY.floatValue = 500f - position
            }
            rule.waitForIdle()
            assertEquals(if (row == 0) -offset.toFloat() else -800f, parkedY, 0f)
            if (row == 0) {
                assertEquals((offset / 48f).coerceAtMost(1f), values[0], 0.0001f)
                for (index in 1..3) assertEquals((offset / 80f).coerceAtMost(1f), values[index], 0.0001f)
            }
        }
        for (offset in listOf(0, 1, 47, 48, 79, 80, 81)) move(0, offset)
        // Jump completely over the hero. Its title might never have been measured below the bar.
        move(2, 0)
        assertEquals(0f, values[5], 0f)
        assertEquals(1f, values[6], 0f)
        move(10, 0)
        assertTrue(values.all { it == 1f })
        counts.fill(0)
        headerUpdates = 0
        repeat(12) { move(11 + it, it) }
        assertEquals(0, headerUpdates)
        assertTrue("unchanged layer updates: ${counts.toList()}", counts.all { it == 0 })
        for (offset in listOf(81, 80, 79, 48, 47, 1, 0)) move(0, offset)
        assertEquals(0f, values[5], 0f)
        assertEquals(0f, values[6], 0f)
    }
}
