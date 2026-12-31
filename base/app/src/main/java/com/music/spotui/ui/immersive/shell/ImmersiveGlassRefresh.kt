/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.music.spotui.data.preferences.AdaptiveLiquidGlassPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.immersive.Immersive

/** The same material for the mini player, the floating tab bar and its folded pill. */
@Composable
internal fun Modifier.immersiveBrowsingChromeSurface(
    shape: Shape,
    interactionSource: InteractionSource? = null,
): Modifier {
    // 13.0.1 used the base material, before the secondary tint and rim were enabled.
    if (Spotless13LookPref.on || GlassDevice.solid) {
        return immersiveGlassSurface(shape, interactionSource = interactionSource)
    }

    // The newer chrome draws its body and rim from the same live samples already used by the
    // rounded lens. Older Android, Frosted and missing sources take the shared material.
    val tint = GlassTint.copy(alpha = if (Immersive.light) 0.67f else 0.54f)
    val page = LocalImmersiveBackdrop.current
    if (AdaptiveLiquidGlassPref.on && page != null && LocalImmersiveHaze.current != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        (shape is RoundedCornerShape || shape is AbsoluteRoundedCornerShape)
    ) return immersiveAdaptiveChrome(shape, page, tint, interactionSource)

    val rim = if (Immersive.light) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.07f)))
    } else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f)))
    }
    return immersiveGlassSurface(shape, interactionSource = interactionSource, tint = tint)
        .border(0.75.dp, rim, shape)
}

/**
 * A shelf card: a plain plate a shade off the page. Glass is for the controls that float over the
 * page; cards are the page, and a shelf of them each bending it cost a layer and a lens apiece.
 */
@Composable
internal fun Modifier.immersiveCardSurface(shape: Shape): Modifier {
    if (Spotless13LookPref.on || GlassDevice.solid) return immersiveGlassSurface(shape)
    val tint = lerp(Immersive.Page, Immersive.Raised, if (Immersive.light) 0.50f else 0.28f)
    return clip(shape).background(tint).border(0.5.dp, Immersive.GlassEdge, shape)
}

/** [immersiveCardSurface] under the name the album shelves use. */
@Composable
internal fun Modifier.immersiveAlbumShelfSurface(shape: Shape): Modifier = immersiveCardSurface(shape)
