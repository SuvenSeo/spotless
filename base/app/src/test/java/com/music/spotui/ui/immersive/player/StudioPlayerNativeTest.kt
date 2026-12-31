/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.music.spotui.di.Graph
import java.io.File
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The mounted, production Compose renderer with a test clock and generated local artwork.
 * Host fixtures never escape the test source set. No network, Spotify account or audio service.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xxhdpi", application = Application::class)
class StudioPlayerNativeTest {
    @get:Rule val rule = createComposeRule()

    @Before
    fun bindGraphApplication() {
        // The real speed note reads EqualizerPref. Attach a test context before Compose mounts
        // it, without starting Graph's audio engines or a signed-in session.
        val app: Application = ApplicationProvider.getApplicationContext()
        Graph::class.java.getDeclaredField("app").apply { isAccessible = true }.set(Graph, app)
    }

    @Test fun controlsSwipeAndSeekDispatchThroughExistingActions() {
        var openQueue = 0
        var more = 0
        var next = 0
        var played = 0
        var seek = -1L
        val liked = mutableStateOf(false)
        rule.setContent {
            StudioPlayerCanvas(
                state = sample.copy(liked = liked.value, seekLengthMs = { 200_000L }),
                actions = ImmersivePlayerActions(
                    playPause = { played++ }, next = { next++ },
                    seekTo = { seek = it }, toggleLike = { liked.value = !liked.value },
                ),
                nextArtwork = "",
                onQueue = { openQueue++ }, onMore = { more++ },
            )
        }
        rule.onNodeWithTag("studio_play").performClick()
        rule.onNodeWithTag("studio_like").performClick()
        rule.onNodeWithTag("studio_queue").performClick()
        rule.onNodeWithTag("studio_more").performClick()
        rule.onNodeWithTag("studio_seek").performSemanticsAction(SemanticsActions.SetProgress) { action ->
            assertTrue(action(.75f))
        }
        rule.onNodeWithTag("studio_sleeves").performTouchInput { swipeLeft() }
        rule.runOnIdle {
            assertEquals(1, played)
            assertTrue(liked.value)
            assertEquals(1, openQueue)
            assertEquals(1, more)
            assertEquals(150_000L, seek)
            assertEquals(1, next)
        }
    }

    @Test fun aTapOnTheSleevePutsTheControlsAwayAndNoneIsPressedUnseen() {
        var played = 0
        rule.setContent {
            StudioPlayerCanvas(sample, ImmersivePlayerActions(playPause = { played++ }), "", {}, {})
        }
        rule.onNodeWithTag("studio_sleeves").performClick()
        rule.waitForIdle()
        // The first touch where Play stood brings the controls back; the second one plays.
        rule.onNodeWithTag("studio_play").performClick()
        rule.runOnIdle { assertEquals(0, played) }
        rule.onNodeWithTag("studio_play").performClick()
        rule.runOnIdle { assertEquals(1, played) }
    }

    @Test fun unavailableDurationHasNoSeekTarget() {
        rule.setContent {
            StudioPlayerCanvas(sample.copy(durationMs = 0L, buffering = true), ImmersivePlayerActions(), "", {}, {})
        }
        rule.onNodeWithTag("studio_seek").assertDoesNotExist()
        rule.onNodeWithTag("studio_queue").assertIsDisplayed()
    }

    @Test fun capsuleRetainsOpenPlayAndNextInNarrowChrome() {
        var opened = 0
        var played = 0
        var skipped = 0
        rule.setContent {
            Box(Modifier.width(205.dp)) {
                StudioMiniPlayerContent(
                    title = "An unreasonably long title for this compact mini player",
                    artist = "Fixture", cover = "", playing = false, buffering = false,
                    playbackRequested = false, blend = null, onOpen = { opened++ },
                    onPrevious = { error("Compact renderer has no separate previous button") },
                    onTogglePlayPause = { played++ }, onNext = { skipped++ },
                )
            }
        }
        rule.onNodeWithTag("studio_mini_open").performClick()
        rule.onNodeWithTag("studio_mini_play").performClick()
        rule.onNodeWithTag("studio_mini_next").performClick()
        rule.runOnIdle {
            assertEquals(1, opened)
            assertEquals(1, played)
            assertEquals(1, skipped)
        }
    }

    @Test fun paperAndSleeveRenderFromLocalFixtures() {
        val key = "SPOTLESS_STUDIO_CAPTURE"
        val cover = cover("magenta", 0xffed446e.toInt(), 0xff192b94.toInt())
        val next = cover("green", 0xffb4ba9f.toInt(), 0xff582922.toInt())
        rule.setContent {
            StudioPlayerCanvas(
                state = sample.copy(coverUrl = cover.path, liked = true),
                actions = ImmersivePlayerActions(), nextArtwork = next.path,
                onQueue = {}, onMore = {},
            )
        }
        rule.onNodeWithTag("studio_player").assertIsDisplayed()
        if (System.getenv(key) != "true") return
        // Wait for Glide's fixture file via the host looper, not elapsed playback time.
        val looper = shadowOf(Looper.getMainLooper())
        repeat(30) {
            Thread.sleep(10)
            looper.idleFor(Duration.ofMillis(25))
            rule.mainClock.advanceTimeByFrame()
        }
        val screenshot = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/reports/spotless-studio-visuals").apply { mkdirs() }
        File(dir, "studio-player-native.png").outputStream().use {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun cover(name: String, start: Int, end: Int): File {
        val app: Application = ApplicationProvider.getApplicationContext()
        val out = File.createTempFile("studio-cover-$name", ".png", app.cacheDir)
        val bitmap = Bitmap.createBitmap(420, 420, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 420f, 420f, start, end, Shader.TileMode.CLAMP)
        val canvas = Canvas(bitmap)
        canvas.drawRect(0f, 0f, 420f, 420f, paint)
        paint.shader = null
        paint.color = 0xff151724.toInt()
        canvas.drawCircle(209f, 209f, 146f, paint)
        paint.color = 0xffeed5a0.toInt()
        canvas.drawCircle(209f, 209f, 61f, paint)
        out.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        return out
    }

    private val sample = ImmersivePlayerState(
        title = "Side A", artist = "Test recording", trackId = "studio-fixture",
        positionMs = { 148_000L }, durationMs = 230_000L,
    )
}
