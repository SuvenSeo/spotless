package com.music.spotui.ui.immersive.lyrics

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.myspoti.engine.R
import com.music.spotui.audio.karaoke.KaraokeMic
import com.music.spotui.audio.karaoke.KaraokeMicGate
import com.music.spotui.audio.karaoke.KaraokeScorer
import com.music.spotui.audio.karaoke.LineGrade
import com.music.spotui.audio.karaoke.LineScore
import com.music.spotui.audio.karaoke.MicGate
import com.music.spotui.audio.karaoke.ScoreLine
import com.music.spotui.audio.karaoke.SongScore
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * One take: the scorer, the mic's state, and what the stage shows of it.
 *
 * The scoring itself is [KaraokeScorer]'s and the recording is [KaraokeMic]'s; this holds only the
 * handful of values Compose reads — the running score, the line verdicts, the level of the pulse
 * — and the gate that says whether the microphone may be open. The ticker that publishes them
 * runs five times a second: the audio thread writes frames, the UI reads a summary, and no
 * recomposition ever waits on the microphone.
 */
internal class KaraokeTake(val lines: List<ScoreLine>) {
    val scorer = KaraokeScorer(lines)

    var gate by mutableStateOf(MicGate.PANEL_CLOSED)
    var permitted by mutableStateOf(false)
    var song by mutableStateOf<SongScore?>(null)
    var verdicts by mutableStateOf<Map<Int, LineScore>>(emptyMap())
    var active by mutableStateOf<LineScore?>(null)
    var level by mutableStateOf(0f)
    var failure by mutableStateOf<String?>(null)
    var cardOpen by mutableStateOf(false)
    var attempt by mutableIntStateOf(0)

    /** Filled in by the composition: asks for the microphone and records the answer. */
    var requestPermission: () -> Unit = {}

    private var finished = false

    /** Reads the scorer for [nowMs] into the values the stage draws. */
    suspend fun publish(nowMs: Long, playing: Boolean, levelNow: Float) {
        val summary = withContext(Dispatchers.Default) { scorer.summary(nowMs) }
        verdicts = summary.verdicts
        song = summary.song
        active = summary.active
        level = levelNow
        val end = lines.lastOrNull()?.endMs ?: 0L
        if (!finished && !playing && nowMs >= end && (song?.lines ?: 0) >= MIN_LINES_FOR_CARD) {
            finished = true
            cardOpen = true
        }
    }

    private companion object {
        /** Fewer sung lines than this is not a take worth a card. */
        const val MIN_LINES_FOR_CARD = 3
    }
}

/** How often the take's summary is read: fast enough to feel live, far from a frame's work. */
private const val PUBLISH_MS = 200L

// A quick pause/resume or song change must not open a new recorder until the previous one
// has released the device. Nothing in this lock runs on the audio thread.
private val recorderSlot = Mutex()

/**
 * The take for the song on stage: opens the microphone while the gate allows it, closes it the
 * moment the gate does not (a pause, the app leaving, the stage being left — the composition
 * being disposed takes the mic with it), and keeps the summary the stage draws.
 */
