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
package com.music.spotui.ui.immersive.shell.backdrop.backdrops

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import com.music.spotui.ui.immersive.shell.backdrop.internal.recordLayer
import android.os.SystemClock
import androidx.compose.ui.layout.positionInWindow
import com.music.spotui.ui.immersive.shell.GlassHold
import kotlinx.coroutines.launch

/**
 * Records this content into [backdrop] for a glass to sample.
 *
 * @param drawToScreen false when the content is recorded only to be sampled — a wash that the page
 * draws again over it. The recording is otherwise unchanged and the pixels on screen are identical
 * (the copy is behind something opaque); it saves the full-screen blit of the recording every frame.
 * @param staticSource true for unchanging washes. Callers invalidate when their colour changes.
 * No timer or touch tracking is needed; first draw, size, position and sheet dismissal still refresh.
 */
fun Modifier.layerBackdrop(
    backdrop: LayerBackdrop,
    drawToScreen: Boolean = true,
    staticSource: Boolean = false,
): Modifier = this then LayerBackdropElement(backdrop, drawToScreen, staticSource)

private class LayerBackdropElement(
    val backdrop: LayerBackdrop,
    val drawToScreen: Boolean,
    val staticSource: Boolean,
) : ModifierNodeElement<LayerBackdropNode>() {

    override fun create(): LayerBackdropNode {
        return LayerBackdropNode(backdrop, drawToScreen, staticSource)
    }

    override fun update(node: LayerBackdropNode) {
        node.configure(backdrop, staticSource)
        node.drawToScreen = drawToScreen
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "layerBackdrop"
        properties["backdrop"] = backdrop
        properties["drawToScreen"] = drawToScreen
        properties["staticSource"] = staticSource
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LayerBackdropElement) return false

        if (backdrop != other.backdrop) return false
        if (drawToScreen != other.drawToScreen || staticSource != other.staticSource) return false

        return true
    }

    override fun hashCode(): Int {
        return (backdrop.hashCode() * 31 + drawToScreen.hashCode()) * 31 + staticSource.hashCode()
    }
}

private class LayerBackdropNode(
    var backdrop: LayerBackdrop,
    /** Whether the recording is also drawn to the screen (see [layerBackdrop]). */
    var drawToScreen: Boolean,
    private var staticSource: Boolean,
) : DrawModifierNode, GlobalPositionAwareModifierNode, androidx.compose.ui.node.CompositionLocalConsumerModifierNode,
    androidx.compose.ui.node.PointerInputModifierNode, Modifier.Node() {

    private val refresh = BackdropRefresh()
    private var previousSize = androidx.compose.ui.unit.IntSize.Zero
    private var previousPosition = androidx.compose.ui.geometry.Offset.Unspecified
    private var ticker: kotlinx.coroutines.Job? = null

    fun configure(next: LayerBackdrop, static: Boolean) {
        if (backdrop === next && staticSource == static) return
        ticker?.cancel()
        ticker = null
        staticSource = static
        if (backdrop !== next) {
            registeredIn?.retire(source)
            backdrop = next
            if (registeredIn != null) {
                registeredIn = next
                next.register(source)
                next.publish(source)
            }
        }
        if (registeredIn != null) start()
    }

    // Observe a touch without consuming it. Static washes never start a ticker.
    override fun onPointerEvent(
        pointerEvent: androidx.compose.ui.input.pointer.PointerEvent,
        pass: androidx.compose.ui.input.pointer.PointerEventPass,
        bounds: androidx.compose.ui.unit.IntSize,
    ) {
        if (staticSource || pass != androidx.compose.ui.input.pointer.PointerEventPass.Initial || GlassHold.held) return
        val now = SystemClock.uptimeMillis()
        if (pointerEvent.changes.any { it.pressed || it.previousPressed }) {
            refresh.touch(now)
            if (ticker?.isActive != true) wake()
        }
    }

    override fun onCancelPointerInput() = Unit

    override fun ContentDrawScope.draw() {
        // Vendored change: record once and composite, rather than upstream's
        // draw-then-record.
        //
        // Upstream draws the content to the screen and then draws all of it a
        // second time into the layer, which puts the entire app through the draw
        // pass twice on every frame the glass is switched on — and this node
        // wraps the whole page, so "the entire app" is what that is. Recording
        // first and then blitting the finished layer to the screen produces the
        // same pixels off one pass.
        //
        // The layer is the node's own size, so this does clip anything a child
        // paints outside its bounds. Nothing here does — the pages are lists
        // inside a full-screen container — but a child that grew a shadow past
        // the edge would lose it, which upstream would not.
        // A degenerate size would record an empty layer, and unlike upstream there
        // is no direct draw left to fall back on — the page would simply vanish.
        if (size.width < 1f || size.height < 1f) {
            drawContent()
            return
        }
        // One recording per source, read in the draw phase so every frame of a transition redraws it.
        val layer = source.layer
        if (layer == null || layer.isReleased) {
            if (layer != null) app.myspoti.host.android.Logbook.log("glass: backdrop source drawn after release, drawing the page directly")
            return drawContent()
        }
        recordLayer(this@LayerBackdropNode, layer) { backdrop.onDraw(this@draw) }
        if (drawToScreen) drawLayer(layer)
        // Actual recordings stay frame-driven. A held sheet freezes the
        // reader, with one fresh sample on dismissal even after a long hold.
        if (refresh.record(SystemClock.uptimeMillis(), GlassHold.held)) backdrop.signalChange()
    }

    private val source = LayerBackdrop.Source()
    private var registeredIn: LayerBackdrop? = null

    override fun onAttach() {
        registeredIn = backdrop
        source.layer = requireGraphicsContext().createGraphicsLayer()
        source.alpha = currentValueOf(LocalBackdropSourceAlpha)
        backdrop.register(source)
        backdrop.signalChange()
        start()
    }

    private fun start() {
        refresh.attach(SystemClock.uptimeMillis(), staticSource)
        if (!staticSource) wake()
    }

    // A child can update its own layer (late artwork, a nested row) without
    // forcing a parent draw. Poll for this case only, not on *every* frame
    // of the first 600 ms, or right after a real source change.
    private fun wake() {
        if (GlassHold.held || ticker?.isActive == true || staticSource) return
        ticker = coroutineScope.launch {
            while (!GlassHold.held && refresh.takePoll(SystemClock.uptimeMillis())) {
                // Always suspend before requesting another frame, including during arrival.
                kotlinx.coroutines.delay(refresh.delayMillis(SystemClock.uptimeMillis()))
                androidx.compose.runtime.withFrameNanos { }
                val now = SystemClock.uptimeMillis()
                if (refresh.poll(now, GlassHold.held)) registeredIn?.signalChange()
            }
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        if (staticSource) {
            val position = coordinates.positionInWindow()
            val unchanged = source.coordinates === coordinates &&
                previousPosition == position && previousSize == coordinates.size
            previousPosition = position
            previousSize = coordinates.size
            if (unchanged) return
        }
        source.coordinates = coordinates
        backdrop.publish(source)
    }

    override fun onDetach() {
        ticker?.cancel()
        ticker = null
        registeredIn?.retire(source)
        registeredIn = null
        source.coordinates = null
        source.layer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        source.layer = null
    }
}
