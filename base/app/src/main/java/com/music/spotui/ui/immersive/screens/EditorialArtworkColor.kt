/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.rememberReduceMotion

/**
 * One page's light: its [ground], the [ink] that reads on it, and the average colour of the cover's
 * own [top] edge, which is what the status bar stands on while the artwork is up there.
 */
internal data class EditorialArtworkColor(val ground: Color, val ink: Color, val top: Color = ground) {
    val secondary = ink.copy(alpha = .88f)

    /** Dark words on a pale page. */
    val darkInk: Boolean get() = ink.luminance() < .5f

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

private val SpotifyImageId = Regex("ab67[0-9a-f]{36,}")
private val MosaicSize = Regex("(mosaic\\.scdn\\.co)/\\d+/")

/**
 * What a cover's colours are kept under: the picture, not the size of it. A card's 300 px cover and
 * its page's 640 px one have different addresses, so the page would otherwise work the same colour
 * out a second time, after it had opened.
 */
internal fun editorialArtworkKey(cover: String): String {
    val id = SpotifyImageId.find(cover)?.value
    return if (id != null) id.take(8) + id.drop(16) else MosaicSize.replace(cover, "$1/")
}

internal fun cachedEditorialArtwork(cover: String, light: Boolean): EditorialArtworkColor? =
    palettes.get(editorialArtworkKey(cover) to light)

private const val KEPT_COLOURS = "page_colours"
private const val KEPT_COLOURS_MAX = 600

private fun keptColours(context: android.content.Context) =
    context.applicationContext.getSharedPreferences(KEPT_COLOURS, android.content.Context.MODE_PRIVATE)

/** The colours of [cover] from this run or an earlier one, or null when it was never opened. */
internal fun knownEditorialArtwork(context: android.content.Context, cover: String, light: Boolean): EditorialArtworkColor? {
    if (cover.isBlank()) return null
    cachedEditorialArtwork(cover, light)?.let { return it }
    val key = editorialArtworkKey(cover)
    val kept = runCatching { keptColours(context).getString((if (light) "l:" else "d:") + key, null) }.getOrNull()
    return kept?.let(::editorialArtworkFrom)?.also { palettes.put(key to light, it) }
}

internal fun EditorialArtworkColor.asKept(): String =
    listOf(ground, ink, top).joinToString(",") { Integer.toHexString(it.toArgb()) }

internal fun editorialArtworkFrom(kept: String): EditorialArtworkColor? {
    val colours = kept.split(',').map { it.toLongOrNull(16)?.let { c -> Color(c.toInt()) } ?: return null }
    return if (colours.size == 3) EditorialArtworkColor(colours[0], colours[1], colours[2]) else null
}

internal suspend fun loadEditorialArtwork(
    context: android.content.Context, cover: String, light: Boolean,
): EditorialArtworkColor? {
    if (cover.isBlank()) return null
    return knownEditorialArtwork(context, cover, light) ?: com.music.spotui.di.Palette.inspectCover(context, cover) { bitmap ->
        editorialArtworkColor(bitmap, light)
    }?.also {
        val key = editorialArtworkKey(cover)
        palettes.put(key to light, it)
        runCatching {
            val kept = keptColours(context)
            kept.edit().apply { if (kept.all.size >= KEPT_COLOURS_MAX) clear() }
                .putString((if (light) "l:" else "d:") + key, it.asKept()).apply()
        }
    }
}

internal val LocalEditorialArtwork = compositionLocalOf<EditorialArtworkColor?> { null }

/**
 * [colour] kept on the theme's side: taken towards black in dark and white in light until its
 * luminance is within [darkMost] or [lightLeast], so the theme's own words, quiet ones included,
 * read on it. For pages that carry a picture's colour but keep the theme's ink.
 */
internal fun themedGround(colour: Color, light: Boolean, darkMost: Float = .045f, lightLeast: Float = .80f): Color {
    val end = if (light) Color.White else Color.Black
    for (step in 0..20) {
        val candidate = lerp(colour.copy(alpha = 1f), end, step / 20f)
        if (if (light) candidate.luminance() >= lightLeast else candidate.luminance() <= darkMost) return candidate
    }
    return end
}

/** A page whose cover gives no colour (none, or not read yet): the theme's own page, a step off black or white. */
internal fun neutralPageColour(): EditorialArtworkColor {
    val grey = Color(0xFF3A3A3A)
    val ground = if (Immersive.light) lerp(grey, Immersive.Page.compositeOver(Color.White), 0.92f) else lerp(grey, Color(0xFF111017), 0.73f)
    return EditorialArtworkColor(ground, Immersive.Text)
}

/**
 * The light a page stands in. [palette] is what its words, controls and rows take; [ground] is read
 * while drawing, so the page's colour can cross-fade without the page being composed again for it.
 */
@Stable
internal class PageLight(private val shown: State<EditorialArtworkColor>, val ground: () -> Color) {
    val palette: EditorialArtworkColor get() = shown.value
}

private const val PAGE_COLOUR_MS = 300

private fun contrastOf(a: Color, b: Color): Float {
    val x = a.luminance()
    val y = b.luminance()
    return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f)
}

