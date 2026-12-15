/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.music.spotui.data.preferences.SolidSurfacesPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.immersive.Immersive

/** The same material for the mini player, the floating tab bar and its folded pill. */
@Composable
internal fun Modifier.immersiveBrowsingChromeSurface(
    shape: Shape,
    interactionSource: InteractionSource? = null,
): Modifier {
    // 13.0.1 used the base material, before the secondary tint and rim were enabled.
    if (Spotless13LookPref.on || SolidSurfacesPref.on) {
        return immersiveGlassSurface(shape, interactionSource = interactionSource)
    }

    // Reuse the single live page recording, or the existing flat fallback. The extra highlight
    // is just a hairline: no new backdrop, render effect, animation, semantics or layout.
    val tint = if (Immersive.light) {
        Color.White.copy(alpha = 0.67f)
    } else {
        GlassTint.copy(alpha = 0.54f)
    }
    val rim = if (Immersive.light) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.07f)))
    } else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f)))
    }
    return immersiveGlassSurface(shape, interactionSource = interactionSource, tint = tint)
        .border(0.75.dp, rim, shape)
}

/** Artwork stays prominent; repeated cards do not each need their own sample of the moving page. */
@Composable
internal fun Modifier.immersiveAlbumShelfSurface(shape: Shape): Modifier {
    if (Spotless13LookPref.on || SolidSurfacesPref.on) return immersiveGlassSurface(shape)
    val tint = lerp(Immersive.Page, Immersive.Raised, if (Immersive.light) 0.50f else 0.28f)
    return clip(shape).background(tint).border(0.5.dp, Immersive.GlassEdge, shape)
}
