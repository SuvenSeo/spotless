/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

private const val MINI_TEXT_END = 0.18f

/**
 * Lead the height with the artwork's width: the moving sheet starts as a wide bar,
 * so a square thumbnail flying up its edge leaves a large empty plate. At both
 * endpoints the existing mini/full composition is exact. Only the crop changes.
 */
internal fun fullBleedDockWidth(fraction: Float): Float {
    val p = fraction.coerceIn(0f, 1f)
    return p + 0.90f * p * (1f - p)
}

/** Live only while the mini is attached. No bitmap, Activity or layout node survives the hand-off. */
internal class FluidMiniAnchor {
    var bar = Rect.Zero
    var cover = Rect.Zero
    var opening: MiniPull? = null
    var previewArtwork by mutableStateOf<GraphicsLayer?>(null)
    var previewModel by mutableStateOf("")
    var movingDock by mutableStateOf<FluidPlayerDock?>(null)

    // The mini records only its content changes and visibility edges, not the entire
    // flight. The moving full-size artwork still follows the continuous fraction.
    val artworkAway by derivedStateOf(structuralEqualityPolicy()) { movingDock?.hasMovingArtwork() == true }

    fun dockedTextAlpha(): Float = movingDock?.let { 1f - playerBlend(it.expansion(), 0f, MINI_TEXT_END) } ?: 1f

    /** Owned by the mini until UP/CANCEL, observed by the sheet only for this opening. */
    class MiniPull(distancePx: Float) {
        var distance by mutableFloatStateOf(distancePx)
        var velocity by mutableStateOf<Float?>(null)
    }

    companion object {
        var current: FluidMiniAnchor? = null
    }
}

private data class DockClip(val rect: Rect, val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}

internal val LocalFluidPlayerDock = staticCompositionLocalOf<FluidPlayerDock?> { null }

