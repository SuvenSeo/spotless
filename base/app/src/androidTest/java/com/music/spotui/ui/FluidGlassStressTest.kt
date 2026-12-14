/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.music.spotui.data.preferences.GlassIntensityPref
import com.music.spotui.data.preferences.SolidSurfacesPref
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.LocalImmersiveFrostPage
import com.music.spotui.ui.immersive.shell.LocalImmersiveHaze
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.rememberImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.rememberImmersiveHazeState
import com.music.spotui.ui.immersive.shell.rememberLiquidGlassActive
import com.music.spotui.ui.look.LocalReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** RuntimeShader is available from Android 13. Exercise actual backdrop pixels, not just path flags. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class FluidGlassStressTest {
    @get:Rule val rule = createComposeRule()

    @Test fun realLensFrostSolidAndInterruptionsRemainLive() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previous = TransparencyPref.current
        val previousTheme = ThemeModePref.mode
        val previousIntensity = GlassIntensityPref.level
        val press = MutableInteractionSource()
        val reduced = mutableStateOf(false)
        val red = Color(0xFFFF2418)
        val blue = Color(0xFF143FFF)
        val source = mutableStateOf(red)
        val width = mutableStateOf(168.dp)
        var taps = 0
        rule.mainClock.autoAdvance = false
        try {
            rule.setContent {
                CompositionLocalProvider(LocalReduceMotion provides reduced.value) {
                    val layer = rememberImmersiveBackdrop()
                    val lens = rememberLiquidGlassActive()
                    val frost = !lens && !SolidSurfacesPref.on
                    check(lens == (TransparencyPref.current == Transparency.GLASS && !reduced.value))
                    CompositionLocalProvider(
                        LocalImmersiveHaze provides rememberImmersiveHazeState(),
                        LocalImmersiveBackdrop provides if (lens) layer else null,
                        LocalImmersiveFrostPage provides if (frost) layer else null,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxSize().immersiveHazeSource().background(source.value))
                            Box(Modifier.align(Alignment.Center).size(width.value, 56.dp).testTag("sample")
                                .immersiveGlassSurface(CircleShape, interactionSource = press)
                                .clickable(interactionSource = press, indication = null) { taps++ })
                        }
                    }
                }
            }
            fun settle(ms: Long = 96) {
                rule.mainClock.advanceTimeBy(ms)
                rule.waitForIdle()
            }
            val sample = rule.onNodeWithTag("sample")
            fun centerColor(): Color {
                val pixels = sample.captureToImage().toPixelMap()
                return pixels[pixels.width / 2, pixels.height / 2]
            }
            settle()
            val bounds = sample.fetchSemanticsNode().boundsInRoot
            for (theme in listOf(ThemeMode.DARK, ThemeMode.LIGHT)) {
                for (style in listOf(Transparency.GLASS, Transparency.FROSTED, Transparency.SOLID, Transparency.GLASS)) {
                    rule.runOnUiThread {
                        ThemeModePref.set(context, theme)
                        TransparencyPref.set(context, style)
                        reduced.value = false
                        source.value = red
                    }
                    settle()
                    assertEquals(bounds, sample.fetchSemanticsNode().boundsInRoot)
                    val first = centerColor()
                    rule.runOnUiThread { source.value = blue }
                    settle()
                    val second = centerColor()
                    val evidence = "$theme $style over red: $first, over blue: $second"
                    if (style == Transparency.SOLID) {
                        assertEquals(evidence, first, second)
                    } else {
                        assertTrue(evidence, first.red - second.red > .12f && second.blue - first.blue > .12f)
                    }
                    sample.performTouchInput { down(center) }
                    settle(48)
                    rule.runOnUiThread { reduced.value = true; width.value = 238.dp }
                    settle()
                    sample.performTouchInput { cancel() }
                    settle()
                    rule.runOnUiThread { reduced.value = false; width.value = 168.dp }
                    settle(400)
                    assertEquals(bounds, sample.fetchSemanticsNode().boundsInRoot)
                    val before = taps
                    sample.performTouchInput { down(center); up() }
                    settle(650)
                    assertEquals(before + 1, taps)
                }
            }
            assertEquals(8, taps)
        } finally {
            rule.runOnUiThread {
                TransparencyPref.set(context, previous)
                ThemeModePref.set(context, previousTheme)
                GlassIntensityPref.set(context, previousIntensity)
            }
        }
    }
}
