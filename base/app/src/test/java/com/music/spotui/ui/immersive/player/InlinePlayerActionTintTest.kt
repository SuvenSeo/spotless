/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.music.spotui.data.preferences.ThemeMode
import com.music.spotui.data.preferences.ThemeModePref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveToggleChip
import com.music.spotui.ui.immersive.components.LocalInlinePlayerPlate
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.rememberImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.layerBackdrop
import com.music.spotui.ui.navigation.LocalInsidePlayerOverlay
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
@Config(sdk = [35], qualifiers = "w392dp-h830dp-xxhdpi", application = app.myspoti.MyspotiApplication::class)
class InlinePlayerActionTintTest {
    @get:Rule val rule = createComposeRule()

    private val on = mutableStateOf(false)
    private val tint = mutableStateOf(Color(0xffede9d4))
    private val shade = mutableStateOf(0f)
    private var toggles = 0

    private fun mount(background: Color, light: Boolean = false, liveGlass: Boolean = true) {
        ThemeModePref.set(RuntimeEnvironment.getApplication(), if (light) ThemeMode.LIGHT else ThemeMode.DARK)
        rule.setContent {
            val recording = rememberImmersiveBackdrop()
            CompositionLocalProvider(
                LocalInsidePlayerOverlay provides true,
                LocalImmersiveBackdrop provides recording.takeIf { liveGlass },
                LocalPlayerTint provides tint,
            ) {
                Row(Modifier.background(background).layerBackdrop(recording)) {
                    CompositionLocalProvider(LocalInlinePlayerPlate provides shade.value) {
                        Box(Modifier.size(36.dp).testTag("chip")) {
                            ImmersiveToggleChip(Icons.Rounded.Star, "Inline action", on.value, {
                                toggles++
                                on.value = !on.value
                            })
                        }
                    }
                    Box(Modifier.size(34.dp).testTag("favorite")) {
                        CircleGlyph(Icons.Rounded.Star, "Favorite", onClick = {})
                    }
                    // Another chip under the same player recording but outside the inline panels.
                    Box(Modifier.size(36.dp).testTag("ordinary")) {
                        ImmersiveToggleChip(Icons.Rounded.Star, "Separate action", false, {})
                    }
                }
            }
        }
    }

    private fun plate(tag: String): Color {
        val pixels = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
        return pixels[pixels.width / 8, pixels.height / 2]
    }

    @Test fun nestedActionsUseFavoriteFilmAndKeepTheirClickAndSelectedState() {
        mount(Color(0xff424332))
        val chip = rule.onNodeWithContentDescription("Inline action")
        chip.assertIsDisplayed().assertHasClickAction()
        assertEquals(plate("favorite"), plate("chip"))
        assertTrue(plate("chip").luminance() > plate("ordinary").luminance())

        rule.runOnIdle {
            tint.value = Color(0xffe4d6f3)
            Snapshot.sendApplyNotifications()
        }
        assertEquals(plate("favorite"), plate("chip"))
        chip.performClick()
        rule.runOnIdle { assertEquals(1, toggles) }
        assertEquals(Immersive.Text, plate("chip"))
        chip.performClick()
        rule.runOnIdle { assertEquals(2, toggles) }
        assertEquals(plate("favorite"), plate("chip"))
    }

    private fun assertUnchangedFinish() {
        val baseline = plate("ordinary")
        val inline = plate("chip")
        // Adjacent glass edges are dithered independently; allow two 8-bit display levels.
        assertEquals(baseline.red, inline.red, .008f)
        assertEquals(baseline.green, inline.green, .008f)
        assertEquals(baseline.blue, inline.blue, .008f)
    }

    @Test fun lightAppearanceDoesNotApplyTheDarkArtworkTint() {
        mount(Color(0xffe0dac0), light = true)
        assertUnchangedFinish()
    }

    @Test fun absentRecordedGlassKeepsTheExistingFinish() {
        mount(Color(0xff424332), liveGlass = false)
        assertUnchangedFinish()
    }

    @Test fun veryBrightSleevesRetainAnIconContrastFloor() {
        tint.value = Color.White
        shade.value = inlinePlayerPlateShade(1f)
        mount(Color.White)
        val whiteOnPlate = 1.05f / (plate("chip").luminance() + .05f)
        assertTrue("Expected at least 3:1 for the white icon: $whiteOnPlate", whiteOnPlate >= 3f)
        assertEquals(0f, inlinePlayerPlateShade(.6778618f), .00001f)
        assertTrue(inlinePlayerPlateShade(.7454f) > .19f)
    }
}
