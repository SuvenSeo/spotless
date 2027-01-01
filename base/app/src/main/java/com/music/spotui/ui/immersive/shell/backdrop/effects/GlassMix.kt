/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell.backdrop.effects

import android.graphics.BlendMode
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.graphics.asComposeRenderEffect
import com.music.spotui.ui.immersive.shell.backdrop.BackdropEffectScope
import kotlin.math.ceil

/*
 * What lies under Spotless's floating glass, before the shader tones it: a wide blur of the page
 * with a share of the page's own sharp detail laid back over it, so words and edges behind the
 * glass stay faintly readable as shapes, as they do on iOS 27.
 *
 * With B the blurred page and D the sharp one: B + k (D - B) + c |D - B|. Dark glass keeps more of
 * what is darker than its surroundings, pale glass more of what is brighter. k and c are the values
 * measured on an iPhone running iOS 27 by github.com/shayann07/liquidglass (Apache-2.0),
 * docs/research/measured-model.md; the code here is Spotless's own. Rewritten with the larger and
 * the smaller of the two, M and m, it is the weighted sum (1 - 2k) B + (k + c) M + (k - c) m,
 * which the platform's blend modes can do without a second shader input.
 */

/** Apple's blur behind regular glass: a Gaussian of this standard deviation, in dp (points). */
internal const val GLASS_BLUR_SIGMA_DP = 15.5f

/** The weights of the blur, the lighter and the darker of blur and page, for [pale] from 0 (dark glass) to 1. */
internal fun glassMixWeights(pale: Float): FloatArray {
    val t = pale.coerceIn(0f, 1f)
    fun mix(a: Float, b: Float) = a + (b - a) * t
    return floatArrayOf(mix(0.446f, 0.454f), mix(0.057f, 0.493f), mix(0.497f, 0.053f))
}

/**
 * Replaces the recorded page with that mix; [sigma] is in layer pixels. [detail] is how much of the
 * sharp page comes through: all of it for the thin bars, next to none for a sheet or a dialog, which
 * Apple blurs deep enough that no word behind them can be read.
 */
internal fun BackdropEffectScope.glassMix(sigma: Float, pale: Float, detail: Float = 1f) {
    // Only the lens path (Android 13+) asks for this.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sigma <= 0f) return
    // Android's blur takes a radius: sigma = 0.57735 radius + 0.5.
    val radius = ((sigma - 0.5f) / 0.57735f).coerceAtLeast(0.1f)
    // The layer reaches past the glass, so the blur takes in the page around it as a real lens would.
    padding = maxOf(padding, ceil(2f * sigma))
    val page = android.graphics.RenderEffect.createOffsetEffect(0f, 0f)
    val blurred = android.graphics.RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
    val mix = glassMixWeights(pale)
    val lighter = mix[1] * detail
    val darker = mix[2] * detail
    val wide = 1f - lighter - darker
    fun of(effect: android.graphics.RenderEffect, weight: Float) = android.graphics.RenderEffect.createColorFilterEffect(
        // Alpha alone is scaled: the colours add premultiplied, and the three weights make one again.
        ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, weight, 0f,
        ))),
        effect,
    )
    val brighter = android.graphics.RenderEffect.createBlendModeEffect(blurred, page, BlendMode.LIGHTEN)
    val deeper = android.graphics.RenderEffect.createBlendModeEffect(blurred, page, BlendMode.DARKEN)
    val sum = android.graphics.RenderEffect.createBlendModeEffect(
        android.graphics.RenderEffect.createBlendModeEffect(of(blurred, wide), of(brighter, lighter), BlendMode.PLUS),
        of(deeper, darker),
        BlendMode.PLUS,
    )
    effect(sum.asComposeRenderEffect())
}
