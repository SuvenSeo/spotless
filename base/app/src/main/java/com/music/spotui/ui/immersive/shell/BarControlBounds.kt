/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp

/** Read the folding chrome's size at measurement, never during composition. Match
 * Modifier.size/width by honouring the parent's min and max, including split screens. */
internal fun Modifier.barControlSquare(size: State<Dp>, fraction: Float = 1f): Modifier =
    layout { measurable, constraints ->
        val px = (size.value * fraction).roundToPx()
        val child = measurable.measure(Constraints.fixed(
            constraints.constrainWidth(px), constraints.constrainHeight(px),
        ))
        layout(child.width, child.height) { child.place(0, 0) }
    }

internal fun Modifier.barControlWidth(size: State<Dp>, extra: Dp = 0.dp): Modifier =
    layout { measurable, constraints ->
        val px = constraints.constrainWidth((size.value + extra).roundToPx())
        val child = measurable.measure(constraints.copy(minWidth = px, maxWidth = px))
        layout(child.width, child.height) { child.place(0, 0) }
    }
