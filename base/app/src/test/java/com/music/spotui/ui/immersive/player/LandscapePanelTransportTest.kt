/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.viewmodel.compose.viewModel
import app.myspoti.engine.R
import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.Lyrics
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.look.LocalReduceMotion
import com.music.spotui.ui.viewmodel.LyricsViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A rotated phone, not a tablet: a visible panel must never take away Play/Pause. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w891dp-h411dp-land-xxhdpi",
    application = app.myspoti.MyspotiApplication::class)
class LandscapePanelTransportTest {
    @get:Rule val rule = createComposeRule()
    private val app: android.app.Application get() = RuntimeEnvironment.getApplication()
    private val queue get() = SongPlayer.engineQueue as MutableState<SongPlayer.EngineQueue>
    private var previousQueue: SongPlayer.EngineQueue? = null
    private var previousStyle: PlayerStyle? = null
    private var previousMotion: Boolean? = null
    private lateinit var back: OnBackPressedDispatcher
    private var playCount = 0
    private var closeCount = 0
    private val queueMarker = "Crescent over the station"
    private val lyricMarker = "One lantern by the sea"

    @After fun restoreFixture() {
        previousQueue?.let { queue.value = it }
        previousStyle?.let { PlayerStylePref.set(app, it) }
        previousMotion?.let { FluidMotionPref.set(app, it) }
    }

