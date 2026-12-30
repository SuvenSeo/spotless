/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performClick
import app.myspoti.engine.R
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
class FullBleedControlLayoutTest {
    @get:Rule val rule = createComposeRule()

    @Test fun sourceSitsUnderUnchangedScrubberAndSkipsStillWork() {
        val app = RuntimeEnvironment.getApplication()
        val showSource = mutableStateOf(false)
        var taps = 0
        var holds = 0
        val sourceMark = mutableStateOf(SourceMark.SPOTIFY)
        var previous = 0
        var next = 0
        val playback = ImmersivePlayerState(
            title = "Daylight", artist = "Maroon 5", coverUrl = "",
            playing = false, buffering = false, positionMs = { 15_000L }, durationMs = 180_000L,
            shuffle = false, repeatMode = ImmersiveRepeat.OFF, liked = false,
        )
        rule.setContent {
            Column {
                OriginalScrubber(playback, {}, centerLabel = if (showSource.value) {
                    {
                        val label = if (sourceMark.value == SourceMark.SPOTIFY) "Spotify" else "Lossless"
                        SourceMarkRow(sourceMark.value, label, { taps++ }, { holds++ })
                    }
                } else null)
                OriginalTransportRow(false, false, false, { previous++ }, {}, { next++ }, appleSkipIcons = true)
            }
        }
        val seek = rule.onNodeWithContentDescription(app.getString(R.string.playback_seek_description)).assertIsDisplayed()
        val original = seek.fetchSemanticsNode().boundsInRoot
        rule.runOnIdle { showSource.value = true }
        val shown = seek.fetchSemanticsNode().boundsInRoot
        val source = rule.onNodeWithText("Spotify").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(original.height, shown.height, 0.1f)
        assertTrue(source.top >= shown.bottom - 9f)
        assertEquals(shown.center.x, source.center.x, 2f)
        rule.onNodeWithText("Spotify").performClick()
        rule.runOnIdle { sourceMark.value = SourceMark.LOSSLESS }
        val lossless = rule.onNodeWithText("Lossless").assertIsDisplayed()
        assertEquals(shown.center.x, lossless.fetchSemanticsNode().boundsInRoot.center.x, 2f)
        lossless.performClick()
        lossless.performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(2, taps)
        assertEquals(1, holds)
        rule.onNodeWithContentDescription(app.getString(R.string.immersive_player_previous)).performClick()
        rule.onNodeWithContentDescription(app.getString(R.string.immersive_player_next)).performClick()
        assertEquals(1, previous)
        assertEquals(1, next)
    }
}
