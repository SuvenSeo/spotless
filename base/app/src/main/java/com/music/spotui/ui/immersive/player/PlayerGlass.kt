/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.GlassDevice
import com.music.spotui.ui.immersive.shell.GlassLight
import com.music.spotui.ui.immersive.shell.backdrop.highlight.Highlight
import com.music.spotui.ui.immersive.shell.backdrop.highlight.HighlightElement
import com.music.spotui.ui.immersive.shell.backdrop.internal.ShapeProvider
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.ui.immersive.shell.rememberGlassPress
import com.music.spotui.ui.immersive.shell.rememberGlassRim
import com.music.spotui.ui.look.rememberReduceMotion

/*
 * Glass for the player's own controls. They sit inside the recording the glass would sample, so
 * nothing here refracts: a film of the cover's tint, a curve of light over it, the moving rim, and a
 * swell under the finger.
 */

/** How much a round glass control grows while it is pressed. */
private const val GLASS_SWELL = 0.08f

/** A glass control swelling under the finger; [press] is null under "reduce motion". */
internal fun Modifier.glassSwell(press: (() -> Float)?): Modifier =
    if (press == null) this else graphicsLayer {
        val scale = 1f + GLASS_SWELL * press()
        scaleX = scale
        scaleY = scale
    }

/**
 * The curve of a glass control: light caught along its top and a little thrown back at its foot. Clear
 * across the middle, where the glyph is, so it costs the glyph no contrast.
 */
internal fun DrawScope.drawControlSheen(strength: Float = 1f) {
    if (strength <= 0f) return
    drawRect(if (Immersive.light) SheenLight else SheenDark, alpha = strength.coerceAtMost(1f))
}

private val SheenDark = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.16f),
    0.42f to Color.Transparent,
    0.72f to Color.Transparent,
    1f to Color.White.copy(alpha = 0.06f),
)

private val SheenLight = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.34f),
    0.42f to Color.Transparent,
    0.78f to Color.Transparent,
    1f to Color.Black.copy(alpha = 0.04f),
)

/** The moving rim of light, only as far as [share] (0..1, read while drawing) calls for it. */
@Composable
internal fun Modifier.glassRimShare(shape: Shape, share: () -> Float): Modifier {
    if (GlassDevice.solid) return this
    val rim = rememberGlassRim(Immersive.light)
    val outline = remember(shape) { ShapeProvider { shape } }
    val shown = remember(rim, share) {
        val block: () -> Highlight? = {
            val amount = share().coerceIn(0f, 1f)
            if (amount < 0.02f) null else rim()?.let { it.copy(alpha = it.alpha * amount) }
        }
        block
    }
    return this then HighlightElement(outline, shown)
}

/** A toggle's light, 0 off to 1 on, in the look's short fade; a cut under "reduce motion". */
@Composable
internal fun rememberLit(on: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (on) 1f else 0f,
    animationSpec = if (rememberReduceMotion()) snap() else tween(ImmersiveMotion.FADE_MS),
    label = "glassLit",
)

/** How much of the cover's tint the body of a round toggle carries, off and on. */
private const val TOGGLE_FILM = 0.11f
private const val TOGGLE_LIT = 0.17f

/**
 * A round toggle at the player's foot (lyrics, output, queue) as a disc of glass: a thin film of the
 * cover's tint that fills as [lit] comes up, and swells under the finger on [source].
 */
@Composable
internal fun Modifier.glassToggleDisc(source: InteractionSource, lit: State<Float>): Modifier {
    val tint = LocalPlayerTint.current
    return this.glassSwell(rememberGlassPress(source))
        .glassRim(CircleShape)
        .clip(CircleShape)
        .drawBehind {
            drawRect(tint.value.copy(alpha = TOGGLE_FILM + TOGGLE_LIT * lit.value.coerceIn(0f, 1f)))
            drawControlSheen()
        }
}

/**
 * The disc of glass that comes up behind a bare transport glyph while it is pressed and melts away
 * after it. Nothing is drawn at rest.
 */
@Composable
internal fun Modifier.glassTouchDisc(press: (() -> Float)?): Modifier {
    if (press == null) return this
    val ink = Immersive.OnArtwork
    return glassRimShare(CircleShape, press).drawBehind {
        val amount = press().coerceIn(0f, 1f)
        if (amount > 0f) drawCircle(ink, alpha = 0.16f * amount)
    }
}

