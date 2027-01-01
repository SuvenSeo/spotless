/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import com.music.spotui.data.preferences.AdaptiveLiquidGlassPref
import com.music.spotui.data.preferences.GlassStrengthPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.backdrop.drawBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.effects.GLASS_BLUR_SIGMA_DP
import com.music.spotui.ui.immersive.shell.backdrop.effects.glassMix
import com.music.spotui.ui.immersive.shell.backdrop.effects.mergedLiquidLens

/**
 * Where the parting dock's glass is, in the dock's px: the plate closing around the mini player and
 * the two buttons budding off it. Written as the dock is laid out, read as the glass is drawn.
 */
internal class PartingGlass {
    var plate by mutableStateOf(Rect.Zero)
    var left by mutableStateOf(Rect.Zero)
    var right by mutableStateOf(Rect.Zero)

    /** 0 joined to 1 parted: the necks between the pieces thin as it goes. */
    var parted by mutableStateOf(0f)

    /**
     * True where the mini player and the tabs are separate pieces of glass folding into one row:
     * they stand clear of each other at both ends and only run together on the way, as Apple's.
     */
    var apart by mutableStateOf(false)
}

private fun Rect.scaled(k: Float) = Rect(left * k, top * k, right * k, bottom * k)

/** True where the dock's glass can flow apart: the same glass the floating chrome draws at rest. */
@Composable
internal fun canPartAsLiquid(): Boolean =
    !Spotless13LookPref.on && !GlassDevice.solid && AdaptiveLiquidGlassPref.on &&
        LocalImmersiveBackdrop.current != null && LocalImmersiveHaze.current != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** Room around the dock for the shadow the shader draws; the plate is laid out this much larger. */
internal val PARTING_MARGIN = 16.dp

/** The dock's corners: the mini player's, half its height. */
private val DOCK_CORNER = 24.dp

/** How far apart two pieces still hold a neck between them, joined and parted. */
private val FUSE_JOINED = 28.dp
private val FUSE_PARTED = 8.dp

/** The neck between separate pieces half way through a fold. */
private val FUSE_FOLDING = 10.dp

/**
 * One piece of liquid glass for the whole parting: it fills the dock's box, and the shader shapes
 * it around the plate and the buttons, which stretch a neck as they pull away and then let go.
 */
@Composable
internal fun LiquidPartingPlate(glass: PartingGlass, modifier: Modifier = Modifier) {
    val page = LocalImmersiveBackdrop.current ?: return
    val backdrop = remember(page) { PageBackdrop(page) }
    val light = Immersive.light
    val strength = GlassStrengthPref.value
    val tint = GlassTint.copy(alpha = if (light) 0.67f else 0.54f)
    val optics = remember(tint, strength, light) { ChromeGlassOptics.forChrome(tint, strength, light) }
    val flip = LocalChromeFlip.current
    val themeGround = Immersive.GlassGround
    val effects = remember(glass, optics, strength, light, flip, themeGround) {
        val block: com.music.spotui.ui.immersive.shell.backdrop.BackdropEffectScope.() -> Unit = {
            val k = GLASS_RESOLUTION_SCALE
            val pale = flip?.pale?.value ?: if (light) 1f else 0f
            glassMix(GLASS_BLUR_SIGMA_DP * density * k * diffusionAt(strength), pale)
            val margin = PARTING_MARGIN.roundToPx()
            val boxes = listOf(glass.plate, glass.left, glass.right).map {
                if (it.isEmpty) Rect.Zero else it.translate(margin.toFloat(), margin.toFloat()).scaled(k)
            }
            val t = glass.parted.coerceIn(0f, 1f)
            val corner = DOCK_CORNER.toPx() * k
            val fuse = if (glass.apart) FUSE_FOLDING.toPx() * 4f * t * (1f - t)
                else FUSE_JOINED.toPx() + (FUSE_PARTED.toPx() - FUSE_JOINED.toPx()) * t
            mergedLiquidLens(
                boxes = boxes,
                radii = floatArrayOf(corner, boxes[1].width / 2f, boxes[2].width / 2f),
                fuse = fuse * k,
                bezel = 0f,
                bend = 0f,
                optics = optics,
                light = appleLight(GlassLight.toLight),
                lightStrength = 1f,
                shadowReach = 6.dp.toPx() * k,
                shadowStrength = if (light) 0.04f else 0.18f,
                apple = appleGlassAt(pale, light, themeGround, strength, density * k),
            )
        }
        block
    }
    Box(
        modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { RectangleShape },
            effects = effects,
            highlight = null,
            shadow = null,
            backdropScale = GLASS_RESOLUTION_SCALE,
        ),
    )
}
