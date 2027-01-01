/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.GlassDevice
import com.music.spotui.ui.immersive.shell.GlassLight
import com.music.spotui.ui.look.rememberReduceMotion
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.launch

private val SWITCH_WIDTH = 60.dp
private val SWITCH_HEIGHT = 30.dp
private val THUMB_WIDTH = 37.dp
private val THUMB_INSET = 2.dp
private val LIFTED_WIDTH = 48.dp
private val LIFTED_HEIGHT = 36.dp

/**
 * A switch as iOS 26 draws it: a wide capsule thumb that, while it is held or travelling, swells past
 * the track into a drop of clear glass, stretches with its own speed, and settles solid again.
 *
 * With [onCheckedChange] null the row around it owns the tap and the semantics; pass the row's
 * [interactionSource] so the thumb answers a finger anywhere on the row.
 */
@Composable
internal fun ImmersiveGlassSwitch(
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
    onDrag: ((Boolean) -> Unit)? = onCheckedChange,
    /** The track's colour while on, read as it is painted; the accent when null. */
    onColor: (() -> Color)? = null,
) {
    val reduce = rememberReduceMotion()
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val position = remember { Animatable(if (checked) 1f else 0f) }
    val travel = remember { Animatable(0f) }
    var dragged by remember { mutableStateOf(false) }
    var dragAt by remember { mutableFloatStateOf(0f) }
    val change by rememberUpdatedState(onDrag)
    val now by rememberUpdatedState(checked)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    // The thumb's travel in px: a drag of half of it flips the switch.
    val runPx = with(LocalDensity.current) { (SWITCH_WIDTH - THUMB_WIDTH - THUMB_INSET * 2).toPx() }

    LaunchedEffect(checked, reduce) {
        val target = if (checked) 1f else 0f
        if (reduce) {
            position.snapTo(target)
            travel.snapTo(0f)
        } else if (position.value != target) {
            launch {
                travel.animateTo(1f, ImmersiveMotion.pressSpring())
                travel.animateTo(0f, ImmersiveMotion.releaseSpring())
            }
            position.animateTo(target, ImmersiveMotion.spring(response = 0.34f, damping = 0.72f))
        }
    }
    val press = animateFloatAsState(
        targetValue = if ((pressed || dragged) && enabled) 1f else 0f,
        animationSpec = if (reduce) snap() else ImmersiveMotion.glassSpring(),
        label = "switchPress",
    )
    val accent = Immersive.Accent
    val off = if (enabled) Immersive.SwitchTrack else Immersive.SwitchTrackOff
    val light = Immersive.light
    val toggle = if (onCheckedChange == null) Modifier else Modifier
        .minimumInteractiveComponentSize()
        .toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            interactionSource = source,
            indication = null,
            onValueChange = onCheckedChange,
        )
    val drag = rememberDraggableState { delta ->
        dragAt = (dragAt + delta).coerceIn(0f, runPx)
    }
    Canvas(
        modifier
            .then(toggle)
            .size(SWITCH_WIDTH, SWITCH_HEIGHT)
            .draggable(
                state = drag,
                orientation = Orientation.Horizontal,
                enabled = enabled && onDrag != null,
                reverseDirection = rtl,
                onDragStarted = {
                    dragged = true
                    // The finger's travel from the off end, so the thumb stays under it.
                    dragAt = if (now) runPx else 0f
                },
                onDragStopped = {
                    val released = dragAt / runPx
                    val wanted = released > 0.5f
                    scope.launch {
                        position.snapTo(released)
                        dragged = false
                        position.animateTo(if (wanted) 1f else 0f, ImmersiveMotion.spring(response = 0.34f, damping = 0.72f))
                    }
                    if (wanted != now) change?.invoke(wanted)
                },
            ),
    ) {
        val at = if (dragged) dragAt / runPx else position.value.coerceIn(-0.08f, 1.08f)
        val lift = if (GlassDevice.solid || reduce) 0f else max(press.value, travel.value).coerceIn(0f, 1.15f)
        val mix = at.coerceIn(0f, 1f)
        val fill = lerp(off, onColor?.invoke() ?: accent, mix)
        val trackRound = CornerRadius(size.height / 2f)
        drawRoundRect(if (enabled) fill else fill.copy(alpha = fill.alpha * 0.4f), cornerRadius = trackRound)

        val inset = THUMB_INSET.toPx()
        val restWidth = THUMB_WIDTH.toPx()
        val restHeight = size.height - inset * 2f
        val run = size.width - restWidth - inset * 2f
        // Fast travel pulls the drop long and thin; it rounds again as it stops.
        val stretch = if (reduce) 0f else (abs(position.velocity) * 0.018f).coerceAtMost(0.2f)
        val width = lerp(restWidth, LIFTED_WIDTH.toPx(), lift) * (1f + stretch)
        val height = lerp(restHeight, LIFTED_HEIGHT.toPx(), lift) * (1f - stretch * 0.4f)
        var x = inset + restWidth / 2f + run * at
        if (rtl) x = size.width - x
        drawThumb(Offset(x, size.height / 2f), Size(width, height), lift.coerceIn(0f, 1f), light)
    }
}

/** The thumb: solid white at rest, clear glass with a lit rim as it lifts. */
private fun DrawScope.drawThumb(center: Offset, thumb: Size, lift: Float, light: Boolean) {
    val topLeft = Offset(center.x - thumb.width / 2f, center.y - thumb.height / 2f)
    val round = CornerRadius(thumb.height / 2f)
    val drop = 1.5.dp.toPx()
    for (step in 2 downTo 1) {
        val spread = step * 1.dp.toPx()
        drawRoundRect(
            Color.Black, Offset(topLeft.x - spread, topLeft.y - spread + drop),
            Size(thumb.width + spread * 2f, thumb.height + spread * 2f),
            CornerRadius(thumb.height / 2f + spread), alpha = lerp(0.06f, 0.09f, lift),
        )
    }
    drawRoundRect(Color.White, topLeft, thumb, round, alpha = lerp(1f, if (light) 0.22f else 0.14f, lift))
    if (lift > 0.01f) {
        // Light pooled along the top and foot of the drop, and a rim brightest towards the light.
        drawRoundRect(
            Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.55f),
                0.38f to Color.Transparent,
                0.75f to Color.Transparent,
                1f to Color.White.copy(alpha = 0.28f),
                startY = topLeft.y, endY = topLeft.y + thumb.height,
            ),
            topLeft, thumb, round, alpha = lift,
        )
        val to = GlassLight.toLight
        val arm = Offset(to.x * thumb.width / 2f, to.y * thumb.height / 2f)
        val stroke = 1.dp.toPx()
        drawRoundRect(
            Brush.linearGradient(
                0f to Color.White,
                0.5f to Color.White.copy(alpha = 0.25f),
                1f to Color.White.copy(alpha = 0.7f),
                start = center + arm, end = center - arm,
            ),
            Offset(topLeft.x + stroke / 2f, topLeft.y + stroke / 2f),
            Size(thumb.width - stroke, thumb.height - stroke),
            CornerRadius((thumb.height - stroke) / 2f), style = Stroke(stroke), alpha = lift,
        )
    }
}