/** Freeze the *actual* bar and sleeve once. A moving bottom rail must not steer a finger-held player. */
internal class FluidPlayerDock(
    val continuousDock: Boolean = false,
    private val widthLeads: Boolean = false,
    private val fraction: () -> Float,
) {
    private var capsule by mutableStateOf(Rect.Zero)
    private var sleeve by mutableStateOf(Rect.Zero)
    var scrubLift by mutableStateOf<State<Float>?>(null)
    /** How far the sheet's edge has opened to the half stop's card (0 on the ordinary way up). */
    var halfFrame: () -> Float = { 0f }
    private var capturedMini by mutableStateOf<FluidMiniAnchor?>(null)

    fun beginHandoff() {
        capturedMini?.movingDock = this
    }

    fun endHandoff() {
        capturedMini?.let { if (it.movingDock === this) it.movingDock = null }
    }

    fun usingContinuity(): Boolean = !capsule.isEmpty && capturedMini?.previewArtwork?.isReleased == false
    fun hasMovingArtwork(): Boolean = usingContinuity() && expansion() > 0f
    fun backgroundOpacity(): Float = if (usingContinuity()) {
        // Let the recorded cover and existing page be the bridge; avoid putting an
        // opaque, mostly unoccupied color field on screen before the sleeve arrives.
        playerBlend(expansion(), 0f, if (widthLeads) 0.50f else 0.30f)
    } else 1f
    private fun artWidthProgress(progress: Float): Float {
        if (!widthLeads || sheetWidth <= 0) return progress
        // The sleeve must stay inside the translated sheet on both sides, including
        // when a folded rail leaves the mini narrower and shifted toward the edge.
        val left = capsule.left / sleeve.left.coerceAtLeast(1f)
        val right = (sheetWidth - capsule.right) / (sheetWidth - sleeve.right).coerceAtLeast(1f)
        val insetRatio = maxOf(left, right).coerceIn(0f, 1f)
        val limit = 1f - insetRatio * (1f - progress)
        return minOf(fullBleedDockWidth(progress), limit)
    }
    fun controlsOpacity(): Float = if (usingContinuity()) playerBlend(expansion(), 0.42f, 0.87f) else 1f

    /**
     * The large player travels, but the capsule starts with its transport already in view.
     * Let the real player controls ride into its visible lower area instead of making the
     * user wait for a mostly empty plate to fill the screen. Never move the settled layout.
     */
    fun transportLift(): Float {
        if (!widthLeads || !usingContinuity()) return 0f
        val t = expansion()
        return 0.60f * capsule.top * (1f - t) * playerBlend(t, 0.28f, 0.62f)
    }
    // A 40 dp thumbnail is already several times its original size by mid-flight.
    // Let the sharp layer take over sooner; the real mini remains underneath if
    // the full image is still decoding or unavailable.
    fun heroOpacity(model: String): Float =
        if (usingContinuity() && capturedMini?.previewModel == model) playerBlend(expansion(), 0.04f, 0.38f) else 1f

    fun ContentDrawScope.drawContinuityArtwork(model: String) {
        val owner = capturedMini ?: return
        if (owner.previewModel != model || !hasMovingArtwork() || size.minDimension <= 0f) return
        val frame = owner.previewArtwork ?: return
        val t = expansion()
        val displayed = Size(lerp(sleeve.width, size.width, artWidthProgress(t)), lerp(sleeve.height, size.height, t))
        drawMiniArtwork(frame, dockSleeveCrop(size, displayed).bounds)
    }

    // Keep the outgoing mini title clear of the moving art. Reuse the measured
    // overlay width, not another per-frame window lookup in the title layer.
    private var sheetWidth = 0
    fun outgoingTextShift(): Float {
        if (!usingContinuity()) return 0f
        val t = expansion()
        if (t <= 0f || t >= MINI_TEXT_END) return 0f
        val x = artWidthProgress(t)
        return if (sleeve.center.x > capsule.center.x) -sleeve.left * x
        else (sheetWidth - sleeve.right).coerceAtLeast(0f) * x
    }

    fun capture(rest: Float, height: Int, width: Int) {
        sheetWidth = width
        val anchor = FluidMiniAnchor.current
        val bar = anchor?.bar ?: Rect.Zero
        val art = anchor?.cover ?: Rect.Zero
        val valid = !bar.isEmpty && !art.isEmpty && kotlin.math.abs(rest - bar.top) < 1f &&
            bar.bottom <= height + 1f && bar.contains(art.center)
        capsule = if (valid) bar else Rect.Zero
        sleeve = if (valid) art else Rect.Zero
        val next = anchor?.takeIf { owner ->
            valid && continuousDock && owner.previewArtwork?.isReleased == false &&
                owner.previewArtwork?.size?.let { it.width > 0 && it.height > 0 } == true
        }
        if (capturedMini !== next) {
            endHandoff()
            capturedMini = next
        }
    }

    fun expansion(): Float = if (capsule.isEmpty) 1f else fraction().coerceIn(0f, 1f)

    /** The background grows from the glass capsule. It covers the mini instead of flying a copy over it. */
    fun clipSheet(layer: GraphicsLayerScope): Boolean = with(layer) {
        val bar = capsule
        if (bar.isEmpty || bar.right > size.width + 1f || bar.bottom > size.height + 1f) return@with false
        val t = expansion()
        val edge = 1f - t
        val half = halfFrame().coerceIn(0f, 1f)
        // Rounded like a sheet at the half stop, and square again by the time it is home.
        val halfRadius = 28.dp.toPx() * (edge / 0.12f).coerceAtMost(1f)
        if (usingContinuity()) {
            // Keep the actual cover opaque; the glass/cover material changes on a separate layer.
            clip = t < 1f
            if (clip) {
                val frame = dockedBounds(bar, Rect(0f, 0f, size.width, size.height), t)
                shape = DockClip(
                    Rect(lerp(frame.left, 0f, half), 0f, lerp(frame.right, size.width, half), lerp(frame.height, size.height, half)),
                    lerp(bar.height * 0.5f * edge, halfRadius, half),
                )
            }
            alpha = if (t > 0f) 1f else 0f
            return@with true
        }
        clip = t < 1f
        if (clip) {
            val frame = Rect(
                lerp(bar.left * edge, 0f, half), 0f,
                lerp(lerp(bar.right, size.width, t), size.width, half),
                lerp(lerp(bar.height, size.height, t), size.height, half),
            )
            shape = DockClip(frame, lerp(bar.height * 0.5f * (1f - t * t * t), halfRadius, half))
        }
        alpha = playerBlend(t, 0f, 0.10f)
        true
    }

    /** The title leaves the real mini, then appears under the same expanding sleeve. */
    fun placeCredits(layer: GraphicsLayerScope, left: Float, top: Float, inPanel: Boolean) = with(layer) {
        val t = expansion()
        translationY = 0f
        if (t < 1f) {
            val x = playerBlend(t, 0.05f, 0.65f)
            scaleX = lerp(0.72f, 1f, x)
            scaleY = scaleX
            if (usingContinuity() && !inPanel) {
                // The previous centre-to-centre path cut across the lower edge of
                // artwork, especially with larger text. Align both *edges* instead.
                val atEnd = sleeve.center.x > capsule.center.x
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (atEnd) 1f else 0f, 0f)
                val shift = if (atEnd) sleeve.right - left - size.width else sleeve.left - left
                translationX = shift * (1f - x)
                translationY = (sleeve.bottom - capsule.top - top) * (1f - t)
            } else {
                val y = if (usingContinuity()) t else maxOf(t, playerBlend(t, 0f, 0.90f))
                val titleX = if (sleeve.center.x <= capsule.center.x) sleeve.right + 10.dp.toPx() else capsule.left + 10.dp.toPx()
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                translationX = (titleX - left) * (1f - x)
                translationY = (capsule.height * 0.5f - top - size.height * 0.5f) * (1f - y)
            }
        }
        if (usingContinuity()) alpha = playerBlend(t, 0.09f, 0.34f)
        // Make room for the floating clock without moving the touch targets below it.
        if (!inPanel) translationY -= minOf(45.dp.toPx(), top) * (scrubLift?.value ?: 0f)
    }

    /**
     * Transform the existing Glide/Canvas surface. Uniform scale and a centred crop keep a square
     * mini sleeve square even when the expanded artwork is rectangular. No request or remeasure,
     * no second image racing the real one, and the same geometry for slide, drag and predictive back.
     */
    fun placeSleeve(layer: GraphicsLayerScope, left: Float, top: Float) = with(layer) {
        val p = expansion()
        val t = if (usingContinuity()) p else playerBlend(p, 0f, 0.90f)
        if (t >= 1f || size.minDimension <= 0f) return@with
        val art = sleeve
        val x = if (usingContinuity()) artWidthProgress(t) else t
        val w = lerp(art.width, size.width, x)
        val h = lerp(art.height, size.height, t)
        val crop = dockSleeveCrop(size, Size(w, h))
        val zoom = crop.scale
        scaleX = zoom
        scaleY = zoom
        translationX = (art.center.x - left - size.width * 0.5f) * (1f - x)
        translationY = (art.center.y - capsule.top - top - size.height * 0.5f) * (1f - t)
        shape = DockClip(crop.bounds, 8.dp.toPx() * (1f - t) / zoom)
        clip = true
    }
}

/** The untransformed sleeve position in sheet coordinates, including cutout padding. */
internal fun Modifier.dockSleeve(
    dock: FluidPlayerDock?,
    left: Density.() -> Float,
    top: Density.() -> Float,
): Modifier = if (dock == null) this else graphicsLayer {
    dock.placeSleeve(this, left(), top())
}

internal fun Modifier.dockCredits(
    dock: FluidPlayerDock?,
    left: Density.() -> Float,
    top: Density.() -> Float,
    inPanel: Boolean,
): Modifier = if (dock == null) this else graphicsLayer {
    dock.placeCredits(this, left(), top(), inPanel)
}
