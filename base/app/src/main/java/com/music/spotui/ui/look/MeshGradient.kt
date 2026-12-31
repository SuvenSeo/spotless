/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/MeshGradient.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 *
 * Changes: the artwork is loaded with Glide and quantised with androidx Palette, as the rest
 * of Myspoti does (di/Palette); "reduce animation" is the system's animator scale; the motion
 * artwork frame, the watch export and BitChord's own welcome palettes are left out.
 */
package com.music.spotui.ui.look

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlinx.coroutines.launch
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.music.spotui.di.COVER_DECODE_PX
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val FallbackColors = listOf(
    Color(0xFF3A1C71),
    Color(0xFFD76D77),
    Color(0xFF2B5876),
    Color(0xFFFFAF7B),
)

/** The four mesh colours, wrapped so the backdrop can skip recomposition. */
@Immutable
data class MeshPalette(val colors: List<Color>)

/** [from] blended into [to] by [fraction], colour by colour (a crossfade between two songs). */
fun lerp(from: MeshPalette, to: MeshPalette, fraction: Float): MeshPalette {
    fun four(p: MeshPalette) = (p.colors.ifEmpty { FallbackColors } + FallbackColors).take(4)
    return MeshPalette(four(from).zip(four(to)) { a, b -> androidx.compose.ui.graphics.lerp(a, b, fraction) })
}

/**
 * The Immersive player's backdrop: four luminous colour blobs sampled from
 * the album art, drawn as soft radial gradients and blurred into a mesh.
 * Colour changes on track skip crossfade over ~1.4s instead of snapping.
 *
 * The blobs drift when there is a reason to — the player opening, or
 * [trackKey] changing — and then come to rest. Orbiting forever would mean
 * re-blurring a full-screen layer at display refresh rate for as long as the
 * player is up: the most expensive thing on screen, for motion that reads as
 * ambient at best. The settled frame looks the same; only the battery drain is gone.
 */
