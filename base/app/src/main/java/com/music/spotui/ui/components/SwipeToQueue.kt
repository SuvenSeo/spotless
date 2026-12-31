package com.music.spotui.ui.components

import app.myspoti.engine.R

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.music.spotui.di.rememberSpotlessHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.CollectionQueue
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The app's one horizontal gesture, in every list: **right adds, left removes**, both on the same
 * 96dp threshold, and a side with no action has no strip and no movement. The Immersive queue
 * follows it: **right = play next**, **left = out**. The Classic queue page keeps its own way
 * round: left plays next, right takes out. A row already next to play has no play next side.
 */

/** How far a row travels, either way, before the swipe commits. The same on every surface. */
private val SWIPE_THRESHOLD = 96.dp

/** What one side of a swipe does, and the words drawn on the strip that reveals it. */
class SwipeAction(val label: String, val icon: ImageVector, val onAction: () -> Unit)

/** A swipe's colours: Classic's. The Immersive look passes its own (see [immersiveSwipeStyle]). */
data class SwipeStyle(
    /** Opaque, so the strip stays behind the row rather than showing through it. */
    val row: Color = AppBackground,
    /** The row paints itself only while it travels: at rest the page's own ground shows through. */
    val clearAtRest: Boolean = false,
    val accent: Color = AppAccent,
    val onAccent: Color = Color.Black,
    val destructive: Color = Color(0xFF7A1F1F),
    val onDestructive: Color = AppText,
)

/** The Immersive look's swipe: the row paints its page, the strips its accent. */
@Composable
fun immersiveSwipeStyle(): SwipeStyle = SwipeStyle(
    row = com.music.spotui.ui.immersive.Immersive.Page,
    accent = com.music.spotui.ui.immersive.Immersive.Accent,
    onAccent = com.music.spotui.ui.immersive.Immersive.OnAccentLabel,
)

/**
 * One row and its two directions. Dragging right reveals [start] at the leading edge, left reveals
 * [end] at the trailing edge; each strip is an icon and a word, so the gesture is read before the
 * finger commits. The action runs once, on release past the threshold, then the row springs back.
 *
 * Both actions are also custom accessibility actions, because a swipe alone is invisible to TalkBack.
 */
