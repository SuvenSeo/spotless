/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.ui.immersive.Immersive

/** A visual readout only: never participates in measuring the slider, touch, or accessibility. */
@Composable
internal fun BoxScope.FluidSeekHint(owner: PlayerScrub, durationMs: Long, format: (Long) -> String) {
    val lift = animateFloatAsState(
        targetValue = if (owner.scrubbing) 1f else 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 950f),
        label = "seekLift",
    )
    val dock = LocalFluidPlayerDock.current
    androidx.compose.runtime.DisposableEffect(dock, lift) {
        dock?.scrubLift = lift
        onDispose { if (dock != null && dock.scrubLift === lift) dock.scrubLift = null }
    }
    val visible by remember(lift) { derivedStateOf { lift.value > 0f } }
    if (!visible) return
    val seconds by remember(owner, durationMs) {
        derivedStateOf { (durationMs * owner.value.coerceIn(0f, 1f)).toLong() / 1000L }
    }
    val knob = Immersive.OnArtwork
    Canvas(Modifier.matchParentSize()) {
        val strength = lift.value.coerceIn(0f, 1f)
        val tip = Offset(size.width * owner.value.coerceIn(0f, 1f), size.height / 2f)
        drawCircle(knob, (7f + 4f * strength).dp.toPx(), tip, alpha = strength)
    }
    Text(
        text = remember(seconds, format) { format(seconds * 1000L) },
        style = Immersive.BodyStrong.copy(fontSize = 15.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
        color = Color.White,
        maxLines = 1,
        modifier = Modifier.matchParentSize()
            .layout { measurable, bounds ->
                val label = measurable.measure(Constraints(maxWidth = bounds.maxWidth))
                layout(bounds.maxWidth, bounds.maxHeight) {
                    val x = scrubLabelLeft(owner.value, bounds.maxWidth, label.width)
                    label.place(x, bounds.maxHeight / 2 - label.height - 23.dp.roundToPx())
                }
            }
            .clearAndSetSemantics { testTag = "spotless_scrub_hint" }
            .graphicsLayer {
                alpha = lift.value
                translationY = 7.dp.toPx() * (1f - lift.value)
                scaleX = 0.90f + 0.10f * lift.value
                scaleY = scaleX
            }
            .background(Color(0xCA141418), CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
            .padding(horizontal = 13.dp, vertical = 6.dp),
    )
}
