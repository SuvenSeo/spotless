/*
 * Vendored from Kyant0/backdrop v2.0.0 (io.github.kyant0:backdrop)
 * https://github.com/Kyant0/backdrop — Copyright 2025 Kyant0, Apache License 2.0
 *
 * Vendored so the library ships as source with this app (binary AARs compiled
 * against older Compose broke at runtime) and to add a backdrop resolution
 * scale for cheaper effect rendering. KMP expect/actual declarations were
 * merged into this single Android source set. Package renamed accordingly.
 * Myspoti copy taken from BitChord's vendored tree (github.com/kushagrasinghx/BitChord,
 * app/src/main/java/com/music/bitchord/ui/components/backdrop at edc1e6f), which adds
 * backdropScale and exportedBackdrop to drawBackdrop. Package renamed again for Myspoti.
 */
package com.music.spotui.ui.immersive.shell.backdrop.effects

import androidx.annotation.FloatRange
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.fastCoerceAtLeast
import androidx.compose.ui.util.fastCoerceAtMost
import com.music.spotui.ui.immersive.shell.ChromeGlassOptics
import com.music.spotui.ui.immersive.shell.backdrop.BackdropEffectScope
import com.music.spotui.ui.immersive.shell.backdrop.RuntimeShader
import com.music.spotui.ui.immersive.shell.backdrop.internal.MergedLiquidShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.RoundedRectLiquidShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.RoundedRectRefractionShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.RoundedRectRefractionWithDispersionShaderString
import com.music.spotui.ui.immersive.shell.backdrop.internal.RuntimeShaderEffect
import com.music.spotui.ui.immersive.shell.backdrop.internal.ScrollEdgeShaderString
import com.music.spotui.ui.immersive.shell.backdrop.isRuntimeShaderSupported

fun BackdropEffectScope.lens(
    @FloatRange(from = 0.0) refractionHeight: Float,
    @FloatRange(from = 0.0) refractionAmount: Float,
    depthEffect: Boolean = false,
    chromaticAberration: Boolean = false
) = roundedLens(refractionHeight, refractionAmount, depthEffect, chromaticAberration)

/**
 * Apple's material for a floating surface: [pale] from 0 (dark glass) to 1 (pale glass), the
 * [veil] of [ground] laid over it and the share of the page let back through ([clear]), both nil
 * at the default glass strength, and [unit] layer pixels to a dp.
 */
internal data class AppleGlass(
    val pale: Float,
    val ground: Color,
    val veil: Float,
    val clear: Float,
    val unit: Float,
)

private fun RuntimeShader.setAppleGlass(glass: AppleGlass) {
    setColorUniform("bodyTint", glass.ground)
    setFloatUniform("tone", glass.pale, 0f, 0f, 1f)
    setFloatUniform("mood", glass.veil, glass.clear)
    setFloatUniform("unit", glass.unit)
}

/**
 * Spotless's Liquid Glass lens over a rounded surface: a curved edge of [bezel] that reads the page
 * from up to [bend] further in, a middle magnified by [zoom] and the [optics] body lit from [light] (screen coordinates, towards the light).
 * [touch] (layer px) glows while [press] is above zero. Lengths are layer pixels.
 *
 * With [apple] set the surface is Apple's regular glass instead: the recording must already hold
 * the [glassMix], the bend follows the corner radius, and [bezel], [bend] and [zoom] are unused.
 */
internal fun BackdropEffectScope.liquidLens(
    bezel: Float,
    bend: Float,
    zoom: Float,
    optics: ChromeGlassOptics,
    light: Offset,
    lightStrength: Float,
    touch: Offset = Offset.Zero,
    press: Float = 0f,
    apple: AppleGlass? = null,
) {
    if (!isRuntimeShaderSupported()) return
    if (apple == null) {
        if (bezel <= 0f || bend <= 0f) return
        // The lens only reads inwards, so the blur's margin is not needed past the bezel.
        if (padding > 0f) padding = (padding - bezel).fastCoerceAtLeast(0f)
    }
    val radii = cornerRadii ?: throwUnsupportedSDFException()
    val shader = obtainRuntimeShader("Liquid", RoundedRectLiquidShaderString).apply {
        setFloatUniform("size", size.width, size.height)
        setFloatUniform("offset", -padding, -padding)
        setFloatUniform("cornerRadii", radii)
        setFloatUniform("bezel", bezel)
        setFloatUniform("bend", bend)
        setFloatUniform("zoom", zoom)
        if (apple != null) {
            setAppleGlass(apple)
        } else {
            setColorUniform("bodyTint", optics.tint.copy(alpha = optics.veil))
            setFloatUniform("tone", if (optics.light) 1f else 0f, optics.groundLuma, optics.lift, 0f)
            setFloatUniform("mood", 0f, 0f)
            setFloatUniform("unit", 1f)
        }
        setFloatUniform("light", light.x, light.y, lightStrength)
        setFloatUniform("touch", touch.x, touch.y, press.coerceIn(0f, 1f))
    }
    effect(RuntimeShaderEffect(shader, "content"))
}

/**
 * The Liquid Glass lens over up to three rounded shapes that flow into one ([boxes], centre and
 * half size in layer px, with their corner [radii]), joined by a smooth union of width [fuse].
 * The shader draws its own edge and soft shadow, since no outline follows a shape that flows.
 */
