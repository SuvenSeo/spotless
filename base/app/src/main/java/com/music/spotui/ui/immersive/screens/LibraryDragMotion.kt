/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One motion owner for the entire list/grid, never an animator on every library entry. */
@Composable
internal fun rememberLibraryDragMotion(fluid: Boolean, level: String?): LibraryDragMotion? {
    if (!fluid || level == null) return null
    val scope = rememberCoroutineScope()
    return remember(scope, level) { LibraryDragMotion(scope) }
}

internal class LibraryDragMotion(private val scope: CoroutineScope) {
    private class Lift(val key: String) {
        val height = Animatable(0f)
        val remaining = Animatable(1f)
        var releasedAt by mutableStateOf(Offset.Zero)
    }

    private var active by mutableStateOf<Lift?>(null)
    private var animation: Job? = null

    fun hold(key: String) {
        animation?.cancel()
        val lift = Lift(key)
        active = lift
        animation = scope.launch {
            lift.height.animateTo(1f, tween(125, easing = LinearOutSlowInEasing))
        }
    }

    // The list owns slot placement. Return only the finger's residual offset and lift,
    // including on cancellation. Saving a new order and enabling Undo never wait for this.
    fun release(key: String, residual: Offset) {
        val lift = active?.takeIf { it.key == key } ?: return
        animation?.cancel()
        lift.releasedAt = residual
        animation = scope.launch {
            lift.remaining.animateTo(0f, tween(180, easing = LinearOutSlowInEasing))
            if (active === lift) active = null
        }
    }

    // Called only during layer updates. No composition or measurement for animation frames.
    fun apply(layer: GraphicsLayerScope, key: String, liveOffset: Offset?, scaleBy: Float) {
        val lift = active?.takeIf { it.key == key }
        val remaining = lift?.remaining?.value ?: 0f
        val offset = liveOffset ?: lift?.releasedAt?.times(remaining) ?: Offset.Zero
        layer.translationX = offset.x
        layer.translationY = offset.y
        layer.scaleX = 1f + scaleBy * (lift?.height?.value ?: 0f) * remaining
        layer.scaleY = layer.scaleX
    }
}
