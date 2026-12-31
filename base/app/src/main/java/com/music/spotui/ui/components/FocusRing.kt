/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import com.music.spotui.data.preferences.Look
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.LocalLook

/**
 * The outline of the control a keyboard, a D-pad or a switch is on. Two strokes, the ink over the
 * page colour, so it shows on a cover, on the accent and on the page alike. Drawn inside the bounds,
 * where a clip cannot cut it: round on a disc or a pill, a gentle corner on a row or a card.
 */
internal fun DrawScope.drawFocusRing() {
    val wide = 4.dp.toPx()
    val thin = 2.dp.toPx()
    val side = size.minDimension
    if (side <= wide * 2) return
    val pill = side <= 60.dp.toPx() && size.width <= side * 4f
    val radius = if (pill) side / 2f else 12.dp.toPx().coerceAtMost(side / 2f)
    fun ring(width: Float, color: androidx.compose.ui.graphics.Color) {
        val inset = wide / 2f
        drawRoundRect(
            color = color,
            topLeft = Offset(inset, inset),
            size = Size(size.width - inset * 2, size.height - inset * 2),
            cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
            style = Stroke(width),
        )
    }
    ring(wide, Immersive.Page)
    ring(thin, Immersive.Text)
}

/** For a control with its own press feedback: nothing on a press, the outline on focus. */
internal val FocusOnlyIndication = PressScaleIndication(1f) { androidx.compose.animation.core.snap() }

/** Draws [drawFocusRing] over its element while [focused]; the Classic look keeps its own drawing. */
internal class FocusRingNode : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    var focused = false
        set(value) {
            if (field == value) return
            field = value
            if (isAttached) invalidateDraw()
        }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (focused && currentValueOf(LocalLook) == Look.IMMERSIVE) drawFocusRing()
    }
}
