/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LayerBackdrop
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/*
 * As Apple's bars do, the floating chrome turns pale over bright content and dark over dim
 * content, whatever the theme, and its words and glyphs turn with it. The page behind the chrome
 * is sampled a few times a second while it moves, from its own recording, into a bitmap a couple
 * of dozen pixels wide. Reading it back waits for the GPU, so that happens off the UI thread, and
 * the chrome looks less often while nothing behind it changes.
 */

/** Where the chrome stands on screen, for sampling what lies behind it. */
@Stable
internal class ChromeSpot {
    var coordinates: LayoutCoordinates? = null
        private set

    /** Bumped on every layout, so a chrome that moves or first appears is sampled again. */
    var laidOut by mutableIntStateOf(0)
        private set

    fun at(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        laidOut++
    }
}

/**
 * [pale] from 0 (dark glass) to 1 (pale) while the chrome turns, and the colour of the page behind
 * the tabs as last seen. [isPale] changes halfway through a turn, so words never match their glass.
 */
@Stable
internal class ChromeFlip(val pale: State<Float>, private val halfway: State<Boolean>, val behind: State<Color>) {
    val isPale: Boolean get() = halfway.value
}

/** The flip of the chrome this is composed in; null leaves glass and words to the theme. */
internal val LocalChromeFlip = compositionLocalOf<ChromeFlip?> { null }

/**
 * Whether glass over a page of mean luma [luma] should be pale, given that it [pale] is now, in a
 * [light] theme or not. The two limits keep it from flickering at a boundary, and each theme
 * holds on to its own glass longer.
 */
internal fun chromeShouldBePale(pale: Boolean, luma: Float, light: Boolean): Boolean {
    val low = if (light) 0.30f else 0.45f
    val high = if (light) 0.42f else 0.55f
    return luma > if (pale) low else high
}

/** The flip for chrome standing at [spot] over [page]; the theme's own glass without a page. */
@Composable
internal fun rememberChromeFlip(page: LayerBackdrop?, spot: ChromeSpot): ChromeFlip {
    val light = Immersive.light
    val pale = remember(light) { mutableStateOf(light) }
    val behind = remember(light) { mutableStateOf(if (light) Color.White else Color.Black) }
    if (page != null) {
        val layer = rememberGraphicsLayer()
        val units = LocalDensity.current
        val ground = rememberUpdatedState(Immersive.Page)
        LaunchedEffect(page, spot, light, units) {
            // Looks in a row that found nothing new: a page animating in place (the playing bars,
            // a video) redraws for ever without changing what lies behind the chrome.
            var unchanged = 0
            snapshotFlow { page.moves to spot.laidOut }.conflate().collect {
                var cost = 0L
                val at = spot.coordinates?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 }
                if (at != null) {
                    // A few pixels across are enough for the mean of what lies behind.
                    val wide = SAMPLE_WIDTH
                    val tall = (wide.toFloat() * at.size.height / at.size.width).roundToInt().coerceIn(2, wide)
                    val seen = runCatching {
                        val started = System.nanoTime()
                        layer.record(units, LayoutDirection.Ltr, IntSize(wide, tall)) {
                            drawRect(ground.value)
                            scale(wide.toFloat() / at.size.width, tall.toFloat() / at.size.height, Offset.Zero) {
                                with(page) { drawBackdrop(units, at, null) }
                            }
                        }
                        val bitmap = layer.toImageBitmap().asAndroidBitmap()
                        cost = System.nanoTime() - started
                        if (bitmap.config == Bitmap.Config.HARDWARE) {
                            withContext(Dispatchers.Default) { behindColours(bitmap.copy(Bitmap.Config.ARGB_8888, false)) }
                        } else behindColours(bitmap)
                    }.getOrNull()
                    if (seen != null) {
                        val next = chromeShouldBePale(pale.value, seen.first, light)
                        // In steps, so a scroll does not recompose the words for every shade.
                        val colour = seen.second.inSteps()
                        unchanged = if (next == pale.value && colour == behind.value) unchanged + 1 else 0
                        pale.value = next
                        behind.value = colour
                    }
                    delay(sampleDelayMillis(unchanged, cost))
                }
            }
        }
    }
    val progress = animateFloatAsState(if (pale.value) 1f else 0f, tween(FLIP_MS), label = "chromeFlip")
    val halfway = remember(progress) { derivedStateOf { progress.value > 0.5f } }
    return remember(progress, halfway, behind) { ChromeFlip(progress, halfway, behind) }
}

/** The luma of the whole chrome, which turns together, and the mean colour of its lower half, where the tabs sit. */
private fun behindColours(bitmap: Bitmap): Pair<Float, Color> =
    luma(meanColour(bitmap, 0)) to meanColour(bitmap, bitmap.height / 2)

