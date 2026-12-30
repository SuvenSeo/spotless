/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.animation.core.LinearEasing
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
    initiallyHidden: Boolean = false,
) : NestedScrollConnection {
    private var fraction by mutableFloatStateOf(if (initiallyHidden) 1f else 0f)
    private var measuredHeight = 0
    private var settling: Job? = null
    private var destination = fraction

    // Save only a settled endpoint, never the animator, scroll scope or a half-hidden header.
    fun restoreHidden(): Boolean = if (settling?.isActive == true) destination == 1f else fraction >= .5f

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
        land(HomeBarTravel.settle(fraction, velocityY, decisiveVelocity), velocityY)
    }

    /** Reselect reveals at the same time as the list moves, not a pop at the very end. */
    fun showAtTop() = land(0f, 0f)

    private fun land(target: Float, velocityY: Float) {
        if (settling?.isActive == true && destination == target) return
        settling?.cancel()
        destination = target
        if (fraction == target) return
        val landing = HomeBarTravel.Landing(fraction, target, velocityY, measuredHeight)
        settling = scope.launch {
            animate(0f, 1f, animationSpec = tween(durationMillis = landing.millis,
                easing = LinearEasing)) { value, _ -> fraction = landing.at(value) }
            fraction = target
        }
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
