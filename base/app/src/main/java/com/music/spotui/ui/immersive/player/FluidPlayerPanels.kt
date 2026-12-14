/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.look.rememberReduceMotion

/**
 * Only drive the real header, never a second player. Back previews the sleeve without disposing
 * the panel, so cancellation keeps the same list, scroll position, selection and lyric clock.
 */
@Composable
internal fun rememberPlayerPanelCollapse(panel: Int, onClose: () -> Unit): State<Float> {
    val target = if (panel == 0) 0f else 1f
    if (!rememberFluidMotion()) {
        BackHandler(enabled = panel != 0, onBack = onClose)
        return animateFloatAsState(
            target, if (rememberReduceMotion()) snap() else spring(dampingRatio = 0.92f, stiffness = 385f),
            label = "playerCollapse",
        )
    }
    val motion = remember { Animatable(target) }
    var held by remember { mutableFloatStateOf(Float.NaN) }
    var release by remember { mutableIntStateOf(0) }
    val current by rememberUpdatedState(panel)
    val reveal = remember { derivedStateOf { if (held.isNaN()) motion.value else held } }
    LaunchedEffect(target, release) {
        if (!held.isNaN()) {
            motion.snapTo(held)
            held = Float.NaN
        }
        motion.animateTo(target, spring(dampingRatio = 1f, stiffness = 320f, visibilityThreshold = 0.001f))
    }
    PredictiveBackHandler(enabled = panel != 0) { progress ->
        val start = reveal.value
        val owner = current
        try {
            progress.collect { event ->
                if (current == owner) held = start * (1f - 0.84f * event.progress.coerceIn(0f, 1f))
            }
            if (current == owner) onClose()
        } finally {
            // On a cancelled gesture the target is unchanged. Resume from this frame, not from 1.
            if (!held.isNaN()) release++
        }
    }
    return reveal
}

/** Rise from the transport; move across only for a direct Lyrics ↔ Queue switch. */
@Composable
internal fun PlayerPanelTransition(
    targetState: Int,
    modifier: Modifier,
    label: String,
    content: @Composable (Int) -> Unit,
) {
    if (!rememberFluidMotion()) {
        Crossfade(
            targetState = targetState, modifier = modifier,
            animationSpec = ImmersiveMotion.panelFadeSpec(), label = label, content = content,
        )
        return
    }
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        label = label,
        transitionSpec = {
            val across = initialState != 0 && this.targetState != 0
            val direction = if (this.targetState > initialState) 1 else -1
            val enter = if (across) slideInHorizontally(tween(255)) { direction * it / 12 }
                else slideInVertically(tween(275)) { it / 12 }
            val exit = if (across) slideOutHorizontally(tween(200)) { -direction * it / 14 }
                else slideOutVertically(tween(175)) { it / 16 }
            (enter + fadeIn(tween(185))) togetherWith (exit + fadeOut(tween(140)))
        },
    ) { shown -> content(shown) }
}
