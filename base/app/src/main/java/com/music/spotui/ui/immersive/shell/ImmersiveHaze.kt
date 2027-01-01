/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/components/OptimizedHaze.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.shell

import android.os.Build
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.music.spotui.data.preferences.GlassStrengthPref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LayerBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.layerBackdrop
import dev.chrisbanes.haze.HazeState

/**
 * The app's own page, provided once by the host while the Immersive look is on: the identity a
 * surface is checked against to tell "the page behind me" from a Haze state of the caller's own.
 * The page itself is recorded by [immersiveHazeSource] into [LocalImmersiveBackdrop] (or
 * [LocalImmersiveFrostPage]), not into this state.
 *
 * Null (the default) means no page is being sampled: the bars then fall back to an
 * opaque fill.
 */
val LocalImmersiveHaze = compositionLocalOf<HazeState?> { null }

/**
 * The page recording the frost samples: provided by the host on Android 12+
 * while Liquid Glass is off. It is the same recording as the Liquid Glass one, which follows a
 * page or tab transition frame by frame (slide and fade). Null below Android 12, where
 * nothing can blur it.
 */
val LocalImmersiveFrostPage = compositionLocalOf<LayerBackdrop?> { null }

/** A [HazeState] kept for the lifetime of the calling composition. */
@Composable
fun rememberImmersiveHazeState(): HazeState = remember { HazeState() }

/**
 * Marks this content as what the frosted bars blur. Put it on the NavHost (or the screen's
 * scrolling content), not on the bars themselves. No-op when no [LocalImmersiveHaze] is provided.
 *
 * It records the content once, into the one page recording the bars and the glass read
 * ([LocalImmersiveBackdrop], or [LocalImmersiveFrostPage] while the frost is on).
 */
@Composable
fun Modifier.immersiveHazeSource(
    backdrop: LayerBackdrop? = LocalImmersiveBackdrop.current,
    frost: LayerBackdrop? = LocalImmersiveFrostPage.current,
): Modifier {
    val page = backdrop ?: frost
    return if (page == null) this else this.layerBackdrop(page)
}

/**
 * The frost of a bar or strip over the app's own page: a blur of the page recording
 * ([LocalImmersiveFrostPage]) under [tint], or, with nothing recorded to blur, the opaque plate. A
 * see-through tint over a sharp page cannot be read, so there is no such path. The body never thins
 * out past [readableBodyAlpha].
 */
@Composable
internal fun Modifier.immersiveFrost(
    state: HazeState,
    tint: Color = GlassTint.copy(alpha = 0.55f),
    blur: Float = 24f,
): Modifier {
    val page = LocalImmersiveFrostPage.current
    if (GlassDevice.solid || page == null || state !== LocalImmersiveHaze.current) return this.immersiveSolidPlate(tint)
    val strength = GlassStrengthPref.value
    val alpha = maxOf(bodyAlphaAt(tint.alpha, strength), readableBodyAlpha(tint, strength, Immersive.light))
    return this.immersivePageFrost(page, tint.copy(alpha = alpha), blur * diffusionAt(strength))
}

/**
 * The glass of the floating bars: [shape]-clipped frost over the page when one is provided,
 * the material without its sample when nothing can be blurred (opaque then), and the hairline edge in both
 * cases.
 *
 * With Liquid Glass on (Settings > Display, Android 12+, see [rememberLiquidGlassActive]) and
 * [state] the app's own page ([LocalImmersiveHaze], the default), the same call draws real glass
 * instead: the page refracted through a lens, a rim of light and a soft shadow
 * ([immersiveLiquidGlass]). A [state] of your own keeps its frost; null draws the fallback.
 *
 * Below Android 12 nothing can blur the page live, so every surface gets [immersiveFlatGlass]:
 * the same tint, rim and shadow with an opaque body, because sharp text showing through a plate
 * cannot be read under its labels.
 *
 * @param interactionSource the surface's own press source: it scales a little under the finger
 * and springs back, and the glass lens bulges (iOS 26). Null for a surface that is not tapped.
 * @param liquid false keeps the frost even while Liquid Glass is on (a surface that would cost
 * too much, or that must stay flat).
 * @param tint null takes the material's own body for each path.
 */
