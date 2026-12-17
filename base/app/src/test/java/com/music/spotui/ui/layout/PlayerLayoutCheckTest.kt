/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.ui.immersive.player.ImmersivePlayer
import com.music.spotui.ui.immersive.player.ImmersivePlayerActions
import com.music.spotui.ui.immersive.player.ImmersivePlayerState
import com.music.spotui.ui.immersive.player.ImmersiveRepeat
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.LocalImmersiveChrome
import com.music.spotui.ui.immersive.shell.LocalImmersiveHaze
import com.music.spotui.ui.immersive.shell.rememberImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.rememberImmersiveChromeState
import com.music.spotui.ui.immersive.shell.rememberImmersiveHazeState
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The player, rendered off-device at a phone's size and read back as a layout tree, in its styles
 * and both orientations. 7.0.0 shipped a player whose controls column collapsed to nothing and no
 * test saw it: this one fails if any control loses its size, if the sleeve squeezes the controls
 * off the page, or if the screen's own controls are missing.
 *
 * The two drawings: Original ([PlayerStyle.ORIGINAL]) and Full bleed ([PlayerStyle.FULL_BLEED]).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class PlayerLayoutCheckTest {
    @get:Rule val rule = createComposeRule()

    private val label = "Breathe Deeper"
    private val artist = "Tame Impala"
    private val cover = "" // no network: the sleeve is the app's own placeholder

    private val state = ImmersivePlayerState(
        title = label,
        artist = artist,
        album = "The Slow Rush",
        coverUrl = cover,
        playing = true,
        positionMs = { 74_000L },
        durationMs = 372_000L,
        shuffle = true,
        repeatMode = ImmersiveRepeat.ALL,
        liked = true,
    )

    @Before fun style() {
        // PlayerStylePref reads the app's context when it is first touched: the graph is up by now.
        PlayerStylePref.set(RuntimeEnvironment.getApplication(), PlayerStyle.ORIGINAL)
    }

    private fun show(style: PlayerStyle, glass: Boolean) {
        PlayerStylePref.set(RuntimeEnvironment.getApplication(), style)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val haze = rememberImmersiveHazeState()
            val page = rememberImmersiveBackdrop()
            val chrome = rememberImmersiveChromeState()
            CompositionLocalProvider(
                LocalImmersiveHaze provides haze,
                LocalImmersiveBackdrop provides if (glass) page else null,
                LocalImmersiveChrome provides chrome,
            ) {
                Box(Modifier.fillMaxSize()) {
                    ImmersivePlayer(state, ImmersivePlayerActions(), Modifier.fillMaxSize())
                }
            }
        }
        // The player never idles: its clock, the marquee, the playhead. Time is moved by hand.
        rule.mainClock.advanceTimeBy(1_000)
    }

    /** The controls every player drawing has, whatever its shape. */
    private fun assertControls(name: String) {
        LayoutChecks.check(rule, name)
        val context = RuntimeEnvironment.getApplication()
        LayoutChecks.assertShowsControl(rule, context.getString(R.string.immersive_player_next))
        LayoutChecks.assertShowsControl(rule, context.getString(R.string.immersive_player_previous))
        LayoutChecks.assertShowsControl(rule, context.getString(R.string.immersive_player_pause))
        LayoutChecks.assertShowsControl(rule, context.getString(R.string.playback_seek_description))
        LayoutChecks.assertShowsText(rule, label)
        LayoutChecks.assertShowsText(rule, artist)
    }

    // ── Original ────────────────────────────────────────────────────────────

    @Test fun originalPortrait() {
        show(PlayerStyle.ORIGINAL, glass = false)
        assertControls("player/original/411x891")
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun originalPortraitNarrow() {
        show(PlayerStyle.ORIGINAL, glass = false)
        assertControls("player/original/320x700")
    }

    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun originalLandscape() {
        show(PlayerStyle.ORIGINAL, glass = false)
        assertControls("player/original/891x411")
    }

    // ── Full bleed ──────────────────────────────────────────────────────────

    @Test fun fullBleedPortrait() {
        show(PlayerStyle.FULL_BLEED, glass = false)
        assertControls("player/fullbleed/411x891")
    }

    @Config(qualifiers = "w320dp-h700dp-xhdpi")
    @Test fun fullBleedPortraitNarrow() {
        show(PlayerStyle.FULL_BLEED, glass = false)
        assertControls("player/fullbleed/320x700")
    }

    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    @Test fun fullBleedLandscape() {
        show(PlayerStyle.FULL_BLEED, glass = false)
        assertControls("player/fullbleed/891x411")
    }
    @Config(qualifiers = "w740dp-h320dp-land-xhdpi", fontScale = 1.7f)
    @Test fun shortFullBleedKeepsFooterAndNamedCloseInView() {
        show(PlayerStyle.FULL_BLEED, glass = false)
        val context = RuntimeEnvironment.getApplication()
        for (res in listOf(R.string.immersive_player_lyrics, R.string.fullbleed_audio_output, R.string.immersive_player_queue,
            R.string.immersive_player_previous, R.string.immersive_player_pause, R.string.immersive_player_next)) {
            rule.onNodeWithContentDescription(context.getString(res)).assertIsDisplayed().assertHeightIsAtLeast(47.dp)
        }
        rule.onNodeWithContentDescription(context.getString(R.string.immersive_player_dismiss))
            .assertIsDisplayed().assertHasClickAction()
        rule.onNode(hasContentDescription(context.getString(R.string.fullbleed_artwork_description)) and hasClickAction())
            .assertDoesNotExist()
    }

    @Test fun originalHandleNamesItsDismissAction() {
        show(PlayerStyle.ORIGINAL, glass = false)
        val context = RuntimeEnvironment.getApplication()
        rule.onNodeWithContentDescription(context.getString(R.string.immersive_player_dismiss))
            .assertIsDisplayed().assertHasClickAction()
    }

    @Config(qualifiers = "w740dp-h320dp-land-xhdpi", fontScale = 1.7f)
    @Test fun shortOriginalKeepsTransportAndActionRowInView() {
        show(PlayerStyle.ORIGINAL, glass = false)
        val context = RuntimeEnvironment.getApplication()
        for (res in listOf(R.string.immersive_player_previous, R.string.immersive_player_pause, R.string.immersive_player_next)) {
            rule.onNodeWithContentDescription(context.getString(res)).assertIsDisplayed().assertHeightIsAtLeast(47.dp)
        }
        for (res in listOf(R.string.immersive_player_lyrics, R.string.immersive_player_queue)) {
            rule.onNodeWithContentDescription(context.getString(res)).assertIsDisplayed().assertHeightIsAtLeast(43.dp)
        }
    }
}