@Composable
internal fun rememberKaraokeTake(
    trackKey: String, lines: List<ScoreLine>, playing: Boolean, head: LyricsPlayhead,
): KaraokeTake {
    val context = LocalContext.current
    val take = remember(trackKey, lines) { KaraokeTake(lines).also { it.permitted = canRecord(context) } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        take.permitted = granted
    }
    take.requestPermission = { permission.launch(Manifest.permission.RECORD_AUDIO) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle, context, take) {
        val observer = LifecycleEventObserver { _, event ->
            foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            // A permission granted from the system settings while the app was away is picked up on
            // the way back, without the stage having to be reopened.
            if (event == Lifecycle.Event.ON_RESUME) take.permitted = canRecord(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val gate = KaraokeMicGate.gate(
        panelOpen = true,
        playing = playing,
        foreground = foreground,
        permitted = take.permitted,
        timedLines = lines.size,
    )
    SideEffect { take.gate = gate }

    val mic = remember(take, gate, take.attempt, head) { KaraokeMic(context.applicationContext) }
    LaunchedEffect(mic) {
        if (gate != MicGate.OPEN) {
            take.level = 0f
            return@LaunchedEffect
        }
        recorderSlot.withLock {
            try {
                val owner = this@LaunchedEffect
                val started = withContext(Dispatchers.IO) {
                    mic.start(
                        position = { head.sampledMs },
                        onFrame = { positionMs, hz, clarity ->
                            if (owner.isActive) take.scorer.add(positionMs, hz, clarity)
                        },
                    )
                }
                if (!started) {
                    take.failure = mic.failure ?: "the microphone could not start"
                    return@withLock
                }
                take.failure = null
                awaitCancellation()
            } finally {
                // Cancellation closes the gate immediately. AudioRecord.stop and the bounded
                // reader join never hold the main thread, even if start itself was interrupted.
                withContext(Dispatchers.IO + NonCancellable) { mic.stop() }
            }
        }
    }

    LaunchedEffect(take, playing, foreground, mic) {
        if (!foreground) return@LaunchedEffect
        while (isActive) {
            take.publish(head.sampledMs, playing, if (mic.listening) mic.lastLevel else 0f)
            if (take.failure == null && mic.failure != null) take.failure = mic.failure
            if (!playing || gate != MicGate.OPEN) break
            delay(PUBLISH_MS)
        }
    }

    return take
}

private fun canRecord(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** The stage's word for a grade. */
internal val LineGrade.labelRes: Int
    get() = when (this) {
        LineGrade.GOOD -> R.string.karaoke_verdict_good
        LineGrade.CLOSE -> R.string.karaoke_verdict_close
        LineGrade.MISSED -> R.string.karaoke_verdict_missed
    }

/** Good takes in the accent, close ones in the page's ink, missed ones held back. */
internal val LineGrade.ink: Color
    get() = when (this) {
        LineGrade.GOOD -> Immersive.AccentInk
        LineGrade.CLOSE -> Immersive.OnArtwork.copy(alpha = 0.86f)
        LineGrade.MISSED -> Immersive.OnArtwork.copy(alpha = 0.5f)
    }

/**
 * The microphone's state as one small object over the stage: a pulse beside "Listening" while it
 * is open, the way to grant the permission when it has not been, and a retry when it failed.
 * Nothing at all when the song is paused or the words are untimed — silence needs no chip.
 */
@Composable
internal fun KaraokeMicChip(take: KaraokeTake, modifier: Modifier = Modifier) {
    val failure = take.failure
    val source = remember { MutableInteractionSource() }
    when {
        failure != null -> Chip(
            text = stringResource(R.string.karaoke_score_unavailable),
            modifier = modifier,
            interaction = source,
        ) { take.attempt++; take.failure = null }
        take.gate == MicGate.NO_PERMISSION -> Chip(
            text = stringResource(R.string.karaoke_score_enable),
            modifier = modifier,
            interaction = source,
        ) { take.requestPermission() }
        take.gate == MicGate.OPEN -> ListeningPill(take.level, modifier)
    }
}

@Composable
private fun ListeningPill(level: Float, modifier: Modifier) {
    val pulse by animateFloatAsState(
        targetValue = 0.45f + level.coerceIn(0f, 0.6f),
        animationSpec = tween(160),
        label = "karaokeMicPulse",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .immersiveGlassSurface(RoundedCornerShape(20.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Canvas(Modifier.size(8.dp)) {
            drawCircle(Immersive.Destructive.copy(alpha = 0.22f))
            drawCircle(Immersive.Destructive.copy(alpha = pulse.coerceIn(0f, 1f)), radius = size.minDimension / 2.8f)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.karaoke_score_listening),
            style = Immersive.Caption,
            color = Immersive.OnArtwork,
        )
    }
}

@Composable
private fun Chip(text: String, modifier: Modifier, interaction: MutableInteractionSource, onClick: () -> Unit) {
    Text(
        text = text,
        style = Immersive.Caption,
        color = Immersive.AccentInk,
        modifier = modifier
            .immersiveGlassSurface(RoundedCornerShape(20.dp), interactionSource = interaction)
            .clickable(interactionSource = interaction, indication = com.music.spotui.ui.components.FocusOnlyIndication, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * The running score above the stage's foot: the song's mean so far, its rhythm and pitch beside
 * it, and the way into the take's card. Nothing until a line has finished — a score from half a
 * line would only flicker.
 */
@Composable
internal fun KaraokeScoreRow(take: KaraokeTake, onOpenCard: () -> Unit, modifier: Modifier = Modifier) {
    val song = take.song ?: return
    if (!song.sung) return
    val source = remember { MutableInteractionSource() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .immersiveGlassSurface(RoundedCornerShape(20.dp), interactionSource = source)
            .clickable(interactionSource = source, indication = com.music.spotui.ui.components.FocusOnlyIndication, role = Role.Button, onClick = onOpenCard)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = stringResource(R.string.karaoke_score_song, song.total),
            style = Immersive.Caption,
            color = Immersive.OnArtwork,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.karaoke_score_rhythm, song.rhythm) + " · " +
                stringResource(R.string.karaoke_score_pitch, song.pitch),
            style = Immersive.Caption,
            color = Immersive.OnArtwork.copy(alpha = 0.65f),
        )
    }
}

/**
 * The end card as a sheet: the poster the stage's score makes, with the note that says what the
 * score is (consistency, not the record's notes), the privacy line, and the share.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun KaraokeTakeSheet(score: SongScore, title: String, artist: String, onDismiss: () -> Unit) {
    val card by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, score, title, artist) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                com.music.spotui.ui.components.KaraokeTakeCard.bitmap(score, title, artist).asImageBitmap()
            }.getOrNull()
        }
    }
    val context = LocalContext.current
    com.music.spotui.ui.immersive.sheets.ImmersiveGlassSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 20.dp)) {
            val image = card
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)),
                )
            } else {
                Text(
                    text = stringResource(R.string.karaoke_card_empty),
                    style = Immersive.Subhead,
                    modifier = Modifier.padding(vertical = 32.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.karaoke_score_note), style = Immersive.Caption)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.karaoke_score_privacy), style = Immersive.Caption)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SheetAction(stringResource(R.string.karaoke_card_share), Modifier.weight(1f)) {
                    com.music.spotui.ui.components.KaraokeTakeCard.share(context, score, title, artist)
                }
                SheetAction(stringResource(R.string.karaoke_card_close), Modifier.weight(1f), onDismiss)
            }
        }
    }
}

@Composable
private fun SheetAction(text: String, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Text(
        text = text,
        style = Immersive.BodyStrong,
        color = Immersive.OnArtwork,
        modifier = modifier
            .immersiveGlassSurface(RoundedCornerShape(16.dp), interactionSource = source)
            .clickable(interactionSource = source, indication = com.music.spotui.ui.components.FocusOnlyIndication, role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}
