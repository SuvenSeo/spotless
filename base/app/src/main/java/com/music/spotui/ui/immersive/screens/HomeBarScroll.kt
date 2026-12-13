/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Observes Home's own scrolling without consuming scroll, flings, or horizontal shelf gestures. */
internal class HomeBarScroll(
    private val scope: CoroutineScope,
    private val decisiveVelocity: Float,
) : NestedScrollConnection {
    private var fraction by mutableFloatStateOf(0f)
    private var measuredHeight = 0
    private var settling: Job? = null

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput) {
            val x = consumed.x + available.x
            val y = consumed.y + available.y
            if (y != 0f && abs(y) > abs(x)) {
                settling?.cancel()
                fraction = HomeBarTravel.drag(fraction, consumed.y, available.y, x, measuredHeight)
            }
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (abs(available.y) >= abs(available.x)) finishDrag(available.y)
        return Velocity.Zero
    }

    fun finishDrag(velocityY: Float = 0f) {
        if (settling?.isActive == true) return
        val start = fraction
        val target = HomeBarTravel.settle(start, velocityY, decisiveVelocity)
        if (start == target) return
        settling = scope.launch {
            animate(start, target, animationSpec = tween(durationMillis = if (target == 0f) 245 else 205,
                easing = FastOutSlowInEasing)) { value, _ -> fraction = value }
        }
    }

    fun showAtTop() {
        settling?.cancel()
        fraction = 0f
    }

    fun cancel() { settling?.cancel() }

    // Move the actual hit area with the pixels, not just the drawing. No feed padding changes:
    // shelves, scroll position, and the independently managed bottom chrome stay as they were.
    fun headerModifier(): Modifier = Modifier.onSizeChanged { measuredHeight = it.height }
        .offset {
            IntOffset(0, -(fraction * (measuredHeight + 2)).roundToInt())
        }
        .graphicsLayer {
            transformOrigin = TransformOrigin(.5f, 0f)
            scaleY = 1f - .07f * fraction
            alpha = HomeBarTravel.opacity(fraction)
        }
}