    private fun show(initiallyPlaying: Boolean, longFixture: Boolean = false) {
        previousMotion = FluidMotionPref.on
        FluidMotionPref.set(app, true)
        previousStyle = PlayerStylePref.style
        PlayerStylePref.set(app, PlayerStyle.FULL_BLEED)
        previousQueue = queue.value
        val now = SongsModel(1, "Summer Window", "Local fixture", "QA", "", "local:fixture-1")
        val next = now.copy(id = 2, title = queueMarker, url = "local:fixture-2")
        val upcoming = if (longFixture) (2..64).map { entry ->
            val item = next.copy(id = entry, title = "Local queue fixture $entry", url = "local:fixture-$entry")
            SongPlayer.QueueItem(item, item.url, entry.toString(), SongPlayer.LOCAL)
        } else listOf(SongPlayer.QueueItem(next, next.url, "2", SongPlayer.LOCAL))
        queue.value = SongPlayer.EngineQueue(current = now, queued = upcoming)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            val vm: LyricsViewModel = viewModel()
            remember(vm) {
                (vm.state as MutableStateFlow<LyricsViewModel.State>).value = LyricsViewModel.State.Loaded(
                    Lyrics(
                        if (longFixture) (0..54).map { line ->
                            LyricLine(line * 4_000L, "Fictional lyric line number $line")
                        } else listOf(LyricLine(0, lyricMarker), LyricLine(4_000L, "Across the bay")),
                        synced = longFixture, language = "en"))
                Unit
            }
            var playing by remember { mutableStateOf(initiallyPlaying) }
            CompositionLocalProvider(LocalReduceMotion provides false) {
                ImmersivePlayer(
                    state = ImmersivePlayerState(title = "Summer Window", artist = "QA",
                        playing = playing, positionMs = { 15000L }, durationMs = 180000L),
                    actions = ImmersivePlayerActions(
                        playPause = { playCount++; playing = !playing },
                        close = { closeCount++ }),
                    modifier = Modifier.fillMaxSize().playerTouchShield(),
                )
            }
        }
        settle()
        val config = app.resources.configuration
        assertTrue("Fixture must be a wide landscape phone, not portrait or tablet: " +
            "${config.screenWidthDp} x ${config.screenHeightDp}",
            config.screenWidthDp >= 520 && config.screenHeightDp in 300..479)
    }

    private fun settle() {
        // Flush dispatcher-to-composition work before driving animations; an outgoing
        // AnimatedContent branch remains in semantics until the last draw and disposal.
        repeat(4) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(250L)
            rule.onRoot().captureToImage()
        }
    }

    private fun control(id: Int) = rule.onNodeWithContentDescription(app.getString(id))
    private fun touch(id: Int) {
        control(id).assertIsDisplayed().performTouchInput { click() }
        settle()
    }

    private fun exercise(open: Int, marker: String, initiallyPlaying: Boolean) {
        show(initiallyPlaying)
        val transport = if (initiallyPlaying) R.string.immersive_player_pause else R.string.immersive_player_play
        val toggled = if (initiallyPlaying) R.string.immersive_player_play else R.string.immersive_player_pause
        control(transport).assertIsDisplayed()
        touch(open)
        val panelItem = if (open == R.string.immersive_player_lyrics)
            rule.onNodeWithContentDescription(marker, substring = true)
        else control(R.string.immersive_queue_select) // stable heading action; the queued row may need scrolling
        panelItem.assertIsDisplayed()
        // A panel selection or a cancelled system Back must never close the sheet or toggle playback.
        fun event(p: Float) = BackEventCompat(200f * p, 100f, p, BackEventCompat.EDGE_LEFT)
        rule.runOnUiThread { back.dispatchOnBackStarted(event(0f)) }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { back.dispatchOnBackProgressed(event(.6f)) }
        rule.mainClock.advanceTimeBy(64L)
        rule.runOnUiThread { back.dispatchOnBackCancelled() }
        settle()
        panelItem.assertIsDisplayed()
        assertEquals(0, closeCount)
        assertEquals(0, playCount)
        try { control(transport).assertIsDisplayed() } catch (e: AssertionError) {
            throw AssertionError("OPEN_PANEL_LOST_TRANSPORT: panel is visible, transport missing", e)
        }
        touch(transport)
        assertEquals("One pointer tap must invoke exactly one real transport action", 1, playCount)
        control(toggled).assertIsDisplayed()
        panelItem.assertIsDisplayed()
        // A new committed gesture is a distinct OS interaction, not the tail of the
        // previously cancelled gesture. Keep both dispatch paths explicit.
        rule.runOnUiThread { back.dispatchOnBackStarted(event(0f)) }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { back.dispatchOnBackProgressed(event(.8f)) }
        rule.mainClock.advanceTimeBy(64L)
        rule.runOnUiThread { back.onBackPressed() }
        settle()
        panelItem.assertDoesNotExist()
        control(open).assertIsDisplayed()
        control(toggled).assertIsDisplayed()
        assertEquals("Back from an open panel must not dismiss the player", 0, closeCount)
        assertEquals(1, playCount)
    }

    @Test fun queueRetainsPlayThroughCancelledAndCommittedBack() =
        exercise(R.string.immersive_player_queue, queueMarker, initiallyPlaying = false)

    @Test fun lyricsRetainsPauseThroughCancelledAndCommittedBack() =
        exercise(R.string.immersive_player_lyrics, lyricMarker, initiallyPlaying = true)

    private fun rawScroll(open: Int, tag: String) {
        show(initiallyPlaying = true, longFixture = true)
        touch(open)
        val panelTag = hasTestTag(tag)
        val vertical = hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        val list = rule.onNode(vertical and (panelTag or hasAnyAncestor(panelTag)), useUnmergedTree = true)
            .assertIsDisplayed()
        val before = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        list.performTouchInput {
            // Deliberately start left-of-center: not on a queue handle and away from the
            // OS edge. Moving a finger must scroll instead of dragging the player down.
            val x = width * .37f
            swipe(Offset(x, height * .84f), Offset(x, height * .30f), durationMillis = 520L)
        }
        settle()
        val after = list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        assertTrue("A real pointer swipe in $tag must scroll: $before -> $after", after > before)
        assertEquals("A panel scroll must not toggle playback", 0, playCount)
        assertEquals("A panel scroll must not dismiss the player", 0, closeCount)
        control(R.string.immersive_player_pause).assertIsDisplayed()
    }

    @Test fun longQueueScrollsWithRawPointerWithoutDismissingOrChangingPlayback() =
        rawScroll(R.string.immersive_player_queue, "wideQueue")

    @Test fun longLyricsScrollWithRawPointerWithoutDismissingOrChangingPlayback() =
        rawScroll(R.string.immersive_player_lyrics, "wideLyrics")


    @Test
    @Config(qualifiers = "w800dp-h340dp-land-xxhdpi")
    fun enteringQueueNeverShrinksTheVisiblePauseTargetBelow48Dp() {
        show(initiallyPlaying = true, longFixture = true)
        val scale = app.resources.displayMetrics.density
        val min = 48f * scale
        val button = control(R.string.immersive_player_pause)
        fun sample(frame: String) {
            val area = button.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("EARLY_TRANSPORT_TARGET: $frame visible Pause ${area.width / scale}x${area.height / scale} dp",
                area.width >= min - 1f && area.height >= min - 1f)
        }
        sample("before entry")
        // Do not call touch(), which settles all of the animations before it returns.
        control(R.string.immersive_player_queue).assertIsDisplayed().performTouchInput { click() }
        var total = 0L
        listOf(16L, 16L, 32L, 64L, 128L).forEach { delta ->
            total += delta
            rule.mainClock.advanceTimeBy(delta)
            rule.waitForIdle()
            rule.onRoot().captureToImage() // measure the actually drawn frame
            sample("t=$total ms")
        }
        button.performTouchInput { click() }
        settle()
        rule.onNodeWithTag("wideQueue").assertIsDisplayed()
        control(R.string.immersive_player_play).assertIsDisplayed()
        assertEquals("Exactly one raw Pause action after opening Queue", 1, playCount)
        assertEquals(0, closeCount)
    }
}
