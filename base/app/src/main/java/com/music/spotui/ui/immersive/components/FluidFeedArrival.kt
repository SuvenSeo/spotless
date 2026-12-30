/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.look.rememberFluidMotion

/**
 * A single short lift for the first skeleton-to-feed replacement, alongside the existing keyed
 * row dissolves. No duplicated list, retained model, per-cover clock, or layout/scroll changes.
 * A cache hit, restored page, edition with its own arrival, or failed load stays in place.
 */
@Composable
internal fun fluidFeedArrival(loading: Boolean, ready: Boolean): Modifier {
    if (!rememberFluidMotion()) return Modifier
    var stage by remember { mutableStateOf(feedArrival(null, loading, ready)) }
    if (stage == FeedArrival.SETTLED) return Modifier
    val next = feedArrival(stage, loading, ready)
    if (next != FeedArrival.REVEAL) {
        if (next != stage) SideEffect { stage = next }
        return Modifier
    }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        try {
            progress.animateTo(1f, tween(320, easing = LinearOutSlowInEasing))
        } finally {
            stage = FeedArrival.SETTLED
        }
    }
    return Modifier.graphicsLayer {
        // Preserve the viewport’s full opacity throughout, including behind glass headers.
        translationY = 4.dp.toPx() * (1f - progress.value)
    }
}