@Composable
fun MeshGradientBackground(
    palette: MeshPalette,
    modifier: Modifier = Modifier,
    trackKey: Any? = null,
    /** Below 1 the field is laid over whatever is behind it (the player's artwork ground). */
    alpha: Float = 1f,
    driftMillis: Int = 8_000,
    /**
     * Keep the blobs orbiting instead of letting them settle. Off wherever the
     * mesh fills a screen, for the reason in the note above.
     */
    continuous: Boolean = false,
    /**
     * How far the blobs are smeared. The default is sized for a full screen;
     * a small surface needs proportionally less, or the four colours blend into
     * one wash before they reach its edges.
     */
    blurRadius: Dp = 64.dp,
    /**
     * Off for a surface that should read as a still image: colours snap
     * straight to target instead of crossfading, and the blobs never drift
     * on a [trackKey] change, only settling once on first composition.
     */
    animated: Boolean = true,
    /**
     * How long a palette change takes to crossfade. A track skip wants it
     * brisk; a surface that changes colour on a timer wants it long enough
     * that one fade runs into the next and the colour never sits still.
     */
    colorFadeMillis: Int = 1400,
    /** During an audio overlap use the real deck position, not a new tween on every frame. */
    blendFrom: MeshPalette? = null,
    blendProgress: (() -> Float)? = null,
) {
    val reduceAnimation = rememberReduceMotion()

    val tuned = remember(palette) { palette.tunedColors() }
    val outgoing = remember(blendFrom, reduceAnimation, animated, blendProgress) {
        if (animated && !reduceAnimation && blendProgress != null) blendFrom?.tunedColors() else null
    }
    val sourceBase = remember(outgoing) { outgoing?.first()?.dimmed() }
    val targetBase = remember(tuned) { tuned.first().dimmed() }

    // Keep the state objects, not their values: palette animation invalidates the brushes
    // and background at draw time, without rebuilding the composable four times a beat.
    val colorSpec: AnimationSpec<Color> =
        if (reduceAnimation || !animated || outgoing != null) snap() else tween(colorFadeMillis)
    val animatedColors = tuned.mapIndexed { index, color ->
        animateColorAsState(color, colorSpec, label = "meshColor$index")
    }
    val baseColor = animateColorAsState(targetBase, colorSpec, label = "meshBase")

    // Read in the draw lambda, not here: an Animatable read during draw
    // invalidates only the drawing, leaving composition out of the loop.
    val phase = remember { Animatable(0f) }
    LaunchedEffect(trackKey, reduceAnimation, continuous, animated) {
        when {
            !animated || reduceAnimation -> phase.snapTo(0f)
            // A full turn at a time, restarted rather than looped with an
            // infinite spec: the blobs' speeds are irrational multiples of each
            // other, so the pattern never repeats, and a linear phase keeps the
            // orbit even instead of easing to a halt each lap.
            continuous -> while (isActive) {
                phase.animateTo(
                    targetValue = phase.value + (2 * PI).toFloat(),
                    animationSpec = tween(driftMillis * 4, easing = LinearEasing),
                )
            }
            else -> phase.animateTo(
                targetValue = phase.value + DRIFT_RADIANS,
                animationSpec = tween(driftMillis, easing = FastOutSlowInEasing),
            )
        }
    }

    // Scale up slightly so the blur's clamped edges never show, then blur the
    // whole layer (RenderEffect, API 31+; a no-op below — the radial falloff
    // already reads soft there).
    //
    // Clipped on the way out, and from a layer of its own rather than by setting
    // `clip` on the one below: that one clips what is drawn *into* it, in its own
    // coordinates, and the scale is applied after — so the overhang the scale
    // creates survives it. This has to sit outside the scale to contain it.
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer {
                scaleX = 1.3f
                scaleY = 1.3f
                // Over the artwork ground the field is a tint on a picture, not a page of its own.
                this.alpha = alpha
            }
            .drawBehind {
                val color = if (sourceBase != null && blendProgress != null) {
                    androidx.compose.ui.graphics.lerp(sourceBase, targetBase, blendProgress().coerceIn(0f, 1f))
                } else baseColor.value
                drawRect(color)
            }
            .blur(blurRadius)
            // The washes are built once per palette and size, not once per frame: this drifts for
            // eight seconds after every song change, and each frame used to allocate four gradients,
            // their colour lists and the scrim. The drift itself is read inside the draw block, so
            // it invalidates the drawing and nothing else.
            .drawWithCache {
                val radius = size.maxDimension * 0.62f
                val fraction = if (outgoing == null) 1f else blendProgress?.invoke()?.coerceIn(0f, 1f) ?: 1f
                val washes = animatedColors.mapIndexed { index, state ->
                    val color = if (outgoing == null) state.value
                        else androidx.compose.ui.graphics.lerp(outgoing[index], tuned[index], fraction)
                    Brush.radialGradient(
                        colors = listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0f)),
                        // Centred on the origin, and drawn at each anchor through a translate: a
                        // brush whose centre is its circle's would have to be made anew every frame.
                        center = Offset.Zero,
                        radius = radius,
                    )
                }
                // Gentle scrim so white text stays legible over bright art.
                val scrim = Brush.verticalGradient(
                    colors = listOf(
                        Color.Black.copy(alpha = 0.10f),
                        Color.Black.copy(alpha = 0.38f),
                    ),
                )
                onDrawBehind {
                    val drift = phase.value
                    washes.forEachIndexed { index, brush ->
                        val anchor = MeshAnchors[index]
                        val centerX = (anchor.x + 0.16f * cos(drift * MeshSpeeds[index] + index * 1.7f)) * size.width
                        val centerY = (anchor.y + 0.16f * sin(drift * MeshSpeeds[index] * 0.9f + index * 2.3f)) * size.height
                        translate(centerX, centerY) {
                            drawCircle(brush = brush, radius = radius, center = Offset.Zero)
                        }
                    }
                    drawRect(brush = scrim)
                }
            },
    ) {}
}

/** Where the four washes sit, and how fast each of them turns against the others. */
private val MeshAnchors = listOf(
    Offset(0.20f, 0.25f),
    Offset(0.80f, 0.20f),
    Offset(0.75f, 0.80f),
    Offset(0.25f, 0.75f),
)
private val MeshSpeeds = listOf(1f, -0.7f, 0.85f, -1.15f)