private val LENS_WIDTH = 40.dp
private val LENS_HEIGHT = 26.dp

/** How much larger the track is seen through the lens than beside it. */
private const val LENS_ZOOM = 1.55f

/**
 * The thumb of a player slider: nothing at rest, a lens of glass over the bar while it is held, with
 * the bar magnified inside it and the light on its rim. Drawn only: it lies over the slider, takes no
 * touch and no room. [value] is read while drawing, so a drag recomposes nothing.
 */
@Composable
internal fun BoxScope.GlassSliderLens(
    held: Boolean,
    value: () -> Float,
    trackHeight: Dp,
    ink: Color,
    modifier: Modifier = Modifier,
) {
    val lift = animateFloatAsState(
        targetValue = if (held) 1f else 0f,
        animationSpec = if (rememberReduceMotion()) snap() else ImmersiveMotion.glassSpring(),
        label = "sliderLens",
    )
    val light = Immersive.light
    val capsule = remember { Path() }
    Canvas(modifier.matchParentSize()) {
        val grown = lift.value
        if (grown <= 0.01f || size.width <= 0f) return@Canvas
        val at = value().let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0f }
        val track = trackHeight.toPx()
        val width = lerp(track, LENS_WIDTH.toPx(), grown)
        val height = lerp(track, LENS_HEIGHT.toPx(), grown)
        val tip = at * size.width
        // The lens stays over the bar at either end; the point it is holding moves on inside it.
        val reach = (width / 2f).coerceAtMost(size.width / 2f)
        val center = Offset(tip.coerceIn(reach, size.width - reach), size.height / 2f)
        drawSliderLens(capsule, center, Size(width, height), tip, track * LENS_ZOOM, grown.coerceIn(0f, 1f), ink, light)
    }
}

private fun DrawScope.drawSliderLens(
    capsule: Path, center: Offset, lens: Size, tip: Float, track: Float, strength: Float, ink: Color, light: Boolean,
) {
    val topLeft = Offset(center.x - lens.width / 2f, center.y - lens.height / 2f)
    val round = CornerRadius(lens.height / 2f)
    // Two soft steps of shadow: the lens floats a little off the bar.
    val drop = 1.5.dp.toPx()
    for (step in 2 downTo 1) {
        val spread = step * 1.5.dp.toPx()
        drawRoundRect(
            Color.Black, Offset(topLeft.x - spread, topLeft.y - spread + drop),
            Size(lens.width + spread * 2f, lens.height + spread * 2f),
            CornerRadius(lens.height / 2f + spread), alpha = 0.07f * strength,
        )
    }
    capsule.rewind()
    capsule.addRoundRect(RoundRect(Rect(topLeft, lens), round))
    clipPath(capsule) {
        drawRect(Color.White, topLeft, lens, alpha = (if (light) 0.58f else 0.20f) * strength)
        // The bar as the lens bends it: thicker, and its played end where the finger is.
        val from = topLeft.x - lens.height
        val until = topLeft.x + lens.width + lens.height
        val y = center.y - track / 2f
        drawRect(ink, Offset(from, y), Size(until - from, track), alpha = 0.22f * strength)
        if (tip > from) drawRoundRect(
            ink, Offset(from, y), Size(tip - from, track), CornerRadius(track / 2f), alpha = 0.92f * strength,
        )
        drawRect(
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (light) 0.70f else 0.42f),
                0.45f to Color.Transparent,
                0.80f to Color.Transparent,
                1f to Color.White.copy(alpha = 0.20f),
                startY = topLeft.y, endY = topLeft.y + lens.height,
            ),
            topLeft, lens, alpha = strength,
        )
    }
    // The rim is brightest towards the light and answers on the far side.
    val to = GlassLight.toLight
    val arm = Offset(to.x * lens.width / 2f, to.y * lens.height / 2f)
    val stroke = 1.dp.toPx()
    drawRoundRect(
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.95f),
            0.45f to (if (light) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.16f)),
            1f to Color.White.copy(alpha = 0.60f),
            start = center + arm, end = center - arm,
        ),
        Offset(topLeft.x + stroke / 2f, topLeft.y + stroke / 2f),
        Size(lens.width - stroke, lens.height - stroke),
        CornerRadius((lens.height - stroke) / 2f), style = Stroke(stroke), alpha = strength,
    )
}
