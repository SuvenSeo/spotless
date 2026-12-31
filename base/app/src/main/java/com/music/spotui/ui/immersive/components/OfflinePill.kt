package com.music.spotui.ui.immersive.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.MutableState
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
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.screens.HomeAccent
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import kotlinx.coroutines.delay

/** How long the capsule stays before the quiet [OfflineMark] by the page's title takes over. */
private const val CUE_HOLD_MS = 4_500L

/**
 * Says once that the phone went offline (or offline mode, or the data saver, came on) and that
 * downloads still play: a capsule over the bottom bar, clear of every title and filter, for a few
 * seconds. After that [OfflineMark] by the page's title says so for as long as it lasts.
 */
@Composable
fun OfflinePill(modifier: Modifier = Modifier) {
    val cue = connectionCue(Connection.networkUp, DataSaver.offline, DataSaver.active)
    // Kept outside the gate below: a message or the player coming and going must not say it again.
    val told = remember { mutableStateOf(ConnectionCue.NONE) }
    LaunchedEffect(cue) { if (cue == ConnectionCue.NONE) told.value = ConnectionCue.NONE }
    // The normal feedback slot must stay free for errors and actions such as Undo.
    // Disposing this cue discards any pending recovery rather than replaying stale news.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (lifecycle.isAtLeast(Lifecycle.State.RESUMED) && Feedback.current == null &&
        !PlayerSheet.covering.value && WindowInsets.ime.getBottom(LocalDensity.current) == 0
    ) {
        FluidConnectionPill(cue, modifier, told)
    }
}

/** A small cloud beside a page's title while nothing can be streamed. Takes no space online. */
@Composable
fun OfflineMark(modifier: Modifier = Modifier) {
    if (!Connection.offline) return
    Icon(
        Icons.Rounded.CloudOff,
        contentDescription = stringResource(R.string.browse_offline_mark),
        tint = Immersive.TextSecondary,
        modifier = modifier.padding(horizontal = 8.dp).size(20.dp),
    )
}

/**
 * A single, interruptible overlay. A brief hand-off between networks never gets past the entrance
 * delay. Only a fully displayed outage can resolve to “Network available”; that says nothing about
 * the availability of any particular provider, or whether a stream will play.
 */
@Composable
internal fun FluidConnectionPill(
    cue: ConnectionCue,
    modifier: Modifier = Modifier,
    /** The cue already said, so it is not said twice. */
    told: MutableState<ConnectionCue> = remember { mutableStateOf(ConnectionCue.NONE) },
) {
    val progress = remember { Animatable(0f) }
    var label by remember { mutableStateOf(ConnectionCue.NONE) }
    var previous by remember { mutableStateOf(ConnectionCue.NONE) }
    var reached by remember { mutableStateOf(false) }
    val still = rememberReduceMotion()
    val visible by remember { derivedStateOf { progress.value > 0f } }
    LaunchedEffect(cue) {
        suspend fun move(target: Float, ms: Int) {
            if (still) progress.snapTo(target) else progress.animateTo(target, tween(ms, easing = LinearOutSlowInEasing))
        }
        suspend fun holdThenLeave() {
            reached = true
            told.value = cue
            delay(CUE_HOLD_MS)
            move(0f, 230)
        }
        // The fading label can lag behind the actual network or policy. A transient
        // Offline mode/Data Saver change must not masquerade as a recovery.
        val returned = showNetworkReturn(previous, label == ConnectionCue.LOST && reached, cue)
        previous = cue
        if (cue != ConnectionCue.NONE && label == cue && progress.value > 0f) {
            // Reversing an exit: carry on from this frame, don't vanish, delay and enter again.
            move(1f, 180)
            holdThenLeave()
            return@LaunchedEffect
        }
        if (cue != ConnectionCue.NONE && told.value == cue) return@LaunchedEffect
        if (label == ConnectionCue.AVAILABLE) progress.snapTo(0f)
        else if (progress.value > 0f) move(0f, 150)
        reached = false
        label = if (returned) ConnectionCue.AVAILABLE else cue
        if (label == ConnectionCue.NONE) return@LaunchedEffect
        // Android may speed up motion to 0.2x. Debouncing a network hand-off and
        // leaving time to read are real-time waits, not part of either animation.
        if (!returned) delay(180)
        move(1f, 240)
        if (returned) {
            delay(1_050)
            move(0f, 230)
            label = ConnectionCue.NONE
        } else holdThenLeave()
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
    val plate = if (restored) HomeAccent.copy(alpha = .09f).compositeOver(Immersive.Raised) else Immersive.Raised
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
                tint = if (restored) Immersive.inkOn(HomeAccent, plate) else Immersive.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
            Text(stringResource(text), style = Immersive.Subhead, color = Immersive.Text)
        }
    }
}