/**
 * How long each palette in a [cyclingMeshPalette] is held, which is also how
 * long the fade into it takes — pass it as `colorFadeMillis` so one crossfade
 * runs straight into the next and the colour is never at rest.
 */
const val MESH_CYCLE_MILLIS = 3_600

/**
 * Steps through [palettes] for as long as the caller is composed, one every
 * [stepMillis]. With animations off every step would be a snap, so there it
 * stays on the first palette instead.
 */
@Composable
fun cyclingMeshPalette(palettes: List<MeshPalette>, stepMillis: Int = MESH_CYCLE_MILLIS): MeshPalette {
    val reduceAnimation = rememberReduceMotion()
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(reduceAnimation, stepMillis) {
        if (reduceAnimation) return@LaunchedEffect
        while (isActive) {
            delay(stepMillis.toLong())
            step++
        }
    }
    return palettes[step % palettes.size]
}

/**
 * Loads the artwork with Glide (software bitmap, thumbnail-sized) and pulls a
 * 4-colour palette out of it. Recomputes when [imageUrl] changes.
 */
@Composable
fun rememberArtworkColors(imageUrl: String?): MeshPalette = rememberArtworkPalette(imageUrl, positional = false)

/**
 * The player's palette: the same colours, read as the cover's four corners when "Cover layout" is
 * chosen in Settings > Display ([MeshPaletteMode.POSITIONAL]). Only the player reads it this way;
 * every other surface keeps the swatches, so nothing else on screen changes with the setting.
 */
@Composable
fun rememberPlayerColors(imageUrl: String?): MeshPalette =
    rememberArtworkPalette(imageUrl, com.music.spotui.data.preferences.PlayerBackdropPref.palette ==
        com.music.spotui.data.preferences.MeshPaletteMode.POSITIONAL)

@Composable
private fun rememberArtworkPalette(imageUrl: String?, positional: Boolean): MeshPalette {
    val context = LocalContext.current
    // Not reset when the url changes: the last cover's colours stay until the new ones are known,
    // so a song change goes straight from one palette to the next, not through the stock purple.
    var palette by remember { mutableStateOf(MeshPalette(FallbackColors)) }

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    DisposableEffect(imageUrl, positional) {
        if (imageUrl == null) palette = MeshPalette(FallbackColors)
        var job: kotlinx.coroutines.Job? = null
        val target = if (imageUrl == null) null else loadArtwork(context, imageUrl) { bitmap ->
            // The quantising off the main thread (it held it ~160 ms at each song change), on a
            // small copy of its own: Glide may recycle its bitmap once the target is cleared.
            val small = Bitmap.createScaledBitmap(bitmap, PALETTE_PX, PALETTE_PX, true)
            job = scope.launch(kotlinx.coroutines.Dispatchers.Default) {
                val colors = if (positional) artworkCornerColors(small) else artworkMeshColors(small)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { palette = MeshPalette(colors) }
            }
        }
        onDispose { job?.cancel(); target?.let { Glide.with(context.applicationContext).clear(it) } }
    }
    return palette
}

private fun loadArtwork(context: Context, imageUrl: String, onLoaded: (Bitmap) -> Unit): CustomTarget<Bitmap> =
    Glide.with(context.applicationContext)
        .asBitmap()
        .load(imageUrl)
        .override(COVER_DECODE_PX, COVER_DECODE_PX) // the same decode as the colours of the player: Glide reuses it
        .disallowHardwareConfig() // Palette needs pixel access
        .into(object : CustomTarget<Bitmap>() {
            override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) = onLoaded(resource)
            override fun onLoadCleared(placeholder: Drawable?) = Unit
        })

/**
 * How far the blobs travel in one settle. A shade under half a turn: enough
 * that the backdrop visibly reacts to a track change, short of a full orbit
 * that would land the blobs back where they started.
 */
/** The side of the copy the colours are taken from (Palette scales to about this anyway). */
private const val PALETTE_PX = 112

private const val DRIFT_RADIANS = (PI * 0.45f).toFloat()

