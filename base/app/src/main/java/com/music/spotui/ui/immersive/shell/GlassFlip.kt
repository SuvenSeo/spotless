/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate

/*
 * As Apple's bars do, the floating chrome turns pale over bright content and dark over dim
 * content, whatever the theme, and its words and glyphs turn with it. The page behind the chrome
 * is sampled a few times a second while it moves, from its own recording, into a bitmap a couple
 * of dozen pixels wide.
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
 * [pale] from 0 (dark glass) to 1 (pale) while the chrome turns, and how bright the page behind it
 * was last seen to be. [isPale] changes halfway through a turn, so words never match their glass.
 */
@Stable
internal class ChromeFlip(val pale: State<Float>, private val halfway: State<Boolean>, val behind: State<Float>) {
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
    val behind = remember(light) { mutableFloatStateOf(if (light) 1f else 0f) }
    if (page != null) {
        val layer = rememberGraphicsLayer()
        val units = LocalDensity.current
        val ground = rememberUpdatedState(Immersive.Page)
        LaunchedEffect(page, spot, light, units) {
            snapshotFlow { page.moves to spot.laidOut }.conflate().collect {
                val at = spot.coordinates?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 }
                if (at != null) {
                    // A few pixels across are enough for the mean of what lies behind.
                    val wide = SAMPLE_WIDTH
                    val tall = (wide.toFloat() * at.size.height / at.size.width).roundToInt().coerceIn(2, wide)
                    val luma = runCatching {
                        layer.record(units, LayoutDirection.Ltr, IntSize(wide, tall)) {
                            drawRect(ground.value)
                            scale(wide.toFloat() / at.size.width, tall.toFloat() / at.size.height, Offset.Zero) {
                                with(page) { drawBackdrop(units, at, null) }
                            }
                        }
                        meanLuma(layer.toImageBitmap().asAndroidBitmap())
                    }.getOrNull()
                    if (luma != null) {
                        pale.value = chromeShouldBePale(pale.value, luma, light)
                        // In steps, so a scroll does not recompose the words for every shade.
                        behind.floatValue = (luma * 10f).roundToInt() / 10f
                    }
                }
                delay(SAMPLE_EVERY_MS)
            }
        }
    }
    val progress = animateFloatAsState(if (pale.value) 1f else 0f, tween(FLIP_MS), label = "chromeFlip")
    val halfway = remember(progress) { derivedStateOf { progress.value > 0.5f } }
    return remember(progress, halfway, behind) { ChromeFlip(progress, halfway, behind) }
}

private fun meanLuma(bitmap: Bitmap): Float {
    val readable = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
    val pixels = IntArray(readable.width * readable.height)
    readable.getPixels(pixels, 0, readable.width, 0, 0, readable.width, readable.height)
    var sum = 0f
    for (pixel in pixels) {
        sum += 0.2126f * (pixel shr 16 and 0xFF) + 0.7152f * (pixel shr 8 and 0xFF) + 0.0722f * (pixel and 0xFF)
    }
    return sum / (pixels.size * 255f)
}

private const val SAMPLE_WIDTH = 24
private const val SAMPLE_EVERY_MS = 100L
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
    return readableOnGlass(if (flip.isPale) Immersive.AccentInk else Immersive.Accent, flip.isPale, flip.behind.value)
}

/**
 * [ink] on glass that is [pale] or dark over a page of mean luma [behind]: moved towards black or
 * white only as far as it takes to stand 3 to 1 from the glass, and never much past half way, so
 * the accent still reads as the accent.
 */
internal fun readableOnGlass(ink: Color, pale: Boolean, behind: Float): Color {
    val y = behind.coerceIn(0f, 1f)
    val tone = if (pale) minOf(132.5f / 255f + 0.502f * y, 0.977f) else (31.72f + 254.4f * y - 101.01f * y * y) / 255f
    val glass = Color(tone, tone, tone).luminance()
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
