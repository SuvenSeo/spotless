/*
 * Background method adapted from Laya (https://github.com/impin2rex/Laya), GPL 3.0.
 * Source files: app/src/main/java/com/music/laya/ui/components/ArtworkBackdrop.kt
 * and sharedUi/src/commonMain/kotlin/com/music/laya/ui/theme/ArtworkPalette.kt.
 * Only the background method is adapted: the flat palette background, the blurred
 * wash and the gradient that dissolves the wash into the solid colour. No Laya
 * player, lyrics, queue, controls or other screen is copied. This file stays
 * under the GPL 3.0, as does Myspoti, and Laya is listed in THIRD_PARTY_NOTICES.md.
 *
 * Full Bleed uses the actual artwork as a static frost behind the controls.
 * The sharp crop fades into the frost rather than painting an opaque strip.
 */
package com.music.spotui.ui.immersive.player

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.music.spotui.di.COVER_DECODE_PX
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.MeshPalette
import java.security.MessageDigest
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One shared portrait cover layout for every portrait player variant.
 *
 * Decisions recorded in the audit folder before this code was written:
 * share 0.60 of full page height, fade inside the cover box only, Canvas
 * only inside the top cover area, artwork-derived frost behind the controls.
 */
const val APPLE_COVER_SHARE = 0.60f

/** Begin a barely visible transition before the crop ends; avoid a flat hard cut. */
const val COVER_FADE_START = 0.70f
private const val COVER_FADE_STOPS = 16
/** With the refresh, the art remains crisp almost to the song credits. */
private const val EXTENDED_COVER_FADE_START = 0.75f

/** Fallback solid when the palette has no colour yet. */
private val APPLE_DARK_FALLBACK = Color(0xFF2A2A2A)

/**
 * Spread between the strongest and weakest channel, colour you can see,
 * unlike HSL saturation. Laya uses this chroma check at 0.08.
 */
fun layaChroma(color: Color): Float =
    maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)

/** Below this a swatch is black, white or grey to the eye, whatever hue HSL assigns it. */
private const val LAYA_MIN_CHROMA = 0.08f

/**
 * Keeps neutral artwork neutral instead of inventing a hue for it, exactly
 * as in Laya adaptedArtworkSaturation. A saturation below 0.12 is kept as is,
 * so a grey cover stays grey and a near black cover stays near black without
 * turning pink or brown. Above 0.12 the saturation is coerced to the range.
 */
fun adaptedArtworkSaturation(source: Float, minimum: Float, maximum: Float): Float {
    val saturation = source.coerceIn(0f, 1f)
    return if (saturation < 0.12f) saturation else saturation.coerceIn(minimum, maximum)
}

/**
 * The Laya palette background, adapted to the Myspoti MeshPalette.
 *
 * Laya reads a seed of dominant and vibrant colours from the artwork.
 * Myspoti MeshPalette holds four colours from the same 128 px decode, with
 * artworkMeshColors sorted by population descending, so the first colour is
 * the dominant colour, the most populous swatch. Vibrant in Laya is the
 * colour with the highest saturation weighted by population. Myspoti
 * MeshPalette carries no population, so the most chromatic colour, the
 * largest channel spread, is used as the vibrant proxy. A raw saturation
 * pick alone can land on a tiny dark pixel, so chroma is the safer proxy.
 * If the dominant colour has no real chroma, the vibrant colour is used
 * instead when it does, as in Laya playerTint, so a mostly black cover
 * with a coloured detail does not give a grey page when the cover itself
 * is coloured.
 *
 * Dark mode, as in Laya Seed toPalette: saturation coerced to 0.20 to 0.62,
 * lightness fixed at 0.13, so the background is near black but keeps its hue.
 * Light mode: saturation coerced to 0.14 to 0.50, lightness fixed at 0.91,
 * so the background is pale but keeps its hue. No new image decode: the
 * palette already read at 128 px is the source.
 */
fun layaPaletteBackground(palette: MeshPalette): Color {
    val colors = palette.colors
    if (colors.isEmpty()) return if (Immersive.light) Immersive.Page else APPLE_DARK_FALLBACK
    val dominant = colors.first()
    val vibrant = colors.maxByOrNull { color -> layaChroma(color) }
    val source = if (layaChroma(dominant) >= LAYA_MIN_CHROMA) {
        dominant
    } else if (vibrant != null && layaChroma(vibrant) >= LAYA_MIN_CHROMA) {
        vibrant
    } else {
        dominant
    }
    return layaDarkLight(source)
}

/** The Laya dark and light rule keeps the frost tint readable under the controls. */
fun layaDarkLight(source: Color): Color {
    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(source.toArgb(), it) }
    return if (Immersive.light) {
        hsl[1] = adaptedArtworkSaturation(hsl[1], 0.14f, 0.50f)
        hsl[2] = 0.91f
        Color(ColorUtils.HSLToColor(hsl))
    } else {
        hsl[1] = adaptedArtworkSaturation(hsl[1], 0.20f, 0.62f)
        hsl[2] = 0.13f
        Color(ColorUtils.HSLToColor(hsl))
    }
}

