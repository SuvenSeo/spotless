package com.music.spotui.ui.immersive.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.myspoti.engine.R
import com.music.spotui.data.Connection
import com.music.spotui.data.DataSaver
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.ui.components.safeTopPadding
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.feedback.TopNotice
import com.music.spotui.ui.feedback.topNoticeShown
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.screens.SpotlessHomeGreen
import com.music.spotui.ui.immersive.shell.ImmersiveHeaderContentHeight
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import kotlinx.coroutines.delay

/**
 * A slim capsule under the top bar while the phone is offline (or offline mode is on): says so
 * once, and that downloads still play. It takes no taps and goes when the network comes back.
 */
@Composable
fun OfflinePill(modifier: Modifier = Modifier) {
    if (rememberFluidMotion()) {
        // The normal feedback slot must stay free for errors and actions such as Undo.
        // Disposing this cue discards any pending recovery rather than replaying stale news.
        val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        if (lifecycle.isAtLeast(Lifecycle.State.RESUMED) && Feedback.current == null &&
            !PlayerSheet.covering.value && WindowInsets.ime.getBottom(LocalDensity.current) == 0
        ) {
            FluidConnectionPill(connectionCue(Connection.networkUp, DataSaver.offline, DataSaver.active), modifier)
        }
        return
    }
    val reduce = rememberReduceMotion()
    AnimatedVisibility(
        visible = topNoticeShown(TopNotice.OFFLINE, Connection.offline),
        enter = if (reduce) EnterTransition.None else fadeIn() + slideInVertically { -it / 2 },
        exit = if (reduce) ExitTransition.None else fadeOut() + slideOutVertically { -it / 2 },
        modifier = modifier,
    ) {
        Row(
            Modifier
                .safeTopPadding()
                .padding(top = ImmersiveHeaderContentHeight + 4.dp)
                .background(Immersive.Raised, CircleShape)
                .border(BorderStroke(0.5.dp, Immersive.GlassEdge), CircleShape)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = Immersive.TextSecondary, modifier = Modifier.size(14.dp))
            Text(stringResource(R.string.immersive_offline_pill), style = Immersive.Caption, color = Immersive.Text)
        }
    }
}

/**
 * A single, interruptible overlay. A brief hand-off between networks never gets past the entrance
 * delay. Only a fully displayed outage can resolve to “Network available”; that says nothing about
 * the availability of any particular provider, or whether a stream will play.
 */
@Composable
internal fun FluidConnectionPill(cue: ConnectionCue, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    var label by remember { mutableStateOf(ConnectionCue.NONE) }
    var previous by remember { mutableStateOf(ConnectionCue.NONE) }
    val visible by remember { derivedStateOf { progress.value > 0f } }
    LaunchedEffect(cue) {
        // The fading label can lag behind the actual network or policy. A transient
        // Offline mode/Data Saver change must not masquerade as a recovery.
        val returned = showNetworkReturn(previous, label == ConnectionCue.LOST && progress.value == 1f, cue)
        previous = cue
        if (cue != ConnectionCue.NONE && label == cue && progress.value > 0f) {
            // Reversing an exit: carry on from this frame, don't vanish, delay and enter again.
            progress.animateTo(1f, tween(180, easing = LinearOutSlowInEasing))
            return@LaunchedEffect
        }
        if (label == ConnectionCue.AVAILABLE) progress.snapTo(0f)
        else if (progress.value > 0f) progress.animateTo(0f, tween(150))
        label = if (returned) ConnectionCue.AVAILABLE else cue
        if (label == ConnectionCue.NONE) return@LaunchedEffect
        // Android may speed up motion to 0.2x. Debouncing a network hand-off and
        // leaving time to read are real-time waits, not part of either animation.
        if (!returned) delay(180)
        progress.animateTo(1f, tween(240, easing = LinearOutSlowInEasing))
        if (returned) {
            delay(1_050)
            progress.animateTo(0f, tween(230))
            label = ConnectionCue.NONE
        }
    }
    if (!visible || label == ConnectionCue.NONE) return
    val restored = label == ConnectionCue.AVAILABLE
    if (restored && cue != ConnectionCue.NONE) return
    val text = when (label) {
        ConnectionCue.NONE -> return
        ConnectionCue.LOST -> if (OfflineStore.tracks.isEmpty()) R.string.fluid_no_network else R.string.fluid_offline_saved
        ConnectionCue.OFFLINE_MODE -> R.string.offline_mode_title
        ConnectionCue.DATA_SAVER -> R.string.data_saver_title
        ConnectionCue.AVAILABLE -> R.string.fluid_network_returned
    }
    val shape = RoundedCornerShape(20.dp)
    val plate = if (restored) SpotlessHomeGreen.copy(alpha = .09f).compositeOver(Immersive.Raised) else Immersive.Raised
    Box(
        modifier.fillMaxSize().navigationBarsPadding().padding(bottom = Immersive.BottomChrome, start = 16.dp, end = 16.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            Modifier.widthIn(max = 420.dp)
                .graphicsLayer {
                    alpha = progress.value
                    translationY = (1f - progress.value) * 5.dp.toPx()
                }
                .background(plate, shape)
                .border(.5.dp, Immersive.GlassEdge, shape)
                .padding(horizontal = 15.dp, vertical = 9.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (restored) Icons.Rounded.CheckCircle else Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = if (restored) Immersive.inkOn(SpotlessHomeGreen, plate) else Immersive.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
            Text(stringResource(text), style = Immersive.Subhead, color = Immersive.Text)
        }
    }
}