/**
 * Four mesh colours drawn from the artwork.
 *
 * The named swatches — vibrant, muted and friends — are a convenience over the
 * full set, and on dark or desaturated sleeves every vibrant slot comes back
 * null. Topping the rest up from [FallbackColors] is what left those covers
 * sitting under the stock purple. So the whole swatch list is read instead, and
 * any shortfall is derived from the art's own colours rather than borrowed.
 */
fun artworkMeshColors(bitmap: Bitmap): List<Color> {
    fun swatchesOf(clearFilters: Boolean): List<Color> =
        Palette.from(bitmap).maximumColorCount(24)
            .apply { if (clearFilters) clearFilters() }
            .generate()
            .swatches
            .sortedByDescending { it.population }
            .map { Color(it.rgb) }

    val found = swatchesOf(clearFilters = false).ifEmpty {
        // The default filter discards near-black and near-white, which on a
        // monochrome sleeve can be everything there is.
        swatchesOf(clearFilters = true)
    }

    val distinct = found.distinctEnough()
    return when {
        distinct.isEmpty() -> FallbackColors
        distinct.size >= 4 -> distinct.take(4)
        else -> distinct.expandedToFour()
    }
}

/**
 * The four colours read as the cover's corners, in reading order: top left, top right, bottom
 * left, bottom right.
 *
 * Four swatches describe what colours a sleeve *has*; this describes where they are. On a sleeve
 * that is half sky and half field, the swatches can hand back four browns while this hands back
 * the blue and the green in the half of the field they occupy, which is what makes the backdrop
 * read as the artwork rather than as its average.
 *
 * Sampled from a handful of points per corner of the small copy the palette is already taken from,
 * so it costs a few dozen `getPixel` calls on a worker thread, not a Bitmap allocation.
 */
fun artworkCornerColors(bitmap: Bitmap): List<Color> {
    val w = bitmap.width
    val h = bitmap.height
    fun corner(x0: Int, y0: Int): Color {
        var r = 0f
        var g = 0f
        var b = 0f
        var n = 0
        // Six points a side inside the corner's own quarter: enough to miss a lone logo, few
        // enough that a 112 px copy is read in microseconds.
        for (i in 0 until CORNER_STEPS) for (j in 0 until CORNER_STEPS) {
            val x = (x0 + (w / 2) * (i + 0.5f) / CORNER_STEPS).toInt().coerceIn(0, w - 1)
            val y = (y0 + (h / 2) * (j + 0.5f) / CORNER_STEPS).toInt().coerceIn(0, h - 1)
            val c = bitmap.getPixel(x, y)
            val a = android.graphics.Color.alpha(c) / 255f
            r += android.graphics.Color.red(c) * a
            g += android.graphics.Color.green(c) * a
            b += android.graphics.Color.blue(c) * a
            n++
        }
        return Color((r / n).toInt().coerceIn(0, 255), (g / n).toInt().coerceIn(0, 255), (b / n).toInt().coerceIn(0, 255))
    }
    return listOf(corner(0, 0), corner(w / 2, 0), corner(0, h / 2), corner(w / 2, h / 2))
}

private const val CORNER_STEPS = 6

/** Drop near-duplicates, so the four blobs don't collapse into one wash. */
private fun List<Color>.distinctEnough(): List<Color> {
    val kept = mutableListOf<Color>()
    forEach { color -> if (kept.none { it.isCloseTo(color) }) kept += color }
    return kept
}

private fun Color.isCloseTo(other: Color): Boolean {
    val a = hsl()
    val b = other.hsl()
    val hueGap = abs(a[0] - b[0]).let { min(it, 360f - it) }
    return hueGap < 15f && abs(a[2] - b[2]) < 0.12f
}

/** Fill the empty slots off the art itself, fanning hue and lightness out. */
private fun List<Color>.expandedToFour(): List<Color> {
    val out = toMutableList()
    var step = 1
    while (out.size < 4) {
        out += this[(out.size - size) % size].shifted(24f * step, 0.12f * step)
        step++
    }
    return out
}

private fun Color.shifted(hue: Float, lightness: Float): Color {
    val hsl = hsl()
    hsl[0] = (hsl[0] + hue) % 360f
    hsl[2] = (hsl[2] + lightness).coerceIn(0.2f, 0.7f)
    return Color(ColorUtils.HSLToColor(hsl))
}

