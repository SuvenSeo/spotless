/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import android.app.Application
import android.graphics.Insets
import android.graphics.Rect
import android.view.DisplayCutout
import android.view.View
import android.view.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import app.myspoti.engine.R
import com.music.spotui.data.preferences.PlayerStyle
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.ui.look.LocalReduceMotion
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

/** Simulates real Android WindowInsets on each side, not a Samsung hardware or refresh-rate claim. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w891dp-h411dp-land-xhdpi",
    application = app.myspoti.MyspotiApplication::class)
class WidePlayerInsetTest {
    @get:Rule val rule = createComposeRule()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private var original: PlayerStyle? = null
    private lateinit var host: View

    @After fun restoreFixture() { original?.let { PlayerStylePref.set(app, it) } }

    @Test fun eitherSideCutoutAndNavigationBarLeaveTransportFullyInsideSafeBounds() {
        original = PlayerStylePref.style
        PlayerStylePref.set(app, PlayerStyle.FULL_BLEED)
        rule.mainClock.autoAdvance = false
        var taps = 0
        rule.setContent {
            host = LocalView.current
            CompositionLocalProvider(LocalReduceMotion provides true) {
                ImmersivePlayer(
                    state = ImmersivePlayerState(title = "Signal", artist = "Local fixture", playing = true,
                        positionMs = { 5_000L }, durationMs = 120_000L),
                    actions = ImmersivePlayerActions(playPause = { taps++ }),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        rule.mainClock.advanceTimeBy(700)
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val w = root.width.toInt()
        fun testSide(cameraLeft: Boolean) {
            val camera = if (cameraLeft) DisplayCutout(Insets.of(72, 0, 0, 0),
                Rect(0, 120, 72, 210), null, null, null) else DisplayCutout(Insets.of(0, 0, 72, 0),
                null, null, Rect(w - 72, 120, w, 210), null)
            val left = if (cameraLeft) 72 else 118
            val right = if (cameraLeft) 118 else 72
            val nav = if (cameraLeft) Insets.of(0, 0, 118, 16) else Insets.of(118, 0, 0, 16)
            rule.runOnIdle {
                host.dispatchApplyWindowInsets(WindowInsets.Builder().setDisplayCutout(camera)
                    .setInsets(WindowInsets.Type.navigationBars(), nav).setVisible(WindowInsets.Type.navigationBars(), true)
                    .setInsets(WindowInsets.Type.tappableElement(), nav).build())
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            for (res in listOf(R.string.immersive_player_previous, R.string.immersive_player_pause,
                R.string.immersive_player_next, R.string.immersive_player_lyrics,
                R.string.fullbleed_audio_output, R.string.immersive_player_queue)) {
                val b = rule.onNodeWithContentDescription(app.getString(res)).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue("Control ${app.getString(res)} bounds=$b, required margins=$left/$right", b.left >= root.left + left - 1 &&
                    b.right <= root.right - right + 1 && b.top >= root.top && b.bottom <= root.bottom - 15)
            }
            rule.onNodeWithContentDescription(app.getString(R.string.immersive_player_pause))
                .performTouchInput { click() }
        }
        testSide(true)
        testSide(false)
        assertEquals(2, taps)
    }
}