/** The mean colour of [readable] from row [top] down. */
private fun meanColour(readable: Bitmap, top: Int): Color {
    val from = top.coerceIn(0, readable.height - 1)
    val pixels = IntArray(readable.width * (readable.height - from))
    readable.getPixels(pixels, 0, readable.width, 0, from, readable.width, readable.height - from)
    var red = 0f
    var green = 0f
    var blue = 0f
    for (pixel in pixels) {
        red += pixel shr 16 and 0xFF
        green += pixel shr 8 and 0xFF
        blue += pixel and 0xFF
    }
    val whole = pixels.size * 255f
    return Color(red / whole, green / whole, blue / whole)
}

private fun luma(colour: Color): Float = 0.2126f * colour.red + 0.7152f * colour.green + 0.0722f * colour.blue

private fun Color.inSteps(): Color =
    Color((red * 10f).roundToInt() / 10f, (green * 10f).roundToInt() / 10f, (blue * 10f).roundToInt() / 10f)

/**
 * How long to wait before looking behind the chrome again, after [unchanged] looks in a row that
 * found nothing new and a last look that held the UI thread for [costNanos]: longer in both cases,
 * never so long that a scroll's end is missed by much.
 */
internal fun sampleDelayMillis(unchanged: Int, costNanos: Long): Long {
    val usual = if (unchanged >= LOOKS_UNTIL_CALM) CALM_EVERY_MS else SAMPLE_EVERY_MS
    return maxOf(usual, (costNanos / 1_000_000 * COST_SHARE).coerceAtMost(CALM_EVERY_MS))
}

private const val SAMPLE_WIDTH = 24
private const val SAMPLE_EVERY_MS = 200L
private const val CALM_EVERY_MS = 600L
private const val LOOKS_UNTIL_CALM = 5
private const val COST_SHARE = 40L
private const val FLIP_MS = 160

/** True where the chrome is the other theme's glass. */
@Composable
private fun flipped(): Boolean? {
    val flip = LocalChromeFlip.current ?: return null
    return flip.isPale.takeIf { it != Immersive.light }
}

/** [Immersive.Text] on the chrome's glass as it is now. */
@Composable
internal fun chromeText(): Color = when (flipped()) {
    true -> Color(0xFF0B0B0C)
    false -> Color.White
    null -> Immersive.Text
}

/** The accent on the chrome's glass as it is now, lightened or deepened until it reads over the page. */
@Composable
internal fun chromeAccent(): Color {
    val flip = LocalChromeFlip.current ?: return Immersive.AccentInk
    val ink = readableOnGlass(if (flip.isPale) Immersive.AccentInk else Immersive.Accent, flip.isPale, flip.behind.value)
    // Eased, so a page scrolling under the bar does not make the tab's colour step.
    val eased by animateColorAsState(ink, tween(FLIP_MS), label = "chromeAccent")
    return eased
}

/** What Apple's material makes of a flat page of colour [behind], as the shader does (see appleTone). */
internal fun glassColour(pale: Boolean, behind: Color): Color {
    val y = luma(behind).coerceIn(0f, 1f)
    val lifted = 132.5f / 255f + 0.502f * y
    val knee = 240f / 255f
    val tone = if (!pale) (31.72f + 254.4f * y - 101.01f * y * y) / 255f
        else if (lifted > knee) knee + (lifted - knee) * 0.45f else lifted
    val gain = if (pale) floatArrayOf(0.988f - 0.076f * y, 0.952f + 0.028f * y, 0.979f - 0.045f * y)
        else floatArrayOf(1.317f - 0.427f * y, 1.256f - 0.351f * y, 1.314f - 0.429f * y)
    fun channel(value: Float, gain: Float) = (tone + gain * (value - y)).coerceIn(0f, 1f)
    return Color(channel(behind.red, gain[0]), channel(behind.green, gain[1]), channel(behind.blue, gain[2]))
}

/**
 * [ink] on glass that is [pale] or dark over a page of colour [behind]: deepened on pale glass and
 * lightened on dark, as iOS does, only as far as it takes to stand 3 to 1 from it, and never much
 * past half way, so the accent still reads as the accent.
 */
internal fun readableOnGlass(ink: Color, pale: Boolean, behind: Color): Color {
    val glass = glassColour(pale, behind).luminance()
    val end = if (pale) Color.Black else Color.White
    var shade = ink
    for (step in 1..12) {
        val a = shade.luminance()
        if ((maxOf(a, glass) + 0.05f) / (minOf(a, glass) + 0.05f) >= 3f) break
        shade = lerp(ink, end, step / 20f)
    }
    return shade
}

/** The fill under the selected tab: a shade darker on pale glass, a shade lighter on dark. */
@Composable
internal fun chromeSelection(): Color {
    val pale = LocalChromeFlip.current?.isPale ?: Immersive.light
    return if (pale) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f)
}