/**
 * Fade the artwork (and only the artwork) into the frost behind it. The mask belongs to
 * the artwork's own layer, so it never masks the handle, controls or background.
 */
fun Modifier.appleCoverArtworkFade(
    extended: Boolean = false,
    strength: () -> Float = { 1f },
): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    val start = if (extended) EXTENDED_COVER_FADE_START else COVER_FADE_START
    val stops = Array(COVER_FADE_STOPS) { i ->
        val t = i / (COVER_FADE_STOPS - 1f)
        val y = start + (1f - start) * t
        // Zero slope at both ends keeps even a white sleeve from drawing a horizontal edge.
        val mix = smoothCoverFade(t)
        y to Color.Black.copy(alpha = mix)
    }
    val mask = Brush.verticalGradient(*stops)
    onDrawWithContent {
        drawContent()
        drawRect(mask, alpha = strength().coerceIn(0f, 1f), blendMode = BlendMode.DstOut)
    }
}

/**
 * This filter runs on Glide's worker once per artwork, on the same small software decode
 * used by the palette. Glide caches the result; the player just paints a bitmap, not a live
 * backdrop, and the static frost works on older Android and with reduced motion too.
 */
private object AppleFrostTransform : BitmapTransformation() {
    private const val KEY = "app.myspoti.apple-cover-frost.v1"

    override fun transform(pool: BitmapPool, source: Bitmap, outWidth: Int, outHeight: Int): Bitmap {
        val width = source.width
        val height = source.height
        val first = IntArray(width * height)
        val second = IntArray(first.size)
        source.getPixels(first, 0, width, 0, 0, width, height)
        val radius = (minOf(width, height) / 10).coerceAtLeast(1)
        repeat(3) {
            blurLines(first, second, lines = height, length = width, between = width, stride = 1, radius = radius)
            blurLines(second, first, lines = width, length = height, between = 1, stride = width, radius = radius)
        }
        return pool.get(width, height, Bitmap.Config.ARGB_8888).apply {
            density = source.density
            setHasAlpha(source.hasAlpha())
            setPixels(first, 0, width, 0, 0, width, height)
        }
    }

    /** One separable box pass, sliding a fixed window with edges clamped. */
    private fun blurLines(
        from: IntArray, to: IntArray, lines: Int, length: Int, between: Int, stride: Int, radius: Int,
    ) {
        val window = radius * 2 + 1
        for (line in 0 until lines) {
            val base = line * between
            fun at(i: Int) = from[base + i.coerceIn(0, length - 1) * stride]
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            for (i in -radius..radius) {
                val c = at(i)
                a += c ushr 24
                r += (c ushr 16) and 255
                g += (c ushr 8) and 255
                b += c and 255
            }
            for (i in 0 until length) {
                to[base + i * stride] = ((a / window) shl 24) or ((r / window) shl 16) or
                    ((g / window) shl 8) or (b / window)
                val remove = at(i - radius)
                val add = at(i + radius + 1)
                a += (add ushr 24) - (remove ushr 24)
                r += ((add ushr 16) and 255) - ((remove ushr 16) and 255)
                g += ((add ushr 8) and 255) - ((remove ushr 8) and 255)
                b += (add and 255) - (remove and 255)
            }
        }
    }

    override fun updateDiskCacheKey(digest: MessageDigest) = digest.update(KEY.toByteArray(Charsets.UTF_8))
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = KEY.hashCode()
}

/**
 * Detect a genuinely dark, neutral cover with a dark bottom edge. A bright B&W cover,
 * or a cover with a substantially colored upper half, keeps the normal artwork tint.
 * Read a bounded grid once per software bitmap, never in draw or animation.
 */
internal fun usesDarkAppleFrost(bitmap: Bitmap): Boolean {
    val count = 12
    var dark = 0
    var darkEdge = 0
    var colored = 0
    for (y in 0 until count) {
        val row = (y * 2 + 1) * bitmap.height / (count * 2)
        for (x in 0 until count) {
            val col = (x * 2 + 1) * bitmap.width / (count * 2)
            val pixel = bitmap.getPixel(col, row)
            val r = (pixel ushr 16) and 0xff
            val g = (pixel ushr 8) and 0xff
            val b = pixel and 0xff
            val bright = maxOf(r, g, b)
            if (bright - minOf(r, g, b) > 28) colored++
            if (bright <= 31) {
                dark++
                if (y >= 9) darkEdge++
            }
        }
    }
    return dark >= 80 && darkEdge >= 27 && colored <= 8
}