/**
 * The light of the page [cover] belongs to, right from its first frame when the cover was seen
 * before (the card it was opened from counts), else as soon as the picture is read: the ground then
 * cross-fades and the ink changes once, where the new one starts to read better than the old.
 * "Reduce motion" sets it in one step. [fixed] is for a page with a colour of its own; [fallback]
 * is what it stands in while there is no colour to read, the neutral page unless said otherwise.
 */
@Composable
internal fun rememberPageLight(
    cover: String, fixed: EditorialArtworkColor? = null, fallback: EditorialArtworkColor? = null,
): PageLight {
    val context = LocalContext.current
    val light = Immersive.light
    val reduce = rememberReduceMotion()
    val key = remember(cover) { editorialArtworkKey(cover) }
    var found by remember(light) { mutableStateOf<EditorialArtworkColor?>(null) }
    val known = remember(key, light) { knownEditorialArtwork(context, cover, light) }
    LaunchedEffect(key, light) {
        if (cover.isNotBlank()) (known ?: loadEditorialArtwork(context, cover, light))?.let { found = it }
    }
    // A page whose cover changes under it keeps its colour until the new one is read.
    val target = fixed ?: known ?: found ?: fallback ?: neutralPageColour()
    val fade = remember { PageLightFade(target) }
    LaunchedEffect(target, reduce) { fade.to(target, reduce) }
    return fade.light
}

private class PageLightFade(first: EditorialArtworkColor) {
    private var from by mutableStateOf(first)
    private var target by mutableStateOf(first)
    private val progress = Animatable(1f)

    private fun ground(): Color = lerp(from.ground, target.ground, progress.value)

    val light = PageLight(
        shown = derivedStateOf {
            if (from.ink == target.ink) target else ground().let { g ->
                if (contrastOf(from.ink, g) > contrastOf(target.ink, g)) from else target
            }
        },
        ground = ::ground,
    )

    suspend fun to(next: EditorialArtworkColor, reduce: Boolean) {
        if (next == target && (progress.value == 1f || !reduce)) {
            if (progress.value < 1f) progress.animateTo(1f, tween(PAGE_COLOUR_MS))
            return
        }
        val here = EditorialArtworkColor(ground(), light.palette.ink)
        progress.snapTo(if (reduce) 1f else 0f)
        from = here
        target = next
        if (!reduce) progress.animateTo(1f, tween(PAGE_COLOUR_MS))
    }
}

/**
 * Whether the status bar's icons are dark over a page: over its artwork's top edge while that is
 * under the bar ([overArt], with the header's own veil of [veil] black on it), over the ground after.
 */
internal fun EditorialArtworkColor.darkStatusIcons(overArt: Boolean, veil: Float): Boolean =
    if (!overArt) darkInk else lerp(top, Color.Black, veil).let { contrastOf(Color.Black, it) > contrastOf(Color.White, it) }

/**
 * The body of a glass control floating over a page whose ink is not the theme's (a pale cover in the
 * dark look): the page's own colour, so the page's ink reads on it. Null keeps the look's glass.
 */
@Composable
internal fun pageGlassTint(): Color? {
    val page = LocalEditorialArtwork.current ?: return null
    if (page.darkInk == Immersive.light) return null
    val body = lerp(page.ground, if (page.darkInk) Color.White else Color.Black, .35f)
    return body.copy(alpha = if (com.music.spotui.data.preferences.SolidSurfacesPref.on) 1f else .62f)
}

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
    val top = averageOf(pixels, w * (h / 7))
    if (!hasHue) return EditorialArtworkColor(
        if (light) Color(0xFFE7E5E4) else if (neutralTone / weightSum.coerceAtLeast(1.0) < 0.18)
            Color(0xFF1A191A) else Color(0xFF2E2D2F), ink, top,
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
    return EditorialArtworkColor(ground, ink, top)
}

private fun averageOf(pixels: IntArray, count: Int): Color {
    var r = 0L
    var g = 0L
    var b = 0L
    val n = count.coerceIn(1, pixels.size)
    for (i in 0 until n) {
        r += android.graphics.Color.red(pixels[i])
        g += android.graphics.Color.green(pixels[i])
        b += android.graphics.Color.blue(pixels[i])
    }
    return Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
}
