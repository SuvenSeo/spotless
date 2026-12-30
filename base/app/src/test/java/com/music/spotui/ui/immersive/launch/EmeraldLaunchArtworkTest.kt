package com.music.spotui.ui.immersive.launch

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.test.performTouchInput
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.myspoti.engine.R
import com.github.takahirom.roborazzi.captureRoboImage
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
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xhdpi", application = Application::class)
class EmeraldLaunchArtworkTest {
    @get:Rule val rule = createComposeRule()

    @Test fun realOverlayDrawsAndZoomsOverAlreadyVisibleHome() {
        val homeColor = Color(0xFF302542)
        val show = mutableStateOf(true)
        var finishes = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            Box(Modifier.fillMaxSize().background(homeColor)) {
                if (show.value) EmeraldLaunch(onFinished = {
                    finishes++
                    show.value = false
                })
            }
        }
        val root = rule.onRoot()
        fun frame() = root.captureToImage().toPixelMap()
        fun ink() = frame().let { pixels ->
            (0 until pixels.height step 3).sumOf { y ->
                (0 until pixels.width step 3).count { x ->
                    val p = pixels[x, y]
                    p.red < 0.1f && p.green > 0.80f && p.blue in 0.25f..0.40f
                }
            }
        }
        rule.mainClock.advanceTimeBy(400)
        val strokeInk = ink()
        assertEquals(0, finishes)
        rule.mainClock.advanceTimeBy(375)
        val completeInk = ink()
        assertTrue("A complete mark should cover more pixels than the initial stroke", completeInk > strokeInk)
        rule.mainClock.advanceTimeBy(180)
        assertTrue("Zoom must grow the exact completed mark", ink() > completeInk)
        rule.mainClock.advanceTimeBy(500)
        assertEquals(1, finishes)
        val end = frame()
        assertEquals(homeColor, end[end.width / 2, end.height / 2])
    }

    @Test fun touchRemovesTheIntroWithoutEatingTheHomeTap() {
        val show = mutableStateOf(true)
        val pressed = mutableStateOf(false)
        var homeTaps = 0
        var skips = 0
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val observer = if (show.value) Modifier.dismissLaunchOnTouch(
                onPress = { pressed.value = true },
                onDismiss = { skips++; show.value = false },
            ) else Modifier
            Box(Modifier.fillMaxSize().then(observer)) {
                Box(Modifier.fillMaxSize().clickable { homeTaps++ })
                if (show.value && !pressed.value) EmeraldLaunch(onFinished = { show.value = false })
            }
        }
        rule.mainClock.advanceTimeBy(300)
        rule.onRoot().performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(48)
        assertTrue("The art is already hidden while the pointer is down", pressed.value)
        assertTrue("The observer stays attached until Home receives pointer up", show.value)
        rule.onRoot().performTouchInput { up() }
        rule.mainClock.advanceTimeBy(96)
        rule.runOnIdle {
            assertEquals(1, skips)
            assertEquals(1, homeTaps)
            assertEquals(false, show.value)
        }
    }

    @Test fun androidDrawsTheGreenMarkAndHandsTheSameSurfaceBackToHome() {
        val motion = EmeraldLaunchMotion()
        val frame = mutableStateOf(motion.frame(735))
        val homeColor = Color(0xFF302542)
        rule.setContent {
            Box(Modifier.fillMaxSize().background(homeColor)) {
                EmeraldLaunchArtwork(ImageBitmap.imageResource(R.drawable.emerald_launch_plate)) { frame.value }
            }
        }
        val root = rule.onRoot()
        val full = root.captureToImage().toPixelMap()
        var ink = 0
        for (y in full.height * 42 / 100 until full.height * 58 / 100) {
            for (x in full.width * 39 / 100 until full.width * 61 / 100) {
                val p = full[x, y]
                if (p.red < 0.1f && p.green > 0.80f && p.blue in 0.25f..0.40f) ink++
            }
        }
        assertTrue("Full green signature did not render", ink > 240)
        root.captureRoboImage("src/test/screenshots/emerald-intro.png")

        rule.runOnIdle {
            frame.value = motion.frame(1060)
        }
        root.captureRoboImage("src/test/screenshots/emerald-handoff.png")

        rule.runOnIdle { frame.value = motion.frame(1270) }
        val end = root.captureToImage().toPixelMap()
        assertEquals(homeColor, end[end.width / 2, end.height / 2])
    }
}
