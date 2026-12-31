/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/PlayerState.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 *
 * Changes: the scrubber's hold-after-release and the volume bar's state, with the position from
 * Myspoti's playback and the volume from Android's AudioManager (STREAM_MUSIC).
 */
package com.music.spotui.ui.immersive.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import com.music.spotui.di.Haptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How close the player's reported position has to get to a released scrub handle before the
 * handle stops being drawn where it was dropped.
 */
internal const val SEEK_SETTLE_TOLERANCE_MS = 1_500L

/** How long that handle is held at the drop point regardless: a backstop for a seek that never settles. */
internal const val SEEK_SETTLE_TIMEOUT_MS = 4_000L

/** The scrubber's finger state: where the handle is drawn while it is held, and right after. */
@Stable
internal class PlayerScrub {
    var scrubbing by mutableStateOf(false)
        private set

    var value by mutableFloatStateOf(0f)
        private set

    /**
     * After releasing the scrubber the player needs to buffer before it reports the new position.
     * Kept showing where the user dropped it so the handle doesn't snap back and then jump forward.
     */
    var pendingSeek by mutableStateOf<Float?>(null)

    /** Where the handle is drawn. */
    fun shown(positionMs: Long, durationMs: Long): Float {
        val fraction = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
        return when {
            scrubbing -> value
            pendingSeek != null -> pendingSeek!!
            else -> fraction.coerceIn(0f, 1f)
        }
    }

    /** The handle running on after a flick; it still counts as held until it comes to rest. */
    private var running: Job? = null

    fun drag(to: Float) {
        stopCoast()
        scrubbing = true
        value = to
    }

    fun cancel() {
        stopCoast()
        scrubbing = false
    }

    /** Lets the handle run on along [run] with its ticks, then calls [settle], once, unless it is caught. */
    fun coast(scope: CoroutineScope, run: ScrubCoast, settle: () -> Unit) {
        stopCoast()
        running = scope.launch {
            val start = withFrameNanos { it }
            val ticks = ScrubTicks(value, start / 1_000_000L)
            while (true) {
                val now = withFrameNanos { it }
                val t = (now - start) / 1_000_000_000f
                value = run.at(t)
                if (t >= run.seconds) break
                if (ticks.crossed(value, now / 1_000_000L)) Haptics.detent()
            }
            if (run.hitsEnd) Haptics.pick()
            running = null
            settle()
        }
    }

    /** A finger on a running handle holds it where it is; null when nothing was running. */
    fun catchCoast(): Float? = if (running == null) null else {
        stopCoast()
        value
    }

    /** The bar or its song is gone: whatever still ran makes no seek. */
    fun drop() {
        if (running != null) cancel()
    }

    private fun stopCoast() {
        running?.cancel()
        running = null
    }

    fun release(seekTo: (Float) -> Unit) {
        stopCoast()
        pendingSeek = value
        seekTo(value)
        scrubbing = false
    }
}

/**
 * Released as soon as the player's own position agrees with where the handle was dropped, and
 * unconditionally a few seconds later whether it agrees or not (a clamped or rejected seek would
 * otherwise freeze the handle for the rest of the track).
 */
@Composable
internal fun rememberPlayerScrub(trackKey: Any, position: () -> Long, durationMs: Long): PlayerScrub {
    val scrub = remember(trackKey) { PlayerScrub() }
    val currentPosition by androidx.compose.runtime.rememberUpdatedState(position)
    LaunchedEffect(scrub, durationMs, scrub.pendingSeek) {
        val target = scrub.pendingSeek ?: return@LaunchedEffect
        if (durationMs <= 0) return@LaunchedEffect
        val goal = (target * durationMs).toLong()
        // The playhead is not Compose state: sampled a few times a second until it agrees.
        while (abs(currentPosition() - goal) >= SEEK_SETTLE_TOLERANCE_MS) delay(150)
        scrub.pendingSeek = null
    }
    LaunchedEffect(scrub, scrub.pendingSeek) {
        if (scrub.pendingSeek == null) return@LaunchedEffect
        delay(SEEK_SETTLE_TIMEOUT_MS)
        scrub.pendingSeek = null
    }
    return scrub
}

/** How long a skip glyph is pressed before the song starts moving under it. */
internal const val HOLD_SEEK_DELAY_MS = 400L

/** How far one step of the hold moves: ten seconds a second, as Apple Music's does. */
internal const val HOLD_SEEK_STEP_MS = 2_000L

/** The step's cadence: a seek every fifth of a second. */
internal const val HOLD_SEEK_INTERVAL_MS = 200L

/** A haptic a second into the hold, and every second after. */
private const val HOLD_SEEK_TICK_DISTANCE_MS = 10_000L

/**
 * The press-and-hold on the skip glyphs. From the moment the delay is up it moves the playhead a
 * [HOLD_SEEK_STEP_MS] step [direction] times every [HOLD_SEEK_INTERVAL_MS] — 10x the song — with a
 * haptic tick a second; the finger lifting only ends it, so the song stays where the hold got to and
 * plays on. Each step is a seek of its own, so a release lands there rather than waiting the 10x out.
 */