internal fun BackdropEffectScope.mergedLiquidLens(
    boxes: List<Rect>,
    radii: FloatArray,
    fuse: Float,
    bezel: Float,
    bend: Float,
    optics: ChromeGlassOptics,
    light: Offset,
    lightStrength: Float,
    shadowReach: Float,
    shadowStrength: Float,
    apple: AppleGlass? = null,
) {
    if (!isRuntimeShaderSupported()) return
    val shader = obtainRuntimeShader("MergedLiquid", MergedLiquidShaderString).apply {
        setFloatUniform("offset", -padding, -padding)
        repeat(3) { i ->
            val box = boxes.getOrElse(i) { Rect.Zero }
            setFloatUniform("box$i", box.center.x, box.center.y, box.width / 2f, box.height / 2f)
        }
        setFloatUniform("radii", radii[0], radii[1], radii[2])
        setFloatUniform("fuse", fuse)
        setFloatUniform("shadow", shadowReach, shadowStrength)
        setFloatUniform("bezel", bezel)
        setFloatUniform("bend", bend)
        if (apple != null) {
            setAppleGlass(apple)
        } else {
            setColorUniform("bodyTint", optics.tint.copy(alpha = optics.veil))
            setFloatUniform("tone", if (optics.light) 1f else 0f, optics.groundLuma, optics.lift, 0f)
            setFloatUniform("mood", 0f, 0f)
            setFloatUniform("unit", 1f)
        }
        setFloatUniform("light", light.x, light.y, lightStrength)
        setFloatUniform("touch", 0f, 0f, 0f)
    }
    effect(RuntimeShaderEffect(shader, "content"))
}

/** Fades the (already blurred) page into [ground] towards the top, and away at the bottom. */
internal fun BackdropEffectScope.scrollEdge(ground: Color) {
    if (!isRuntimeShaderSupported()) return
    val shader = obtainRuntimeShader("ScrollEdge", ScrollEdgeShaderString).apply {
        setFloatUniform("size", size.width, size.height)
        setFloatUniform("offset", -padding, -padding)
        setColorUniform("ground", ground)
    }
    effect(RuntimeShaderEffect(shader, "content"))
}

private fun BackdropEffectScope.roundedLens(
    refractionHeight: Float,
    refractionAmount: Float,
    depthEffect: Boolean,
    chromaticAberration: Boolean,
) {
    if (!isRuntimeShaderSupported()) return
    if (refractionHeight <= 0f || refractionAmount <= 0f) return

    if (padding > 0f) {
        padding = (padding - refractionHeight).fastCoerceAtLeast(0f)
    }

    val cornerRadii = cornerRadii
    val effect =
        if (cornerRadii != null) {
            val shader =
                if (!chromaticAberration) {
                    obtainRuntimeShader(
                        "Refraction",
                        RoundedRectRefractionShaderString
                    )
                } else {
                    obtainRuntimeShader(
                        "RefractionWithDispersion",
                        RoundedRectRefractionWithDispersionShaderString
                    )
                }
            shader.apply {
                setFloatUniform("size", size.width, size.height)
                setFloatUniform("offset", -padding, -padding)
                setFloatUniform("cornerRadii", cornerRadii)
                setFloatUniform("refractionHeight", refractionHeight)
                setFloatUniform("refractionAmount", -refractionAmount)
                setFloatUniform("depthEffect", if (depthEffect) 1f else 0f)
                if (chromaticAberration) {
                    setFloatUniform("chromaticAberration", 1f)
                }
            }
            RuntimeShaderEffect(shader, "content")
        } else {
            throwUnsupportedSDFException()
        }
    effect(effect)
}

// Vendored change: support for io.github.kyant0:shapes' RoundedRectangularShape was
// dropped so the vendored sources have no external dependency; this app only passes
// CornerBasedShape here.
private val BackdropEffectScope.cornerRadii: FloatArray?
    get() = when (val shape = shape) {
        is AbsoluteRoundedCornerShape -> {
            val size = size
            val maxRadius = size.minDimension / 2f
            // Vendored fix: the shape is measured against the surface, the effect runs on the
            // scaled-down layer; a radius in dp must follow the scale (a percent one already does).
            val full = size / contentScale
            val k = contentScale
            val topLeft = shape.topStart.toPx(full, this) * k
            val topRight = shape.topEnd.toPx(full, this) * k
            val bottomRight = shape.bottomEnd.toPx(full, this) * k
            val bottomLeft = shape.bottomStart.toPx(full, this) * k
            floatArrayOf(
                topLeft.fastCoerceAtMost(maxRadius),
                topRight.fastCoerceAtMost(maxRadius),
                bottomRight.fastCoerceAtMost(maxRadius),
                bottomLeft.fastCoerceAtMost(maxRadius)
            )
        }

        is CornerBasedShape -> {
            val size = size
            val maxRadius = size.minDimension / 2f
            val isLtr = layoutDirection == LayoutDirection.Ltr
            // Vendored fix: see the absolute branch above.
            val full = size / contentScale
            val k = contentScale
            val topLeft =
                (if (isLtr) shape.topStart.toPx(full, this)
                else shape.topEnd.toPx(full, this)) * k
            val topRight =
                (if (isLtr) shape.topEnd.toPx(full, this)
                else shape.topStart.toPx(full, this)) * k
            val bottomRight =
                (if (isLtr) shape.bottomEnd.toPx(full, this)
                else shape.bottomStart.toPx(full, this)) * k
            val bottomLeft =
                (if (isLtr) shape.bottomStart.toPx(full, this)
                else shape.bottomEnd.toPx(full, this)) * k
            floatArrayOf(
                topLeft.fastCoerceAtMost(maxRadius),
                topRight.fastCoerceAtMost(maxRadius),
                bottomRight.fastCoerceAtMost(maxRadius),
                bottomLeft.fastCoerceAtMost(maxRadius)
            )
        }

        else -> null
    }

private fun throwUnsupportedSDFException(): Nothing {
    throw UnsupportedOperationException(
        "Only RoundedRectangularShape or CornerBasedShape is supported in lens effects."
    )
}
