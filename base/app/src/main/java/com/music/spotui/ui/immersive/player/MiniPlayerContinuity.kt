/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.util.lerp

/** The debug capture Activity alone enables this. It is never a settings or release option. */
internal val LocalMiniPlayerContinuityPreview = staticCompositionLocalOf { false }

internal fun Modifier.recordMiniArtwork(anchor: FluidMiniAnchor, layer: GraphicsLayer): Modifier =
    drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        if (anchor.previewOwner?.hasMovingArtwork() != true) drawLayer(layer)
    }

/** Physical, edge-to-edge interpolation: the cover is inside the sheet at both endpoints. */
internal fun dockedBounds(source: Rect, destination: Rect, fraction: Float): Rect {
    val p = fraction.coerceIn(0f, 1f)
    return Rect(
        lerp(source.left, destination.left, p),
        lerp(source.top, destination.top, p),
        lerp(source.right, destination.right, p),
        lerp(source.bottom, destination.bottom, p),
    )
}

/** The full player lays out once. Derive its uniform scale and crop in that layer's coordinates. */
internal data class DockSleeveCrop(val scale: Float, val bounds: Rect)

internal fun dockSleeveCrop(layout: Size, visible: Size): DockSleeveCrop {
    val scale = maxOf(visible.width / layout.width, visible.height / layout.height)
    val dx = (layout.width - visible.width / scale) * 0.5f
    val dy = (layout.height - visible.height / scale) * 0.5f
    return DockSleeveCrop(scale, Rect(dx, dy, layout.width - dx, layout.height - dy))
}

/** Replays the actual thumbnail pixels until the real high-resolution image draws on top. */
internal fun DrawScope.drawMiniArtwork(layer: GraphicsLayer, bounds: Rect) {
    if (layer.size.width <= 0 || layer.size.height <= 0 || bounds.isEmpty) return
    val zoom = maxOf(bounds.width / layer.size.width, bounds.height / layer.size.height)
    withTransform({
        translate(bounds.center.x - layer.size.width * zoom / 2f, bounds.center.y - layer.size.height * zoom / 2f)
        scale(zoom, zoom, Offset.Zero)
    }) { drawLayer(layer) }
}