@Stable
internal class PlayerHoldSeek(
    private val scope: CoroutineScope,
    private val position: () -> Long,
    private val duration: () -> Long,
    private val seekTo: (Long) -> Unit,
) {
    /** -1 rewinding, +1 fast-forwarding, 0 idle. */
    var direction by mutableIntStateOf(0)
        private set

    private var job: Job? = null

    fun start(dir: Int) {
        if (job != null || dir == 0) return
        val total = duration().coerceAtLeast(0L)
        var target = position().coerceIn(0L, total)
        direction = dir
        Haptics.grab()
        job = scope.launch {
            var tickAt = target
            while (true) {
                delay(HOLD_SEEK_INTERVAL_MS)
                val next = (target + dir * HOLD_SEEK_STEP_MS).coerceIn(0L, total)
                if (next != target) {
                    target = next
                    seekTo(target)
                    if (abs(target - tickAt) >= HOLD_SEEK_TICK_DISTANCE_MS) {
                        tickAt = target
                        Haptics.detent()
                    }
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        direction = 0
    }
}

/** The hold for the skip glyphs of the player drawing [state], seeking through [seekTo]. */
@Composable
internal fun rememberPlayerHoldSeek(state: ImmersivePlayerState, seekTo: (Long) -> Unit): PlayerHoldSeek {
    val scope = rememberCoroutineScope()
    val seek by androidx.compose.runtime.rememberUpdatedState(seekTo)
    val at by androidx.compose.runtime.rememberUpdatedState(state.positionMs)
    val length by androidx.compose.runtime.rememberUpdatedState<(()->Long)?>(state.seekLengthMs)
    val total by androidx.compose.runtime.rememberUpdatedState(state.durationMs)
    val hold = remember(state.occurrenceKey) {
        PlayerHoldSeek(scope, { at() }, { length?.invoke() ?: total }, { seek(it) })
    }
    // A new song ends a hold that outlived its gesture.
    DisposableEffect(hold) { onDispose { hold.stop() } }
    return hold
}

/**
 * The volume bar's state: the system music level, tweened to what the system reports, followed
 * under a finger. While a Spotify Connect device plays, the bar is that device's volume, as the
 * volume keys are (reported: the bar only changed the phone's volume).
 */
@Stable
internal class PlayerVolume(
    private val audio: AudioManager,
) {
    private val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    /** A hardware step is a jump of 1/15th of the bar, which reads as a stutter unless tweened. */
    private val hardwareLevel = Animatable(read())
    private var handLevel by mutableFloatStateOf(0f)
    private var pending by mutableStateOf(false)
    var dragging by mutableStateOf(false)
        private set
    var releaseId by mutableIntStateOf(0)
        private set
    private var lastStep = -1
    private var lastDevice: String? = null
    val level = androidx.compose.runtime.derivedStateOf {
        if (dragging || pending) handLevel else hardwareLevel.value
    }

    private val remote: Boolean get() = com.music.spotui.di.SongPlayer.activeDevice.value != null

    fun read(): Float =
        if (remote) com.music.spotui.di.SongPlayer.remoteVolume / 100f
        else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max

    fun drag(to: Float) {
        handLevel = to.coerceIn(0f, 1f)
        dragging = true
        val device = com.music.spotui.di.SongPlayer.activeDevice.value?.id
        val steps = if (device == null) max else 100
        val step = (handLevel * steps).roundToInt()
        // Drawing follows every sample. A Binder/Connect call only follows a real detent.
        if (device == lastDevice && step == lastStep) return
        lastDevice = device
        lastStep = step
        if (device != null) {
            if (step != com.music.spotui.di.SongPlayer.remoteVolume) com.music.spotui.di.SongPlayer.setRemoteVolume(step)
        } else {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0)
        }
    }

    fun release() {
        if (!dragging) return
        pending = true
        dragging = false
        lastStep = -1
        releaseId++
    }

    suspend fun reconcile() {
        if (dragging) return
        if (pending) {
            hardwareLevel.snapTo(handLevel)
            pending = false
        }
        hardwareLevel.animateTo(read(), tween(durationMillis = 220, easing = FastOutSlowInEasing))
    }
}

/** The system music volume as a bar value, following the hardware keys and the system panel. */
@Composable
internal fun rememberPlayerVolume(): PlayerVolume {
    val context = LocalContext.current
    val volume = remember(context) {
        PlayerVolume(context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
    }
    var system by remember { mutableFloatStateOf(volume.read()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.getIntExtra(EXTRA_STREAM_TYPE, -1) == AudioManager.STREAM_MUSIC && !volume.dragging) {
                    system = volume.read()
                }
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(context, receiver, IntentFilter(VOLUME_CHANGED_ACTION), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    // Read here so the bar follows a Connect device appearing and its reported volume.
    val remote = com.music.spotui.di.SongPlayer.activeDevice.value?.id
    val remoteLevel = if (remote != null && !volume.dragging) com.music.spotui.di.SongPlayer.remoteVolume else null
    // Read back even when a volume cap refused a change and emitted no broadcast.
    LaunchedEffect(volume, system, remote, remoteLevel, volume.dragging, volume.releaseId) {
        volume.reconcile()
        if (remote == null && !volume.dragging) system = volume.read()
    }
    return volume
}

// The system's volume broadcast has no public constant.
private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
private const val EXTRA_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