private fun Color.hsl(): FloatArray =
    FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }

private fun MeshPalette.tunedColors() = (colors.ifEmpty { FallbackColors } + FallbackColors)
    .take(4).map { it.tuned() }

/** Boost saturation on chromatic covers while keeping monochrome/neutral sleeves neutral (adapted from TeamBitChord/BitChord, GPL-3.0). */
private fun Color.tuned(): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(toArgb(), hsl)
    hsl[1] = if (hsl[1] < 0.12f) 0f else (hsl[1] * 1.35f).coerceAtMost(1f)
    hsl[2] = hsl[2].coerceIn(0.28f, 0.58f)
    return Color(ColorUtils.HSLToColor(hsl))
}

/**
 * The colour words sit on over the mesh of [palette], as one flat estimate: half way between the
 * field's average and its hardest corner (the [darkest] one for dark words, else the brightest),
 * under the mesh's own scrim at the height of the player's credits and controls.
 */
internal fun meshTextGround(palette: MeshPalette, darkest: Boolean): Color {
    val field = palette.tunedColors()
    val hardest = if (darkest) field.minBy { it.luminance() } else field.maxBy { it.luminance() }
    val count = field.size.toFloat()
    val average = Color(field.sumOf { it.red.toDouble() }.toFloat() / count,
        field.sumOf { it.green.toDouble() }.toFloat() / count, field.sumOf { it.blue.toDouble() }.toFloat() / count)
    val mixed = androidx.compose.ui.graphics.lerp(average, hardest, 0.5f)
    return Color.Black.copy(alpha = 0.24f).compositeOver(mixed)
}

private fun Color.dimmed(): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(toArgb(), hsl)
    hsl[2] = 0.12f
    return Color(ColorUtils.HSLToColor(hsl))
}

/**
 * The player's artwork ground: the cover itself, decoded small and drawn large.
 *
 * A 96 px decode stretched over the page is soft by construction — every pixel is a bilinear mix
 * of its neighbours — so the ground carries the artwork's own light and hue relationships at the
 * cost of one small bitmap and one draw, with no RenderEffect (it works from API 29, where
 * [androidx.compose.ui.draw.blur] does nothing at all and a blurred cover would come out sharp).
 *
 * The covers crossfade into each other, as the mesh's colours do, so a track change is one
 * dissolve rather than a flash of the next sleeve.
 */
@Composable
fun PlayerArtworkGround(imageUrl: String?, modifier: Modifier = Modifier, sharp: Boolean = false) {
    val context = LocalContext.current
    // Kept across a change: the sleeve going out stays until the new one is decoded, exactly as
    // the mesh keeps the last palette (a song change never passes through the stock colours).
    var shown by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var previous by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val fade = remember { androidx.compose.animation.core.Animatable(1f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    DisposableEffect(imageUrl) {
        var target: com.bumptech.glide.request.target.CustomTarget<Bitmap>? = null
        if (!imageUrl.isNullOrBlank()) {
            target = com.bumptech.glide.Glide.with(context.applicationContext)
                .asBitmap()
                .load(imageUrl)
                // Sharp is the full-bleed page: big enough for a phone's longest side, small
                // enough that a 10000 px master is never decoded whole for a background.
                .override(
                    if (sharp) ARTWORK_COVER_PX else ARTWORK_GROUND_PX,
                    if (sharp) ARTWORK_COVER_PX else ARTWORK_GROUND_PX,
                )
                // Upstream's own hoist: a hardware bitmap cannot be drawn through this path on
                // every device, and the size is tiny anyway.
                .disallowHardwareConfig()
                .into(object : com.bumptech.glide.request.target.CustomTarget<Bitmap>() {
                    override fun onResourceReady(resource: Bitmap, transition: com.bumptech.glide.request.transition.Transition<in Bitmap>?) {
                        previous = shown
                        shown = resource.asImageBitmap()
                        // The dissolve, from the Glide callback's thread onto the animation clock.
                        scope.launch {
                            fade.snapTo(0f)
                            fade.animateTo(1f, androidx.compose.animation.core.tween(ARTWORK_GROUND_FADE_MS))
                            previous = null
                        }
                    }

                    override fun onLoadCleared(placeholder: android.graphics.drawable.Drawable?) = Unit
                })
        }
        onDispose { target?.let { com.bumptech.glide.Glide.with(context.applicationContext).clear(it) } }
    }

    Box(modifier.fillMaxSize().clipToBounds().background(ImmersiveMeshBase)) {
        // The cover going out, held under the incoming one for the length of the dissolve.
        previous?.let { old ->
            Image(
                bitmap = old,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low,
                modifier = Modifier.fillMaxSize(),
            )
        }
        shown?.let { art ->
            Image(
                bitmap = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                // The softness is the point: a low filter on a 96 px source reads as a wide blur
                // and keeps the upscale cheap on the GPU.
                filterQuality = if (sharp) FilterQuality.Medium else FilterQuality.Low,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value },
            )
        }
        // The scrim: the mesh's own weight under the soft ground, heavier under a sharp cover, where
        // white words can land on a white sleeve. The full-bleed page is read as a picture with the
        // player on it, so it carries the stronger of the two.
        Box(
            Modifier.fillMaxSize().background(
                if (sharp) {
                    // A full-bleed page: the artwork is left alone over its top half and taken down
                    // to near-black under the words and the transport, which is what lets a sharp
                    // sleeve sit under white type at all.
                    Brush.verticalGradient(
                        0.00f to Color.Black.copy(alpha = 0.16f),
                        0.42f to Color.Black.copy(alpha = 0.26f),
                        0.70f to Color.Black.copy(alpha = 0.62f),
                        1.00f to Color.Black.copy(alpha = 0.88f),
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.18f), Color.Black.copy(alpha = 0.46f)),
                    )
                },
            ),
        )
    }
}

