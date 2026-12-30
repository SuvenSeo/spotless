/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.viewmodel.compose.viewModel
import app.myspoti.engine.R
import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.Lyrics
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.viewmodel.LyricsViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
class FluidPlayerLyricMotionTest {
    @get:Rule val rule = createComposeRule()

    @Test fun syncedLinesMoveOnlyInFluidModeAndStillFollowTheSource() {
        val app = RuntimeEnvironment.getApplication()
        val saved = FluidMotionPref.on
        val reduced = mutableStateOf(false)
        val words = listOf("First signal", "Second signal", "Third signal")
        val lyrics = Lyrics(words.mapIndexed { i, text -> LyricLine(i * 10_000L, text) }, synced = true, language = "en")
        lateinit var fixture: MutableStateFlow<LyricsViewModel.State>
        fun line(i: Int) = rule.onNodeWithContentDescription(
            app.getString(R.string.immersive_lyrics_line_a11y, words[i], i + 1, words.size),
        ).assertIsDisplayed()
        fun bounds(i: Int) = line(i).fetchSemanticsNode().boundsInRoot
        fun ink(i: Int): Float {
            val pixels = line(i).captureToImage().toPixelMap()
            var peak = 0f
            for (y in 0 until pixels.height step 2) for (x in 0 until pixels.width step 2) {
                peak = maxOf(peak, pixels[x, y].red)
            }
            return peak
        }
        fun frame(ms: Long) {
            // Drain recomposition/layout before sampling the draw-only graphics layer.
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(ms)
            rule.onRoot().captureToImage()
        }
        try {
            FluidMotionPref.set(app, false)
            rule.mainClock.autoAdvance = false
            rule.setContent {
                val vm: LyricsViewModel = viewModel()
                LaunchedEffect(vm) {
                    fixture = vm.state as MutableStateFlow<LyricsViewModel.State>
                    fixture.value = LyricsViewModel.State.Loaded(lyrics)
                }
                CompositionLocalProvider(LocalReduceMotion provides reduced.value) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        ImmersiveLyricsPanel(Modifier.fillMaxSize())
                    }
                }
            }
            frame(640)
            val first = bounds(0)
            val next = bounds(1)
            val bright = ink(1)
            assertTrue("The incoming lyric should be visible", bright > .4f)
            assertEquals(first.width, next.width, 1f)
            val position = currentLyricsPosition()
            rule.runOnUiThread { FluidMotionPref.set(app, true) }
            val widths = List(8) {
                frame(32)
                bounds(1).width
            }
            frame(640)
            val settled = bounds(1)
            println("PANEL-GEOMETRY lyrics start=$next samples=$widths settled=$settled ink=$bright after=${ink(1)}")
            assertTrue("No snap or dead spring: $widths", widths.any { it < next.width - 1f && it > settled.width + 1f })
            assertTrue("No bounce on lyrics: $widths", widths.zipWithNext().all { (a, b) -> b <= a + .5f })
            assertEquals(next.width * .928f, settled.width, 2f)
            assertEquals(next.center.y, settled.center.y, 2f)
            assertEquals(bright, ink(1), .035f)
            assertEquals(first, bounds(0))
            rule.runOnUiThread { reduced.value = true }
            frame(64)
            assertEquals(next.width, bounds(1).width, 1f)
            rule.runOnUiThread { reduced.value = false }
            frame(640)
            assertEquals(settled.width, bounds(1).width, 1f)

            // A provider corrects the second line to the same onset as the first. The source
            // stays paused: the newest line at that timestamp owns the emphasis, not a timer.
            rule.runOnUiThread {
                val corrected = lyrics.lines.toMutableList()
                corrected[1] = corrected[1].copy(timeMs = 0L)
                fixture.value = LyricsViewModel.State.Loaded(lyrics.copy(lines = corrected))
            }
            frame(850)
            assertEquals(position, currentLyricsPosition())
            assertEquals(next.width, bounds(1).width, 1f)
            assertEquals(settled.width, bounds(2).width, 1f)
            rule.runOnUiThread { FluidMotionPref.set(app, false) }
            frame(650)
            assertEquals(next.width, bounds(2).width, 1f)
        } finally {
            FluidMotionPref.set(app, saved)
        }
    }
}