@Composable
fun SwipeRow(
    key: Any,
    start: SwipeAction?,
    end: SwipeAction?,
    modifier: Modifier = Modifier,
    style: SwipeStyle = SwipeStyle(),
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val haptic = rememberSpotlessHapticFeedback()
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { SWIPE_THRESHOLD.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    // A palette change, a progress update or a recomposed callback is not a new gesture.
    // A different occurrence, direction or set of available actions is.
    val bounds = remember(key, threshold, rtl, enabled, start != null, end != null, reduce) {
        SwipeBounds(threshold, start != null, end != null, rtl)
    }
    val currentStart by rememberUpdatedState(start)
    val currentEnd by rememberUpdatedState(end)
    val offset = remember(bounds) { mutableFloatStateOf(0f) }
    var armed by remember(bounds) { mutableIntStateOf(0) }
    val actions = if (enabled) listOfNotNull(start, end) else emptyList()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                customActions = actions.map { a -> CustomAccessibilityAction(a.label) { a.onAction(); true } }
            },
    ) {
        // The strip appears with the first pixel of travel and leaves with the last, but the value
        // behind it is written on every pointer event: derived, so a drag recomposes the row twice
        // (in, out) instead of once per frame.
        val moving by remember(offset) { derivedStateOf { offset.floatValue != 0f } }
        val forward by remember(offset) { derivedStateOf { offset.floatValue > 0f } }
        if (moving) {
            val action = if (forward) start else end
            if (action != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .matchParentSize()
                        .background((if (forward) style.accent else style.destructive).let { if (armed == 0) it.copy(alpha = 0.62f) else it })
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = if (forward) Arrangement.Start else Arrangement.End,
                ) {
                    val tint = if (forward) style.onAccent else style.onDestructive
                    Icon(action.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    Text(
                        action.label,
                        color = tint,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .offset { IntOffset(offset.floatValue.roundToInt(), 0) }
                .background(if (style.clearAtRest && !moving) Color.Transparent else style.row)
                .pointerInput(bounds) {
                    if (!enabled) return@pointerInput
                    var reset: kotlinx.coroutines.Job? = null
                    var travel = 0f
                    fun release() {
                        armed = 0
                        reset?.cancel()
                        val from = offset.floatValue
                        if (reduce || from == 0f) offset.floatValue = 0f
                        else reset = scope.launch {
                            animate(from, 0f, animationSpec = spring(dampingRatio = 1f)) { value, _ ->
                                offset.floatValue = value
                            }
                        }
                    }
                    try {
                        detectHorizontalDragGestures(
                            onDragStart = { reset?.cancel(); travel = 0f },
                            onDragEnd = {
                                val done = when (armed) { 1 -> currentStart; -1 -> currentEnd; else -> null }
                                release()
                                done?.onAction()
                            },
                            onDragCancel = { release() },
                        ) { change, dx ->
                            change.consume()
                            val next = bounds.travel(offset.floatValue, dx)
                            // Follow the finger synchronously. Only the single return uses a coroutine.
                            offset.floatValue = next
                            // A returning row can be caught again. Its old offset does not count
                            // towards the next action; each release needs its own deliberate swipe.
                            travel = bounds.travel(travel, dx)
                            val now = bounds.side(next).takeIf { it == bounds.side(travel) } ?: 0
                            if (now != 0 && armed != now) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            armed = now
                        }
                    } finally {
                        reset?.cancel()
                        armed = 0
                        offset.floatValue = 0f
                    }
                },
        ) { content() }
    }
}

/**
 * A song row in a list (album, playlist, search, library): right adds it to the queue; left does
 * [end], which is nothing at all where the list cannot be changed.
 */
@Composable
fun SwipeToQueue(
    song: SongsModel,
    modifier: Modifier = Modifier,
    end: SwipeAction? = null,
    style: SwipeStyle = SwipeStyle(),
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    SwipeRow(
        key = if (song.rowUid.isBlank()) song.id else song.id to song.rowUid,
        start = SwipeAction(stringResource(R.string.queue_swipe_queue), Icons.AutoMirrored.Filled.PlaylistAdd) { addToQueue(song) },
        end = end,
        modifier = modifier,
        style = style,
        enabled = enabled,
        content = content,
    )
}

/** Adds [song] and offers its Undo: taking the row that was just added back out of the queue. */
private fun addToQueue(song: SongsModel) {
    if (song.spotifyTrackId.isBlank()) return
    SongPlayer.addToQueue(song.spotifyTrackId) { undo ->
        val message = QueueUndo.app.getString(R.string.snackbar_added_to_queue)
        if (undo != null) QueueUndo.post(message) { undo() }
        else com.music.spotui.ui.feedback.Feedback.show(QueueUndo.app, message)
    }
}

/**
 * A queue page's row: one side sends it to play next — the front of the queue, the move a drag to
 * the top makes — and the other takes it out of the queue. With [rightPlaysNext] (the Immersive
 * look) right plays it next and left takes it out, as in every other list; the Classic page has them
 * the other way round. [next] is the row already next to play, with nowhere sooner to go, so it has
 * no play next side; [before] is the queued row this one ran ahead of, where the Undo puts it back.
 */
@Composable
fun QueueRowSwipe(
    item: SongPlayer.QueueItem,
    before: SongPlayer.QueueItem?,
    next: Boolean,
    style: SwipeStyle = SwipeStyle(),
    enabled: Boolean = true,
    rightPlaysNext: Boolean = false,
    content: @Composable () -> Unit,
) {
    val remove = SwipeAction(stringResource(R.string.queue_swipe_remove), Icons.Default.Delete) { CollectionQueue.remove(item, before) }
    val playNext = if (next) null else SwipeAction(stringResource(R.string.queue_swipe_play_next), Icons.AutoMirrored.Filled.PlaylistPlay) { CollectionQueue.playNext(item) }
    SwipeRow(
        key = item.uid + item.uri,
        start = if (rightPlaysNext) playNext else remove,
        end = if (rightPlaysNext) remove else playNext,
        style = style,
        enabled = enabled,
        content = content,
    )
}

/** "Clear queue" asks first: it drops every row the user queued, in one tap. */
@Composable
fun ClearQueueAsk(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    LookAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tone(0xFF282828),
        title = { Text(stringResource(R.string.queue_swipe_clear_title), color = AppText) },
        text = { Text(stringResource(R.string.queue_swipe_clear_body, count), color = AppText.copy(alpha = 0.8f)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.clear_queue), color = AppAccent, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = AppText) }
        },
    )
}

/**
 * The one Undo of everything the queue's gestures do: a song added by a swipe, a row moved or
 * taken out of the queue, a row taken out of a playlist, a cleared queue. Reported once, drawn by
 * [QueueUndoBar] at the app's root, so leaving the page that made the change does not lose it.
 */
object QueueUndo {
    class Done(val message: String, val undo: () -> Unit)

    var last: Done? by mutableStateOf(null)

    val app: android.content.Context get() = com.music.spotui.di.Graph.app

    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    fun post(message: String, undo: () -> Unit) {
        val done = Done(message, undo)
        // Queue edits run off the main thread; the snackbar is drawn on it.
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) last = done else main.post { last = done }
    }
}

/** [QueueUndo]'s snackbar: above the bars, under nothing. Drawn by the app's root over both looks. */
@Composable
fun QueueUndoBar() {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val host = remember { SnackbarHostState() }
    val done = QueueUndo.last
    LaunchedEffect(done) {
        val d = done ?: return@LaunchedEffect
        // The Immersive look says it on its own card, with the same Undo.
        if (com.music.spotui.ui.feedback.Feedback.cardsOn) {
            com.music.spotui.ui.feedback.Feedback.show(context, d.message, action = com.music.spotui.ui.feedback.Feedback.Action(resources.getString(R.string.undo)) { d.undo() })
            if (QueueUndo.last === d) QueueUndo.last = null
            return@LaunchedEffect
        }
        val chosen = host.showSnackbar(
            message = d.message,
            actionLabel = resources.getString(R.string.undo),
            duration = SnackbarDuration.Long,
        )
        if (chosen == SnackbarResult.ActionPerformed) d.undo()
        if (QueueUndo.last === d) QueueUndo.last = null
    }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 140.dp, start = 8.dp, end = 8.dp), contentAlignment = Alignment.BottomCenter) {
        SnackbarHost(host) { data ->
            Snackbar(snackbarData = data, containerColor = tone(0xFF282828), contentColor = AppText, actionContentColor = AppAccent)
        }
    }
}