/** Side of the cover decode the artwork ground draws (see [PlayerArtworkGround]). */
private const val ARTWORK_GROUND_PX = 96

/** The full-bleed page's decode: sharp enough to read as the sleeve, small enough to be cheap. */
private const val ARTWORK_COVER_PX = 1024

private const val ARTWORK_GROUND_FADE_MS = 600

/** The page colour the ground is laid on, so a cover that has not loaded is the page, not black. */
private val ImmersiveMeshBase: Color get() = com.music.spotui.ui.immersive.Immersive.Page

/**
 * The colours of the page a song was played from, for "Playlist colours in the player".
 *
 * The player knows the *context* (a playlist, an album) but not its sleeve; the page cache does,
 * and the app already wrote it there when that page was last opened. One lookup per context, kept
 * for four, so moving through a queue does not re-read anything.
 */
object PlayerContextWash {
    private val palettes = object : java.util.LinkedHashMap<String, MeshPalette>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MeshPalette>?) = size > 4
    }

    /** The context's colours, read off the page cache; null when the page was never opened. */
    suspend fun palette(contextUri: String): MeshPalette? {
        if (contextUri.isBlank()) return null
        val id = contextUri.substringAfterLast(':')
        if (id.isBlank()) return null
        synchronized(palettes) { palettes[id]?.let { return it } }
        val cover = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.music.spotui.data.api.ScreenCache.page(id).read()?.coverUri }.getOrNull()
        } ?: return null
        if (cover.isBlank()) return null
        // The old path returned a bitmap to Main for quantisation and never released its
        // Glide target. Keep the target alive only for the worker's pixel reads.
        val mesh = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val manager = Glide.with(com.music.spotui.di.Graph.app)
            val target = manager.asBitmap().load(cover).override(COVER_DECODE_PX, COVER_DECODE_PX)
                .disallowHardwareConfig().submit()
            try {
                val bitmap = kotlinx.coroutines.runInterruptible { target.get() }
                MeshPalette(artworkMeshColors(bitmap))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                manager.clear(target)
            }
        } ?: return null
        synchronized(palettes) { palettes[id] = mesh }
        return mesh
    }

    /** [song]'s colours with a quarter of the context's mixed in, so a playlist keeps an identity. */
    fun blended(song: MeshPalette, context: MeshPalette?): MeshPalette =
        if (context == null) song else lerp(song, context, CONTEXT_WASH)
}

/** How much of the context's colour goes into the player's field. */
private const val CONTEXT_WASH = 0.25f