@Composable
internal fun Modifier.immersiveGlassSurface(
    shape: Shape,
    state: HazeState? = LocalImmersiveHaze.current,
    liquid: Boolean = true,
    interactionSource: androidx.compose.foundation.interaction.InteractionSource? = null,
    tint: Color? = null,
    /** A sheet, a menu or a dialog: thicker glass, more of its ground over what lies behind. */
    thick: Boolean = false,
    /** A floating control that is not a circle: drawn in Apple's material, as the circles are. */
    control: Boolean = false,
): Modifier {
    val page = LocalImmersiveBackdrop.current
    val press = rememberGlassPress(interactionSource)
    // Solid: no sample and no lens, the flat material (see [immersiveFlatGlass]).
    if (GlassDevice.solid) {
        val pressed = if (press == null) this else this.graphicsLayer {
            val s = 1f - 0.04f * press()
            scaleX = s
            scaleY = s
        }
        return pressed.immersiveFlatGlass(shape, tint ?: GlassTint)
    }
    if (liquid && page != null && state != null && state === LocalImmersiveHaze.current) {
        // Not clipped here: the glass clips itself, and its shadow falls outside the shape.
        val touch = rememberGlassTouch(interactionSource)
        return this.immersiveLiquidGlass(shape, page, tint = tint ?: GlassTint, press = press, touch = touch, thick = thick, control = control)
    }
    val pressed = if (press == null) this else this.graphicsLayer {
        val s = 1f - 0.04f * press()
        scaleX = s
        scaleY = s
    }
    if (state != null && LocalImmersiveFrostPage.current != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        return pressed
            .clip(shape)
            .then(if (tint == null) Modifier.immersiveFrost(state) else Modifier.immersiveFrost(state, tint))
            .border(1.dp, Immersive.GlassEdge, shape)
    }
    return pressed.immersiveFlatGlass(shape, tint ?: GlassTint)
}

/**
 * The rim of a surface with nothing to sample: light from above, as the Liquid Glass highlight
 * reads. On the light palette a light rim would vanish, so it is drawn as a soft dark one.
 */
private val FlatGlassRim: Brush get() = if (Immersive.light) Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.14f),
    0.55f to Color.Black.copy(alpha = 0.04f),
    1f to Color.Black.copy(alpha = 0.08f),
) else Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.26f),
    0.55f to Color.White.copy(alpha = 0.07f),
    1f to Color.White.copy(alpha = 0.14f),
)

/** The fallback's shadow, as far and as soft as the Liquid Glass one. */
private val FLAT_SHADOW = 18.dp

/**
 * The opaque body: the app's raised fill, the material's own tint laid over it at that tint's
 * weight, and opaque whatever the tint was. It is a known colour, so the text on it has a floor:
 * white is about 15:1 and
 * [Immersive.TextSecondary] about 7:1, both over the 4.5:1 body text needs. Opaque is the point;
 * this is the contrast floor, not a look.
 */
private fun solidBody(tint: Color): Color =
    lerp(glassGroundOf(Immersive.Raised, Immersive.light), tint.copy(alpha = 1f), tint.alpha).copy(alpha = 1f)

/** The body of an opaque surface; the rim and shadow come from the caller, as for the frost. */
internal fun Modifier.immersiveSolidPlate(tint: Color): Modifier = drawBehind {
    drawRect(solidBody(tint))
}

/**
 * The material with nothing to sample (Android 10/11, Solid, and any glass the app cannot blur): an
 * opaque body in the material's own tint, the specular rim and the soft shadow the Liquid Glass
 * casts. Opaque, so the platform shadow's cut-out can never show through as a lighter box.
 */
private fun Modifier.immersiveFlatGlass(shape: Shape, tint: Color): Modifier = this
    .shadow(FLAT_SHADOW, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
    .clip(shape)
    .immersiveSolidPlate(tint)
    .border(0.75.dp, FlatGlassRim, shape)