@Composable
internal fun AppleCoverBackground(
    palette: MeshPalette, imageUrl: String?, modifier: Modifier = Modifier,
    coverShare: Float = APPLE_COVER_SHARE,
) {
    val context = LocalContext.current.applicationContext
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    // Kept across a change of cover: the page behind stays the outgoing song's until the new blur is
    // ready, then goes over to it in a fade, never through a flat colour.
    var frost by remember { mutableStateOf<Bitmap?>(null) }
    var outgoing by remember { mutableStateOf<Bitmap?>(null) }
    var arrival by remember { mutableFloatStateOf(1f) }
    val fade = remember { arrayOf<Job?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    DisposableEffect(context, imageUrl) {
        if (imageUrl.isNullOrBlank()) frost = null
        val requests = Glide.with(context)
        val target = imageUrl?.takeIf(String::isNotBlank)?.let { url ->
            requests.asBitmap().load(url).override(COVER_DECODE_PX, COVER_DECODE_PX)
                .downsample(DownsampleStrategy.FIT_CENTER).disallowHardwareConfig().transform(AppleFrostTransform)
                .into(object : CustomTarget<Bitmap>() {
                    override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                        // A copy of our own: Glide takes its bitmap back when the next cover is asked for.
                        val ready = runCatching { resource.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return
                        val before = frost
                        fade[0]?.cancel()
                        frost = ready
                        outgoing = before.takeUnless { reduce }
                        arrival = if (outgoing == null) 1f else 0f
                        if (outgoing != null) fade[0] = scope.launch {
                            Animatable(0f).animateTo(1f, tween(FROST_FADE_MS)) { arrival = value }
                            outgoing = null
                        }
                    }

                    override fun onLoadCleared(placeholder: Drawable?) = Unit
                })
        }
        onDispose { target?.let(requests::clear) }
    }

    // The page's own colour goes over with the blur instead of ahead of it.
    val page = animateColorAsState(
        layaPaletteBackground(palette),
        if (reduce || frost == null) snap() else tween(FROST_FADE_MS),
        label = "frostPage",
    ).value
    Box(modifier) {
        outgoing?.let { FrostLayer(it, page, coverShare, Modifier.fillMaxSize()) }
        FrostLayer(
            frost, page, coverShare,
            Modifier.fillMaxSize().then(if (outgoing == null) Modifier else Modifier.graphicsLayer { alpha = arrival }),
        )
    }
}

private const val FROST_FADE_MS = 620

/** One cover's blur under its own wash: the whole page behind the Full bleed player. */
@Composable
private fun FrostLayer(frost: Bitmap?, page: Color, coverShare: Float, modifier: Modifier) {
    val light = Immersive.light
    val darkCover = remember(frost) { frost?.let(::usesDarkAppleFrost) ?: false } && !light
    val tint = if (darkCover) Color(0xFF080808) else page
    val join = (coverShare.takeIf(Float::isFinite) ?: APPLE_COVER_SHARE).coerceIn(0.54f, 0.70f)
    val scrim = remember(frost, tint, darkCover, light, join) {
        if (darkCover) Brush.verticalGradient(
            // Keep the proven near-black join for genuinely dark, neutral sleeves.
            0f to tint.copy(alpha = 0.96f),
            0.64f to tint.copy(alpha = 0.96f),
            1f to tint.copy(alpha = 0.80f),
        ) else {
            // Derive separate washes from the upper and lower regions of the same blurred image.
            // This preserves a sleeve's changing hue down to the controls instead of laying a
            // flat, single palette colour over them. Sampling only reruns when the bitmap changes.
            val upper = frost?.let { layaDarkLight(frostBand(it, 0.42f)) } ?: tint
            val lower = frost?.let { layaDarkLight(frostBand(it, 0.76f)) } ?: tint
            val neutral = if (light) Color(0xFFF5F5F7) else Color(0xFF101012)
            Brush.verticalGradient(
                0f to lerp(tint, upper, 0.55f).copy(alpha = 0.39f),
                0.35f to upper.copy(alpha = 0.45f),
                0.53f to lerp(upper, lower, 0.45f).copy(alpha = 0.62f),
                // The credits join keeps some underlying texture; the increasing body protects
                // fine text and transport glyphs even with a very bright or busy cover.
                join to lerp(upper, lower, 0.68f).copy(alpha = 0.72f),
                0.76f to lerp(lower, neutral, 0.23f).copy(alpha = 0.78f),
                1f to lerp(lower, neutral, 0.38f).copy(alpha = 0.86f),
            )
        }
    }
    Box(modifier.background(tint)) {
        frost?.let {
            Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds)
        }
        Box(Modifier.fillMaxSize().background(scrim))
    }
}

/** Smoothstep profile for the sharp crop: both endpoints are flat and the mask stays monotone. */
internal fun smoothCoverFade(fraction: Float): Float {
    val t = fraction.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** A bounded average of a region of the software frost, so one bright fleck cannot set its hue. */
internal fun frostBand(bitmap: Bitmap, fraction: Float): Color {
    val center = (fraction.coerceIn(0f, 1f) * (bitmap.height - 1)).toInt()
    val stride = (bitmap.height / 16).coerceAtLeast(1)
    var red = 0
    var green = 0
    var blue = 0
    for (row in -1..1) {
        val y = (center + row * stride).coerceIn(0, bitmap.height - 1)
        for (column in 0..4) {
            val x = (column * 2 + 1) * bitmap.width / 10
            val pixel = bitmap.getPixel(x, y)
            red += (pixel ushr 16) and 255
            green += (pixel ushr 8) and 255
            blue += pixel and 255
        }
    }
    return Color(red / 15, green / 15, blue / 15)
}
