/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** Live only while the mini is attached. No bitmap, Activity or layout node survives the hand-off. */
internal class FluidMiniAnchor {
    var bar = Rect.Zero
    var cover = Rect.Zero
    var opening: MiniPull? = null
    var previewOpacity by mutableStateOf<(() -> Float)?>(null)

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

// Preview variants are only selected by the debug capture Activity. Zero preserves the existing player.
internal val LocalMiniDockPreview = staticCompositionLocalOf { 0 }
internal val LocalFluidPlayerDock = staticCompositionLocalOf<FluidPlayerDock?> { null }

/** Freeze the *actual* bar and sleeve once. A moving bottom rail must not steer a finger-held player. */
internal class FluidPlayerDock(private val preview: Int = 0, private val fraction: () -> Float) {
    private var capsule by mutableStateOf(Rect.Zero)
    private var sleeve by mutableStateOf(Rect.Zero)
    var scrubLift by mutableStateOf<State<Float>?>(null)

    fun capture(rest: Float, height: Int) {
        val anchor = FluidMiniAnchor.current
        val bar = anchor?.bar ?: Rect.Zero
        val art = anchor?.cover ?: Rect.Zero
        val valid = !bar.isEmpty && !art.isEmpty && kotlin.math.abs(rest - bar.top) < 1f &&
            bar.bottom <= height + 1f && bar.contains(art.center)
        capsule = if (valid) bar else Rect.Zero
        sleeve = if (valid) art else Rect.Zero
    }

    fun hasAnchor(): Boolean = !capsule.isEmpty

    fun expansion(): Float = if (capsule.isEmpty) 1f else fraction().coerceIn(0f, 1f)

    /** The background grows from the glass capsule. It covers the mini instead of flying a copy over it. */
    fun clipSheet(layer: GraphicsLayerScope): Boolean = with(layer) {
        val bar = capsule
        if (bar.isEmpty || bar.right > size.width + 1f || bar.bottom > size.height + 1f) return@with false
        val t = expansion()
        val edge = 1f - t
        clip = t < 1f
        if (clip) {
            val frame = Rect(bar.left * edge, 0f, lerp(bar.right, size.width, t), lerp(bar.height, size.height, t))
            shape = DockClip(frame, bar.height * 0.5f * (1f - t * t * t))
        }
        alpha = playerBlend(t, 0f, if (preview == 1) 0.19f else if (preview == 2) 0.25f else 0.10f)
        true
    }

    /** Keep the real credits beside the docked sleeve, then move below it as it expands. */
    fun placeCredits(layer: GraphicsLayerScope, left: Float, top: Float, inPanel: Boolean) = with(layer) {
        val t = expansion()
        translationY = 0f
        if (t < 1f) {
            val x = playerBlend(t, 0.05f, 0.65f)
            val y = maxOf(t, playerBlend(t, 0f, 0.90f))
            val titleX = if (sleeve.center.x <= capsule.center.x) sleeve.right + 10.dp.toPx() else capsule.left + 10.dp.toPx()
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            translationX = (titleX - left) * (1f - x)
            translationY = (capsule.height * 0.5f - top - size.height * 0.5f) * (1f - y)
            scaleX = lerp(0.72f, 1f, x)
            scaleY = scaleX
        }
        // Make room for the floating clock without moving the touch targets below it.
        if (!inPanel) translationY -= minOf(45.dp.toPx(), top) * (scrubLift?.value ?: 0f)
    }

    /**
     * Transform the existing Glide/Canvas surface. Uniform scale and a centred crop keep a square
     * mini sleeve square even when the expanded artwork is rectangular. No request or remeasure,
     * no second image racing the real one, and the same geometry for slide, drag and predictive back.
     */
    fun placeSleeve(layer: GraphicsLayerScope, left: Float, top: Float) = with(layer) {
        val progress = expansion()
        val t = when (preview) {
            1 -> progress
            2 -> playerBlend(progress, 0.06f, 0.94f)
            else -> playerBlend(progress, 0f, 0.90f)
        }
        if (t >= 1f || size.minDimension <= 0f) return@with
        val art = sleeve
        val w = lerp(art.width, size.width, t)
        val h = lerp(art.height, size.height, t)
        val zoom = maxOf(w / size.width, h / size.height)
        scaleX = zoom
        scaleY = zoom
        translationX = (art.center.x - left - size.width * 0.5f) * (1f - t)
        translationY = if (preview == 0) {
            (art.center.y - capsule.top - top - size.height * 0.5f) * (1f - t)
        } else {
            // Calculate one cover trajectory in window coordinates, then subtract the
            // sheet's movement. No second vertical ease added by its parent layer.
            val sheetTop = capsule.top * (1f - progress)
            val destination = top + size.height * 0.5f
            val center = lerp(art.center.y, destination, t).coerceAtLeast(sheetTop + h * 0.5f)
            center - sheetTop - destination
        }
        val dx = (size.width - w / zoom) * 0.5f
        val dy = (size.height - h / zoom) * 0.5f
        shape = DockClip(Rect(dx, dy, size.width - dx, size.height - dy), 8.dp.toPx() * (1f - t) / zoom)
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
