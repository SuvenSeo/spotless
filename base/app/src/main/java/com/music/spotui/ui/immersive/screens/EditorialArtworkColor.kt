/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.graphics.Bitmap
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp

internal data class EditorialArtworkColor(val ground: Color, val ink: Color) {
    val secondary = ink.copy(alpha = .88f)

    fun readable(preferred: Color, minimum: Float = 4.5f): Color {
        val bg = ground.luminance()
        for (step in 0..20) {
            val candidate = lerp(preferred.copy(alpha = 1f), ink, step / 20f)
            val fg = candidate.luminance()
            if ((maxOf(bg, fg) + .05f) / (minOf(bg, fg) + .05f) >= minimum) return candidate
        }
        return ink
    }
}
private val palettes = android.util.LruCache<Pair<String, Boolean>, EditorialArtworkColor>(96)

internal fun cachedEditorialArtwork(cover: String, light: Boolean): EditorialArtworkColor? =
    palettes.get(cover to light)

internal suspend fun loadEditorialArtwork(
    context: android.content.Context, cover: String, light: Boolean,
): EditorialArtworkColor? {
    if (cover.isBlank()) return null
    return cachedEditorialArtwork(cover, light) ?: com.music.spotui.di.Palette.inspectCover(context, cover) { bitmap ->
        editorialArtworkColor(bitmap, light)
    }?.also { palettes.put(cover to light, it) }
}

internal val LocalEditorialArtwork = compositionLocalOf<EditorialArtworkColor?> { null }

// A single rule for any cover: reward colors that occupy real area, and
// give the lower edge more say because that's where the artwork fades into the page.
internal fun editorialArtworkColor(bitmap: Bitmap, preferLight: Boolean): EditorialArtworkColor {
    val src = Bitmap.createScaledBitmap(bitmap, 48, 48, true)
    val w = src.width
    val h = src.height
    val pixels = IntArray(w * h)
    src.getPixels(pixels, 0, w, 0, 0, w, h)
    val bins = DoubleArray(24)
    val hsv = FloatArray(3)
    var measure = 0.0
    var bright = 0.0
    var weightSum = 0.0
    var neutralTone = 0.0
    for (i in pixels.indices) {
        val pixel = pixels[i]
        if (android.graphics.Color.alpha(pixel) < 128) continue
        val weight = if (i / w >= h * 0.60) 1.6 else 1.0
        val color = Color(pixel)
        val luma = color.luminance()
        weightSum += weight
        neutralTone += luma * weight
        if (luma >= 0.39) bright += weight
        android.graphics.Color.colorToHSV(pixel, hsv)
        val saturation = hsv[1]
        val value = hsv[2]
        if (saturation < 0.16f || value < 0.16f) continue
        val chromatic = weight * saturation * value
        measure += chromatic
        bins[(hsv[0] / 15).toInt().coerceIn(0,23)] += chromatic
    }
    val light = preferLight || (weightSum > 0 && bright / weightSum > 0.53)
    val ink = if (light) Color(0xFF141216) else Color.White
    val hasHue = weightSum > 0 && measure / weightSum >= 0.075
    if (!hasHue) return EditorialArtworkColor(
        if (light) Color(0xFFE7E5E4) else if (neutralTone / weightSum.coerceAtLeast(1.0) < 0.18)
            Color(0xFF1A191A) else Color(0xFF2E2D2F), ink,
    )
    val i = bins.indices.maxBy { bins[it] + .63 * (bins[(it + 1) % 24] + bins[(it + 23) % 24]) }
    val hue = (i * 15 + 7.5f)
    var value = if (light) 0.95f else 0.55f
    var saturation = if (light) 0.39f else 0.68f
    fun color() = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value)))
    var ground = color()
    if (light) while (ground.luminance() < 0.50f && saturation > 0.08f) {
        saturation -= 0.025f
        ground = color()
    } else while (ground.luminance() > 0.105f && value > 0.20f) {
        value -= 0.012f
        ground = color()
    }
    return EditorialArtworkColor(ground, ink)
}
