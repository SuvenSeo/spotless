package com.music.spotui.ui.feedback

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.myspoti.engine.R
import com.music.spotui.data.preferences.SolidSurfacesPref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.look.rememberReduceMotion
import kotlinx.coroutines.delay

/**
 * Where [Feedback]'s messages appear in the Immersive look: one glass card above the mini player
 * and the tab bar, sliding up from under them. A swipe down or its button's press sends it away.
 * Drawn by the app's root while the Immersive look is on.
 */
@Composable
fun ImmersiveFeedbackHost(modifier: Modifier = Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var counted = false
        fun count(on: Boolean) {
            if (on == counted) return
            counted = on
            Feedback.hosts += if (on) 1 else -1
            // Off screen, messages are toasts again; what waited for the card goes with it.
            if (!on && Feedback.hosts <= 0) Feedback.clear()
        }
        val observer = LifecycleEventObserver { _, _ -> count(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); count(false) }
    }

    val message = Feedback.current
    val fluid = rememberFluidMotion()
    val reduce = rememberReduceMotion()
    val accessibility = LocalAccessibilityManager.current
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        if (m.kind == Feedback.Kind.ERROR) haptic.performHapticFeedback(HapticFeedbackType.Reject)
        // Android's longer "Time to take action" also applies to the local Undo cards.
        val recommended = if (m.action != null) accessibility?.calculateRecommendedTimeoutMillis(
            m.showMs, containsText = true, containsControls = true,
        ) else null
        delay(maxOf(m.showMs, recommended ?: 0L))
        Feedback.done(m)
    }

    Box(
        modifier.fillMaxSize().navigationBarsPadding().padding(bottom = Immersive.BottomChrome, start = 12.dp, end = 12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedContent(
            targetState = message,
            contentAlignment = Alignment.BottomCenter,
            transitionSpec = {
                val motion = if (reduce) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else if (fluid) {
                    (slideInVertically(tween(235)) { it / 3 } + fadeIn(tween(165)))
                        .togetherWith(slideOutVertically(tween(160)) { it / 4 } + fadeOut(tween(125)))
                } else {
                    (slideInVertically(spring(dampingRatio = 0.82f, stiffness = 500f)) { it / 2 } + fadeIn())
                        .togetherWith(slideOutVertically { it / 2 } + fadeOut())
                }
                // Null has zero size. Don't shrink and clip the whole card while it slides.
                motion.using(null)
            },
            label = "feedback",
        ) { m ->
            if (m != null) Card(m)
        }
    }
}

@Composable
private fun Card(m: Feedback.Message) {
    val dismiss = stringResource(R.string.feedback_dismiss)
    val shape = RoundedCornerShape(22.dp)
    val active = m === Feedback.current
    // AnimatedContent retains a departing card for its exit. It is paint only: no
    // stale Undo/Retry target, swipe handler or second announcement for TalkBack.
    val interaction = if (!active) Modifier.clearAndSetSemantics {} else Modifier
        .pointerInput(m) {
            val threshold = 12.dp.toPx()
            var travel = 0f
            detectVerticalDragGestures(
                onDragStart = { travel = 0f },
            ) { change, drag ->
                // Count net travel beyond slop, not pixels in one sample. A gentle
                // 120 Hz swipe should work just as well as a fast flick at 60 Hz.
                travel += drag
                if (travel >= threshold) {
                    change.consume()
                    Feedback.done(m)
                }
            }
        }
        .semantics {
            liveRegion = if (m.kind == Feedback.Kind.ERROR) LiveRegionMode.Assertive else LiveRegionMode.Polite
            customActions = listOf(CustomAccessibilityAction(dismiss) { Feedback.done(m); true })
        }
    val plate = Modifier
        .widthIn(max = 520.dp)
        .fillMaxWidth()
        .background(if (SolidSurfacesPref.on) Immersive.Raised else Immersive.GlassFill, shape)
        .border(0.5.dp, Immersive.GlassEdge, shape)
        .then(interaction)
        .padding(start = 16.dp, end = if (m.action != null) 6.dp else 16.dp, top = 6.dp, bottom = 6.dp)
    val action = m.action
    if (action == null) {
        MessageBody(m, plate)
        return
    }

    // A long translated action at large type could consume the entire row, leaving
    // even the reason for the action invisible. Decide from the actual glyph width.
    val measurer = rememberTextMeasurer(cacheSize = 1)
    BoxWithConstraints(plate) {
        val width = measurer.measure(action.label, style = Immersive.BodyStrong, softWrap = false).size.width
        val dot = if (m.kind == Feedback.Kind.INFO) 0.dp else 18.dp
        val stack = with(LocalDensity.current) {
            width.toDp() + 24.dp + 10.dp + dot + 132.dp * fontScale > maxWidth
        }
        if (stack) {
            Column {
                MessageBody(m, Modifier.weight(1f, fill = false).padding(end = 10.dp), lines = 4)
                MessageAction(m, action, active, Modifier.align(Alignment.End))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MessageBody(m, Modifier.weight(1f))
                MessageAction(m, action, active)
            }
        }
    }
}

@Composable
private fun MessageBody(m: Feedback.Message, modifier: Modifier, lines: Int = 2) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (m.kind != Feedback.Kind.INFO) Box(
            Modifier.size(8.dp).background(if (m.kind == Feedback.Kind.ERROR) Immersive.Destructive else Immersive.Accent, CircleShape)
        )
        Text(
            m.text,
            style = Immersive.Subhead,
            color = Immersive.Text,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun MessageAction(m: Feedback.Message, action: Feedback.Action, active: Boolean, modifier: Modifier = Modifier) {
    Text(
        action.label,
        style = Immersive.BodyStrong,
        color = Immersive.AccentInk,
        modifier = modifier
            .then(if (active) Modifier.immersiveClickable(onClick = { Feedback.performAction(m) }) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}
