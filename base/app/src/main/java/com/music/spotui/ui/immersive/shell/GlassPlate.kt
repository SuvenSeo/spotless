/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.border
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.backdrop.highlight.HighlightElement
import com.music.spotui.ui.immersive.shell.backdrop.internal.ShapeProvider

/**
 * Liquid Glass for a control that sits in a page or on a sheet, where it cannot sample what is under
 * it: a light, vibrant fill, brighter towards the top, and the same specular rim the floating glass
 * has, moving with the tilt light. Much cheaper than [immersiveGlassSurface]: one outline, no page
 * recording. [fill] tints it (a selected or primary control passes its own colour).
 */
@Composable
internal fun Modifier.immersiveGlassPlate(shape: Shape, fill: Color = glassPlateFill()): Modifier {
    if (GlassDevice.solid) return clip(shape).background(Immersive.Raised).background(fill)
    val light = Immersive.light
    return this.glassRim(shape)
        .clip(shape)
        .background(fill)
        .background(if (light) PlateSheenLight else PlateSheenDark)
        // A white plate on the pale page has only this line to tell where it ends.
        .then(if (light) Modifier.border(0.5.dp, Immersive.GlassEdge, shape) else Modifier)
}

/** The live glass's specular rim on its own, over whatever a control already draws. */
@Composable
internal fun Modifier.glassRim(shape: Shape): Modifier {
    if (GlassDevice.solid) return this
    val rim = rememberGlassRim(Immersive.light)
    val outline = remember(shape) { ShapeProvider { shape } }
    return this then HighlightElement(outline, rim)
}

/** The body of a glass plate: a thin veil of the ink on the dark palette, white on the light one. */
internal fun glassPlateFill(): Color =
    if (Immersive.light) Color.White.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.10f)

private val PlateSheenDark = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.07f),
    0.6f to Color.Transparent,
    1f to Color.White.copy(alpha = 0.03f),
)

private val PlateSheenLight = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.55f),
    0.6f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.03f),
)
