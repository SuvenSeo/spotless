package com.music.spotui.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.look.LocalLook
import com.music.spotui.ui.look.LocalReduceMotion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The press effects as Modifier.Node, in place of `composed {}`.
 *
 * Each `composed` modifier on a list row was a composition of its own: remembers, a LaunchedEffect
 * and a CompositionLocal read per row, set up again every time the row recomposed. These nodes are
 * allocated once per element and updated in place, and the shrink is created only when the row is
 * first pressed (clickable builds an [IndicationNodeFactory]'s node lazily).
 */

/**
 * The shrink under the finger as an indication: the node scales what the element draws to
 * [pressedScale] the frame a press lands and springs back with [release] when it ends. Pass it to
 * `clickable` / `combinedClickable` with a null interaction source.
 */
internal class PressScaleIndication(
    private val pressedScale: Float,
    private val release: () -> AnimationSpec<Float>,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        PressScaleNode(interactionSource, pressedScale, release)

    // Value equality on the scale only: a new lambda each recomposition must not rebuild the node.
    override fun equals(other: Any?): Boolean = other is PressScaleIndication && other.pressedScale == pressedScale
    override fun hashCode(): Int = pressedScale.hashCode()
}

/** The node behind [PressScaleIndication] and [pressScale]: no composition, one coroutine per pressed element. */
internal class PressScaleNode(
    private var source: InteractionSource,
    var pressedScale: Float,
    var release: () -> AnimationSpec<Float>,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var scale = Animatable(1f)

    override val shouldAutoInvalidate: Boolean get() = false

    private var listening: kotlinx.coroutines.Job? = null

    /** A keyboard or a switch is on this control: its outline is drawn (see [drawFocusRing]). */
    private var focused = false

    override fun onAttach() {
        // A recycled row must never inherit the old row's half-finished return spring.
        if (scale.value != 1f || scale.isRunning) scale = Animatable(1f)
        listen()
    }

    override fun onReset() {
        listening?.cancel()
        scale = Animatable(1f)
        focused = false
    }

    override fun onDetach() {
        listening = null
    }

    private fun listen() {
        listening?.cancel()
        // Undispatched: the press that made clickable create this node is emitted right after.
        listening = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Pointer and key presses can overlap. A late release must not spring the
            // control back underneath a newer touch, including after source replacement.
            val held = mutableSetOf<PressInteraction.Press>()
            val focus = mutableSetOf<FocusInteraction.Focus>()
            source.interactions.collect { interaction ->
                val pressed = held.isNotEmpty()
                when (interaction) {
                    is PressInteraction.Press -> held.add(interaction)
                    is PressInteraction.Release -> held.remove(interaction.press)
                    is PressInteraction.Cancel -> held.remove(interaction.press)
                    is FocusInteraction.Focus, is FocusInteraction.Unfocus -> {
                        if (interaction is FocusInteraction.Focus) focus.add(interaction)
                        else if (interaction is FocusInteraction.Unfocus) focus.remove(interaction.focus)
                        if (focused != focus.isNotEmpty()) {
                            focused = focus.isNotEmpty()
                            if (isAttached) invalidateDraw()
                        }
                        return@collect
                    }
                    else -> return@collect
                }
                val down = held.isNotEmpty()
                if (down == pressed || !isAttached) return@collect
                val reduced = currentValueOf(LocalReduceMotion) == true
                launch(start = CoroutineStart.UNDISPATCHED) {
                    when {
                        reduced -> scale.snapTo(1f)
                        down -> scale.snapTo(pressedScale)
                        else -> scale.animateTo(1f, release())
                    }
                }
            }
        }
    }

    fun updateSource(new: InteractionSource) {
        if (new == source) return
        source = new
        scale = Animatable(1f)
        focused = false
        if (isAttached) {
            listen()
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        // A draw-phase read: a frame of the spring redraws this element, never recomposes its row.
        val s = scale.value
        if (s == 1f || currentValueOf(LocalReduceMotion) == true) drawContent()
        else scale(s, s, pivot = center) { this@draw.drawContent() }
        if (focused && currentValueOf(LocalLook) == Look.IMMERSIVE) drawFocusRing()
    }
}

private data class PressScaleElement(
    val source: InteractionSource,
    val pressedScale: Float,
    val release: () -> AnimationSpec<Float>,
) : ModifierNodeElement<PressScaleNode>() {
    override fun create() = PressScaleNode(source, pressedScale, release)
    override fun update(node: PressScaleNode) {
        node.pressedScale = pressedScale
        node.release = release
        node.updateSource(source)
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
        properties["pressedScale"] = pressedScale
    }
    // The spring lambda is not part of identity: see PressScaleIndication.
    override fun equals(other: Any?) = other is PressScaleElement && other.source == source && other.pressedScale == pressedScale
    override fun hashCode() = 31 * source.hashCode() + pressedScale.hashCode()
}

/** The shrink for a control whose clickable takes [source] itself. */
internal fun Modifier.pressScaleNode(
    source: InteractionSource,
    pressedScale: Float,
    release: () -> AnimationSpec<Float>,
): Modifier = this then PressScaleElement(source, pressedScale, release)

/**
 * A pointer-input node whose callback can change without restarting the gesture under a finger.
 * The suspending pointer input is a delegate, so its events reach it without forwarding.
 */
private abstract class LatestCallbackPointerNode<T : Any>(var callback: T) : DelegatingNode() {
    init {
        delegate(SuspendingPointerInputModifierNode { gesture() })
    }
    abstract suspend fun androidx.compose.ui.input.pointer.PointerInputScope.gesture()
}

private class HintNode(onHint: () -> Unit) : LatestCallbackPointerNode<() -> Unit>(onHint) {
    override suspend fun androidx.compose.ui.input.pointer.PointerInputScope.gesture() {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop
            var moved = false
            withTimeoutOrNull(80) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if ((change.position - down.position).getDistance() > slop) { moved = true; break }
                    if (!change.pressed) break
                }
            }
            if (!moved) callback()
        }
    }
}

// Equality must include the callback. Compose skips update() for equal elements. A different
// action should update the existing node, not recreate or restart its pointer detector.
private data class HintElement(val onHint: () -> Unit) : ModifierNodeElement<HintNode>() {
    override fun create() = HintNode(onHint)
    override fun update(node: HintNode) { node.callback = onHint }
    override fun InspectorInfo.inspectableProperties() { name = "pressHint" }
}

/** [pressHint] as a node. */
internal fun Modifier.hintNode(onHint: () -> Unit): Modifier = this then HintElement(onHint)

private class SecondaryClickNode(action: () -> Unit) : LatestCallbackPointerNode<() -> Unit>(action) {
    override suspend fun androidx.compose.ui.input.pointer.PointerInputScope.gesture() {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                    e.changes.forEach { it.consume() }
                    callback()
                }
            }
        }
    }
}

private data class SecondaryClickElement(val action: () -> Unit) : ModifierNodeElement<SecondaryClickNode>() {
    override fun create() = SecondaryClickNode(action)
    override fun update(node: SecondaryClickNode) { node.callback = action }
    override fun InspectorInfo.inspectableProperties() { name = "secondaryClick" }
}

/** [secondaryClick] as a node. */
internal fun Modifier.secondaryClickNode(action: () -> Unit): Modifier = this then SecondaryClickElement(action)
