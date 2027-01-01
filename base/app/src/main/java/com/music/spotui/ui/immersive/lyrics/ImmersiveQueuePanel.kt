/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/PlayerQueue.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 *
 * Changes: the sections (now playing, next in queue, next from the context), placement-only
 * item motion and the fading edges, over Myspoti's SongPlayer.engineQueue. A row swiped left goes
 * to play next and one swiped right is removed, and shuffle and repeat sit in the header as in the
 * queue sheet.
 * A handle on each upcoming row drags it within its section or between them (sh.calvin.reorderable,
 * then SongPlayer.reorder / moveIntoQueue); history and
 * the autoplay heading are left out for now.
 */
package com.music.spotui.ui.immersive.lyrics

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import android.os.SystemClock
import app.myspoti.host.android.Logbook
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.di.CollectionQueue
import com.music.spotui.di.Graph
import com.music.spotui.di.Haptics
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import sh.calvin.reorderable.rememberScroller
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.RepeatIcons
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.player.ImmersivePlayerActions
import com.music.spotui.ui.immersive.player.ImmersivePlayerState
import com.music.spotui.ui.immersive.player.ImmersiveRepeat
import com.music.spotui.ui.immersive.components.ImmersiveToggleChip
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.ui.immersive.shell.immersiveGlassPlate
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.ui.screens.ExplicitBadge
import com.music.spotui.ui.screens.nowPlayingSong
import com.music.spotui.ui.viewmodel.PlayerViewModel
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * How a queue row moves when the running order changes under it.
 *
 * Placement only — the fades are off deliberately. A row Compose treats as removed or
 * inserted goes on being drawn at the slot it used to hold for as long as it takes to fade,
 * and a queue row's background is transparent: the fading copy and whichever row is sliding
 * through that slot both draw their title and artist into the same few pixels. Without the
 * fades a row that leaves is gone the moment it leaves, so movement is the only thing left
 * to see. Bounded rather than the default spring so a track change settles at once.
 */
private val QUEUE_ROW_MOTION = tween<IntOffset>(durationMillis = 200, easing = FastOutSlowInEasing)
private val FLUID_QUEUE_MOTION = androidx.compose.animation.core.spring<IntOffset>(
    dampingRatio = 0.93f, stiffness = 560f, visibilityThreshold = IntOffset(1, 1),
)
/** A removed row's way out, before the rows under it close up. */
private const val QUEUE_LEAVE_MS = 170
private val QUEUE_PRESS = com.music.spotui.ui.components.PressScaleIndication(0.975f) {
    com.music.spotui.ui.immersive.motion.ImmersiveMotion.pressSpring()
}

/** Placement-only item motion; see [QUEUE_ROW_MOTION]. */
@OptIn(ExperimentalFoundationApi::class)
private fun LazyItemScope.queueMotion(reduce: Boolean, fluid: Boolean): Modifier =
    if (reduce) Modifier else Modifier.animateItem(
        fadeInSpec = null, fadeOutSpec = null, placementSpec = if (fluid) FLUID_QUEUE_MOTION else QUEUE_ROW_MOTION,
    )

/**
 * The page of the list the queue is playing from — album, playlist, artist — as the app's own route
 * helpers name it, or null when the queue does not know one (a radio, Liked Songs, a local queue).
 */
private fun contextRouteOf(contextUri: String, name: String): String? {
    val parts = contextUri.split(":")
    val id = parts.getOrNull(2).orEmpty()
    return when {
        // The older form of a playlist's uri: spotify:user:<name>:playlist:<id>.
        parts.getOrNull(1) == "user" && parts.getOrNull(3) == "playlist" && parts.getOrNull(4).orEmpty().isNotBlank() ->
            com.music.spotui.ui.navigation.playlistRoute(parts[4], name)
        parts.getOrNull(1) == "playlist" && id.isNotBlank() -> com.music.spotui.ui.navigation.playlistRoute(id, name)
        parts.getOrNull(1) == "album" && id.isNotBlank() -> com.music.spotui.ui.navigation.albumRoute(name, "", id)
        parts.getOrNull(1) == "artist" && id.isNotBlank() -> com.music.spotui.ui.navigation.artistRoute(name, id)
        else -> null
    }
}

/**
 * Opens [route] from inside the player, which is drawn over the pages and holds no NavController of
 * its own: the app's route channel (the launcher shortcuts' [com.music.spotui.shortcuts.HomeShortcuts])
 * hands it to App.kt, which closes the player and opens the page over everything else.
 */
private fun openRoute(route: String) {
    com.music.spotui.shortcuts.HomeShortcuts.pending.value = route
}

/**
 * The queue of the player, inside the player: what is playing, then "Next in queue" and
 * "Next from <context>". Tap a row to play it, swipe it right to play it next or left to remove
 * it; shuffle and repeat are in the header.
 *
 * The list brings its own side gutter; [contentPadding] is the extra room it keeps clear of
 * whatever the player draws over it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImmersiveQueuePanel(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    fullBleedState: ImmersivePlayerState? = null,
    fullBleedActions: ImmersivePlayerActions? = null,
    /** False where the song that plays already stands above the list. */
    showCurrent: Boolean = true,
) {
    val queue by SongPlayer.engineQueue
    val reduceMotion = com.music.spotui.ui.look.rememberReduceMotion()
    val fluid = com.music.spotui.ui.look.rememberFluidMotion()
    // 13.0.1 used plain sections and "Next from …" rather than the later setlist.
    val editorial = !com.music.spotui.data.preferences.Spotless13LookPref.on
    val song = Graph.currentSongState
    val context = LocalContext.current
    val playerViewModel: PlayerViewModel = viewModel()
    // The song whose menu a long press opens; null while none is open.
    var confirmClear by remember { mutableStateOf(false) }
    var menuSong by remember { mutableStateOf<SongsModel?>(null) }
    val shuffle = song.shuffle.value
    val repeatMode = SongPlayer.repeatMode.value
    val contextName = SongPlayer.nowPlaying.value.contextName

    // Rows swiped away, hidden at once: the queue takes a moment to report the removal.
    val removed = remember { mutableStateListOf<String>() }
    // Select songs: rows are ticked instead of played, and a bar at the foot acts on all of them.
    val activePane = com.music.spotui.ui.immersive.player.LocalPlayerPanelActive.current
    com.music.spotui.ui.navigation.RecordPlayerPanelFrames(app.myspoti.FrameSurface.QUEUE, activePane)
    var selecting by remember(activePane) { mutableStateOf(false) }
    val picked = remember(activePane) { mutableStateListOf<String>() }
    androidx.activity.compose.BackHandler(enabled = activePane && selecting) {
        picked.clear()
        selecting = false
    }
    val live = remember(queue) { queueRows(queue) }
    val liveKeys = remember(live) { live.mapTo(HashSet()) { it.key } }
    LaunchedEffect(queue) {
        removed.clear()
        // Clear departed occurrences, not a different row with the same song.
        val keep = QueueDragMath.retainSelection(picked, liveKeys)
        if (keep.size != picked.size) { picked.clear(); picked.addAll(keep) }
    }
    // Rows just dragged, shown in their new order until the queue reports exactly that order (or
    // PENDING_ORDER_MS passes): the reports in between are of the queue before the move.
    var pending by remember { mutableStateOf<QueueDragMath.Pending<QRow>?>(null) }
    var settling by remember { mutableStateOf(false) }
    fun endPending(p: QueueDragMath.Pending<QRow>, why: String) {
        if (pending !== p) return
        pending = null; settling = false
        Logbook.log("queue order: dropped ($why)")
    }
    LaunchedEffect(queue, pending) {
        val p = pending ?: return@LaunchedEffect
        val now = SystemClock.elapsedRealtime()
        when (val v = p.report(queue.queued.map { it.reportId }, queue.nextUp.map { it.reportId }, queue.playingId, now)) {
            QueueDragMath.Verdict.Keep -> {}
            QueueDragMath.Verdict.Matched -> { settling = true; Logbook.log("queue order: matched by the engine's report") }
            is QueueDragMath.Verdict.Drop -> endPending(p, v.why)
        }
    }
    // Limits by time alone: the engine may stay silent past either.
    LaunchedEffect(pending) {
        val p = pending ?: return@LaunchedEffect
        delay(SLOW_REPORT_MS)
        if (pending === p && !settling) Logbook.log("queue order: no report yet after ${SLOW_REPORT_MS}ms, kept")
        while (pending === p) {
            delay(250)
            p.expired(SystemClock.elapsedRealtime())?.let { endPending(p, it) }
        }
    }
    val rows by remember(live, pending, removed) {
        derivedStateOf {
            val hidden = if (removed.isEmpty()) emptySet() else removed.toHashSet()
            val shown = pending?.let { it.queued + it.next } ?: live
            if (hidden.isEmpty()) shown else shown.filterNot { it.key in hidden }
        }
    }

    // While a row is dragged, the order on screen: each row or heading it passes swaps with it
    // (sh.calvin.reorderable), and the engine's reports wait for the drop. The drag used to draw
    // its row elsewhere and work out the place from its position: where the row was drawn, where
    // its slot was and where it was dropped could disagree, and the row was lost or put back.
    var dragOrder by remember { mutableStateOf<List<String>?>(null) }
    var dragStart by remember { mutableStateOf<List<String>>(emptyList()) }
    var dragRows by remember { mutableStateOf<Map<String, QRow>>(emptyMap()) }
    val order = dragOrder ?: remember(rows) { flatOrder(rows) }
    val byKey = if (dragOrder != null) dragRows else remember(rows) { rows.associateBy { it.key } }
    val positions = remember(order) { order.withIndex().associate { it.value to it.index } }
    val headingAt = positions[HEADING_NEXT] ?: -1
    // The first upcoming row, the song that plays next: it has nowhere sooner to go.
    val nextKey = order.firstOrNull { it != HEADING_NEXT }
    val queuedKeys = remember(order) { QueueDragMath.queuedPart(order, HEADING_NEXT) }
    // Accessible move actions must see the same provider boundaries in both looks.
    val setlist = remember(order, byKey) {
        QueueSetlist.runs(order, HEADING_NEXT) { byKey[it]?.item?.provider == AUTOPLAY }
    }

    val listState = rememberLazyListState()
    val keepScroll = remember(listState) { keepScrollInList(listState) }
    val direction = LocalLayoutDirection.current
    val current = queue.current
    val hasCurrent = showCurrent && (song.title.value.isNotBlank() || current != null)
    val topPad = contentPadding.calculateTopPadding() + 8.dp
    var selectionHeight by remember { mutableStateOf(52.dp) }
    val bottomPad = contentPadding.calculateBottomPadding() + 24.dp + if (selecting) selectionHeight else 0.dp
    // A speed, not a jump: the list's height every 100 ms was dozens of songs flying by (seen in a recording).
    // It grows with how far into the edge zone the finger is (QueueDragMath.edgePace): slow at the
    // zone's border, to stop on a row, about eight rows a second at the very edge.
    val density = LocalDensity.current
    val maxSpeed = with(density) { 480.dp.toPx() }
    val edgeZone = with(density) { 72.dp.toPx() }
    val topPadPx = with(density) { (contentPadding.calculateTopPadding() + 8.dp).toPx() }
    val bottomPadPx = with(density) { bottomPad.toPx() }
    // The list scrolls toward an edge only once the finger has gone that way: a row taken near the
    // bottom of the screen made the list run at once, the finger not having moved (reported).
    val gate = remember { EdgeScrollGate() }
    gate.slop = with(LocalDensity.current) { 20.dp.toPx() }
    // A speed of 0 holds the scroll (the scroller then moves by nothing until the gate opens).
    val scroller = rememberScroller(listState, {
        if (gate.allows()) QueueDragMath.edgePace(gate.y, topPadPx, gate.height - bottomPadPx, edgeZone, maxSpeed) else 0f
    })
    val reorder = rememberReorderableLazyListState(
        listState,
        scrollThresholdPadding = PaddingValues(top = topPad, bottom = bottomPad),
        scrollThreshold = 72.dp,
        scroller = scroller,
    ) { from, to ->
        val o = dragOrder ?: return@rememberReorderableLazyListState
        val f = from.key as? String ?: return@rememberReorderableLazyListState
        val t = to.key as? String ?: return@rememberReorderableLazyListState
        val row = dragRows[f] ?: return@rememberReorderableLazyListState
        QueueDragMath.swap(o, f, t, HEADING_NEXT, canLeaveQueue = row.item.provider == SongPlayer.LOCAL, block = blockOf(dragRows))?.let {
            dragOrder = it
            Haptics.detent()
        }
    }
    val onDragStarted: (String) -> Unit = { _ ->
        dragStart = order; dragRows = byKey; dragOrder = order
        gate.begin()
        Haptics.grab()
    }
    val onDragStopped: (String) -> Unit = stop@{ k ->
        val after = dragOrder ?: return@stop
        val start = dragStart
        val known = dragRows
        dragOrder = null
        val row = known[k] ?: return@stop
        // The engine may have advanced during a long drag. Never replay an obsolete order.
        if (known.keys != rows.mapTo(HashSet()) { it.key }) return@stop
        val move = QueueDragMath.moveFor(start, after, k, HEADING_NEXT, blockOf(known))
        val call: () -> Unit = when (move) {
            QueueDragMath.Move.None -> return@stop
            is QueueDragMath.Move.IntoQueue -> {
                val target = move.target?.let { known[it]?.item }
                if (target == null) ({ SongPlayer.moveToQueueFront(row.item) }) else ({ SongPlayer.moveIntoQueue(row.item, target, move.after) })
            }
            is QueueDragMath.Move.Beside -> {
                val target = known[move.target]?.item ?: return@stop
                ({ SongPlayer.reorder(row.item, target, move.after) })
            }
        }
        val queuedNew = QueueDragMath.queuedPart(after, HEADING_NEXT).mapNotNull { known[it]?.copy(queued = true) }
        val nextNew = QueueDragMath.nextPart(after, HEADING_NEXT).mapNotNull { known[it]?.copy(queued = false) }
        pending = QueueDragMath.Pending(
            queuedNew, nextNew,
            QueueDragMath.queuedPart(start, HEADING_NEXT).mapNotNull { known[it]?.item?.reportId },
            QueueDragMath.nextPart(start, HEADING_NEXT).mapNotNull { known[it]?.item?.reportId },
            queuedNew.map { it.item.reportId }, nextNew.map { it.item.reportId },
            row.item.reportId, queue.playingId, SystemClock.elapsedRealtime(), pending?.detach(),
        )
        settling = false
        Logbook.log("queue order: set (${row.item.uri}: $move)")
        // The engine shows the dropped order at once and holds Spotify's reports until the move is done.
        SongPlayer.showQueueOrder(queuedNew.map { it.item }, nextNew.map { it.item })
        call()
        Haptics.settle()
    }

    val blocksOrdered = setlist.size < 2 || (setlist.size == 2 && !setlist.first().autoplay)
    fun accessibilityMove(key: String, direction: Int): (() -> Boolean)? {
        val row = byKey[key] ?: return null
        val from = positions[key] ?: return null
        val to = from + direction
        val neighbor = order.getOrNull(to) ?: return null
        val local = row.item.provider == SongPlayer.LOCAL
        val different = (row.item.provider == AUTOPLAY) != (byKey[neighbor]?.item?.provider == AUTOPLAY)
        if (!QueueDragMath.canStep(from, to, order.size, headingAt, local, blocksOrdered, different)) return null
        // Build a candidate order only when the action is actually performed.
        return perform@{
            if (dragOrder != null) return@perform false
            val swapped = QueueDragMath.swap(order, key, neighbor, HEADING_NEXT,
                canLeaveQueue = local, block = blockOf(byKey)) ?: return@perform false
            onDragStarted(key)
            dragOrder = swapped
            onDragStopped(key)
            true
        }
    }
    if (confirmClear) com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.clear_queue)) },
        text = { Text(stringResource(R.string.immersive_queue_clear_confirm)) },
        confirmButton = { TextButton(onClick = { confirmClear = false; SongPlayer.clearQueue() }) { Text(stringResource(R.string.clear_queue)) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
    val startPad = Immersive.Gutter + contentPadding.calculateStartPadding(direction)
    val contextRoute = contextRouteOf(SongPlayer.nowPlaying.value.contextUri, contextName)
    Box(modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { gate.height = it.height.toFloat() }
                .pointerInput(gate) {
                    // Where the finger is, seen before the rows take it (nothing is consumed).
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull()?.let { gate.y = it.position.y }
                    }
                }
                .nestedScroll(keepScroll)
                .fadingEdges(),
            contentPadding = PaddingValues(
                start = startPad,
                top = topPad,
                end = Immersive.Gutter + contentPadding.calculateEndPadding(direction),
                bottom = bottomPad,
            ),
        ) {
            item(key = "header") {
                QueueHeader(
                    shuffle = fullBleedState?.let { it.shuffle || it.smart } ?: shuffle,
                    repeatMode = fullBleedState?.repeatMode ?: repeatMode,
                    onShuffle = fullBleedActions?.toggleShuffle ?: {
                        SongPlayer.setShuffle(!shuffle)
                        song.shuffle.value = !shuffle
                    },
                    onRepeat = fullBleedActions?.cycleRepeat ?: { SongPlayer.cycleRepeat() },
                    smart = fullBleedState?.smart == true,
                    announceMode = fullBleedState != null,
                    // Reshuffle: only while shuffle is on and it is not the smart one, which picks its own songs.
                    onReshuffle = { SongPlayer.reshuffle() }.takeIf {
                        (fullBleedState?.let { it.shuffle && !it.smart } ?: shuffle) && order.isNotEmpty()
                    },
                    selecting = selecting,
                    onSelect = {
                        Haptics.toggle(!selecting)
                        selecting = !selecting
                        picked.clear()
                    }.takeIf { byKey.isNotEmpty() || selecting },
                )
            }
            // Hidden while songs are being picked: the bar at the foot has that selection's own actions.
            if (!selecting && (hasCurrent || order.isNotEmpty())) item(key = "queue-tools", contentType = "queue:tools") {
                com.music.spotui.ui.immersive.queue.QueueToolsRow(queue, Modifier.padding(top = 4.dp))
            }
            if (com.music.spotui.extensions.CuratedAppearance.listeningWidgets) item(key = "curated-listening-tools") {
                com.music.spotui.ui.screens.CuratedListeningWidgets(queue)
            }
            if (hasCurrent) {
                item(key = "heading-now") {
                    QueueHeading(
                        title = stringResource(if (editorial) R.string.edition_queue_now else R.string.immersive_queue_now_playing),
                        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp).then(queueMotion(reduceMotion, fluid)),
                        editorial = editorial,
                    )
                }
                item(key = "now-playing") {
                    QueueRow(
                        title = song.title.value.ifBlank { current?.title.orEmpty() },
                        artist = song.singer.value.ifBlank { current?.singer.orEmpty() },
                        cover = song.coverUri.value.ifBlank { current?.coverUri.orEmpty() },
                        isCurrent = true,
                        explicit = current?.explicit == true,
                        // The row is the queue's own entry for the song playing: a tap plays it again
                        // from its start, as a tap on any other row plays that one from its start.
                        onClick = {
                            SongPlayer.seekTo(0)
                            if (!song.playingState.value) SongPlayer.play()
                        },
                        onLongClick = { menuSong = nowPlayingSong(playerViewModel) },
                        plate = if (editorial) Immersive.Text.copy(alpha = 0.06f) else null,
                        modifier = queueMotion(reduceMotion, fluid).then(
                            if (editorial) Modifier.clip(RoundedCornerShape(14.dp)).background(Immersive.Text.copy(alpha = 0.06f))
                            else Modifier,
                        ),
                    )
                }
            }
            // Not a place a row can go: the queued rows are under it.
            if (queuedKeys.isNotEmpty()) {
                item(key = "heading-queued", contentType = "queue:heading") {
                    QueueHeading(
                        title = com.music.spotui.ui.screens.CuratedManualQueueTitle(
                            stringResource(if (editorial) R.string.edition_queue_your_queue else R.string.next_in_queue),
                            queuedKeys.size,
                        ),
                        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp).then(queueMotion(reduceMotion, fluid)),
                        editorial = editorial,
                    ) {
                        Text(
                            text = stringResource(R.string.clear_queue),
                            style = Immersive.Subhead,
                            color = Immersive.TextSecondary,
                            modifier = Modifier
                                .immersiveClickable(onClick = { confirmClear = true }, pressedScale = 0.92f)
                                .immersiveGlassPlate(CircleShape, fill = Immersive.Text.copy(alpha = 0.08f))
                                .padding(horizontal = 11.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            // The queued rows, the context's heading and its rows: one list, so a row passing the
            // heading only changes places with it (and so changes part). Autoplay's songs come under a
            // heading of their own, a plain item: no Spotify song crosses it (QueueDragMath.swap).
            // A mixed queue can return from Autoplay to an ordinary song. Keep the
            // provider boundaries, even with the plain 13 headings and typography.
            val startsWithAutoplay = setlist.firstOrNull()?.autoplay == true
            val separateContext = editorial || startsWithAutoplay
            val rowItem: @Composable LazyItemScope.(String) -> Unit = rowItem@{ k ->
                if (k == HEADING_NEXT) {
                    // A place the dragged row swaps with (it then changes part), never dragged itself.
                    ReorderableItem(reorder, key = k, animateItemModifier = queueMotion(reduceMotion, fluid)) {
                        QueueHeading(
                            title = when {
                                startsWithAutoplay -> stringResource(R.string.queue_autoplay_heading)
                                editorial -> stringResource(R.string.next_up)
                                contextName.isNotBlank() -> stringResource(R.string.next_from, contextName)
                                else -> stringResource(R.string.next_up)
                            },
                            modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
                            editorial = editorial,
                            // The list the queue comes from, when the queue knows its page: its name
                            // is the way into it.
                            onClick = contextRoute?.takeUnless { separateContext }?.let { { openRoute(it) } },
                            linkLabel = contextName.takeIf { !separateContext && contextRoute != null }
                                ?.let { stringResource(R.string.immersive_queue_open_context, it) },
                        ) {
                            // A link to the current context is useful, but is not the
                            // provenance of an unknown next track or an Autoplay run.
                            if (separateContext && contextRoute != null && contextName.isNotBlank()) Text(
                                text = contextName,
                                color = Immersive.TextSecondary,
                                style = Immersive.Subhead,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .clip(CircleShape)
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = stringResource(R.string.immersive_queue_open_context, contextName),
                                    ) { openRoute(contextRoute) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    return@rowItem
                }
                val row = byKey[k] ?: return@rowItem
                ReorderableItem(reorder, key = k, animateItemModifier = queueMotion(reduceMotion, fluid)) { dragging ->
                    QueueEntry(row, removed, next = k == nextKey, dragging, dimmed = reorder.isAnyItemDragging && !dragging,
                        moveEarlier = accessibilityMove(k, -1), moveLater = accessibilityMove(k, 1),
                        handle = Modifier.draggableHandle(onDragStarted = { onDragStarted(k) }, onDragStopped = { onDragStopped(k) }),
                        selecting = selecting, picked = k in picked,
                        onPick = { if (k in picked) picked -= k else picked += k })
                }
            }
            // A heading and a queue row are two different rows: their own content types keep the list
            // from rebuilding the rows below a heading when the drag passes it.
            if (setlist.isNotEmpty()) {
                items(
                    items = order.subList(0, setlist.first().start),
                    key = { it },
                    contentType = { k -> if (k == HEADING_NEXT) "queue:heading" else "queue:row" },
                ) { k -> rowItem(k) }
                setlist.forEachIndexed { index, run ->
                    if (index != 0) item(key = run.headingKey(order), contentType = "queue:heading") {
                        QueueHeading(
                            title = stringResource(if (run.autoplay) R.string.queue_autoplay_heading else R.string.next_up),
                            modifier = Modifier.padding(top = 16.dp, bottom = 6.dp).then(queueMotion(reduceMotion, fluid)),
                            editorial = editorial,
                        )
                    }
                    items(items = order.subList(run.start, run.end), key = { it }, contentType = { "queue:row" }) { k -> rowItem(k) }
                }
            } else {
                items(
                    items = order,
                    key = { it },
                    contentType = { k -> if (k == HEADING_NEXT) "queue:heading" else "queue:row" },
                ) { k -> rowItem(k) }
            }
            if (!hasCurrent && order.isEmpty()) {
                item(key = "empty", contentType = "queue:empty") {
                    Text(
                        text = stringResource(R.string.immersive_queue_empty),
                        style = Immersive.Body,
                        color = Immersive.TextSecondary,
                        modifier = Modifier.padding(top = 32.dp),
                    )
                }
            }
        }

    // The selection's actions, at the foot of the queue while songs are being picked.
    AnimatedVisibility(
        visible = selecting,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = footBarEnter(reduceMotion),
        exit = footBarExit(reduceMotion),
    ) {
        val selectedRows = picked.mapNotNull { k -> if (k in liveKeys) byKey[k] else null }
        QueueSelectionBar(
            count = selectedRows.size,
            onPlayNext = {
                // Last first: each goes in front of the one before, so they keep the queue's order.
                selectedRows.sortedBy { positions[it.key] }.asReversed().forEach { CollectionQueue.playNext(it.item) }
                picked.clear(); selecting = false
            },
            onRemove = {
                val gone = selectedRows.map { it.key }
                removed += gone
                CollectionQueue.removeAll(selectedRows.sortedBy { positions[it.key] }.map { it.item }) { removed -= gone.toSet() }
                picked.clear(); selecting = false
            },
            modifier = Modifier
                .padding(bottom = contentPadding.calculateBottomPadding() + 12.dp, start = startPad, end = Immersive.Gutter)
                .onSizeChanged { selectionHeight = with(density) { it.height.toDp() } },
        )
    }
    // The menu a held row opens: the player's own song menu, over the queue.
    menuSong?.let { held ->
        com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheetCore(
            song = held,
            navigate = { route -> openRoute(route) },
            context = context,
            onDismiss = { menuSong = null },
            nowPlaying = true,
        )
    }
    }
}

/** One queue row: [index] in the flat list (queued rows, then the context's), [key] stable across moves. */
private data class QRow(val key: String, val item: SongPlayer.QueueItem, val queued: Boolean, val index: Int)

private const val SLOW_REPORT_MS = 3_000L
/** The carried row's veil: light, so it reads as lifted without a dark box over the cover's colours. */
private val CARRIED_ROW: Color get() = Immersive.Text.copy(alpha = 0.14f)
/** While a row is carried the others fade to this: what it passes over stays faint under it. */
private const val DIMMED_ALPHA = 0.4f

/**
 * Auto-scroll at the list's edges, held back until the finger goes toward one: from where the drag
 * started, at least [slop] down in the lower half of the list (it then scrolls down) or up in the
 * upper half. [y] is the finger in the list, [height] the list's.
 */
private class EdgeScrollGate {
    var y = 0f
    var height = 0f
    var slop = 0f
    private var startY = 0f
    fun begin() { startY = y }
    fun allows(): Boolean {
        val moved = y - startY
        return if (y > height / 2) moved > slop else moved < -slop
    }
}
private const val HEADING_NEXT = "heading-next"

/** Autoplay's songs (Spotify adds them after the context's) and the context's: blocks no Spotify song leaves. */
private fun blockOf(rows: Map<String, QRow>): (String) -> Int = { k -> if (rows[k]?.item?.provider == AUTOPLAY) 1 else 0 }

private const val AUTOPLAY = "autoplay"

/** The panel's flat order of keys: the queued rows, the context's heading (when it has rows), its rows. */
private fun flatOrder(rows: List<QRow>): List<String> {
    val next = rows.filter { !it.queued }.map { it.key }
    return rows.filter { it.queued }.map { it.key } + (if (next.isEmpty()) emptyList() else listOf(HEADING_NEXT)) + next
}

// Spotify can replace a row ID when moving it between sections. Only for the *order
// acknowledgement* tolerate those replacement IDs. Selection always uses exact IDs.
private val SongPlayer.QueueItem.reportId: String
    get() = if (provider == SongPlayer.LOCAL) uid else uri

private val SongPlayer.EngineQueue.playingId: String?
    get() = currentUid.takeIf { it.isNotBlank() } ?: current?.url

private fun queueRows(queue: SongPlayer.EngineQueue): List<QRow> {
    val all = queue.queued + queue.nextUp
    val keys = QueueDragMath.rowKeys(all, { it.uri }, { it.uid })
    return all.mapIndexed { i, item -> QRow(keys[i], item, i < queue.queued.size, i) }
}

/**
 * One upcoming row: swiped right to play next or left out of the queue, dragged by its handle
 * ([handle]) to move it. [next] is the row this song plays after, which has nowhere sooner to go.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueEntry(
    row: QRow, removed: SnapshotStateList<String>, next: Boolean, dragging: Boolean, dimmed: Boolean,
    moveEarlier: (() -> Boolean)?, moveLater: (() -> Boolean)?, handle: Modifier,
    selecting: Boolean = false, picked: Boolean = false, onPick: () -> Unit = {},
) {
    val item = row.item
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val scope = rememberCoroutineScope()
    // 0 in place, 1 gone: the row leaves the way it was pushed, and only then do the others close up.
    val leaving = remember { Animatable(0f) }
    fun drop() {
        // Once: a dismissal can be asked for twice by one swipe.
        if (row.key !in removed) {
            removed += row.key
            CollectionQueue.removeAll(listOf(item)) { removed -= row.key }
        }
    }
    val remove = {
        if (reduce) drop()
        else if (!leaving.isRunning) scope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Scrolled away or closed meanwhile: the song is taken out all the same.
            try { leaving.animateTo(1f, tween(QUEUE_LEAVE_MS, easing = FastOutLinearInEasing)) } finally { drop() }
        }
        true
    }
    val playNext = { CollectionQueue.playNext(item); true }
    // The swipe's state is made once and keeps its first callback: it must act on the row as it is now.
    val removeNow by rememberUpdatedState(remove)
    val playNextNow by rememberUpdatedState(playNext)
    val removeLabel = stringResource(R.string.immersive_queue_remove)
    val nextLabel = stringResource(R.string.immersive_queue_play_next)
    val earlierLabel = stringResource(R.string.immersive_queue_move_earlier)
    val laterLabel = stringResource(R.string.immersive_queue_move_later)
    val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
        when (value) {
            // The row springs back rather than staying dismissed: CollectionQueue.playNext shows the
            // new order at once, and a row left in the dismissed state would be drawn as gone
            // through the reports of the order before the move.
            SwipeToDismissBoxValue.StartToEnd -> { playNextNow(); false }
            // Hidden at once by its key; the swipe itself is not kept, or Undo would bring the row
            // back already swiped away.
            SwipeToDismissBoxValue.EndToStart -> { removeNow(); false }
            SwipeToDismissBoxValue.Settled -> false
        }
    })
    // Carried: a light veil, and the other rows faded, so the titles it passes over do not read
    // through it (seen in a recording, 04/11 19:10). An opaque dark card instead looked like a box
    // dragged along, and lingered after the drop (reported): both go in 160 ms.
    val fluid = com.music.spotui.ui.look.rememberFluidMotion()
    val lift = if (fluid) animateFloatAsState(
        if (dragging) 1.025f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.92f, stiffness = 660f, visibilityThreshold = 0.0005f),
        label = "queueLift",
    ) else null
    val veil by animateColorAsState(
        if (dragging) CARRIED_ROW else Color.Transparent,
        if (reduce) snap() else tween(if (dragging) 90 else 160), label = "veil",
    )
    val alpha by animateFloatAsState(if (dimmed) DIMMED_ALPHA else 1f, if (reduce) snap() else tween(160), label = "dim")
    // One tick as the swipe goes far enough to count, so letting go holds no surprise.
    LaunchedEffect(dismiss) {
        snapshotFlow { dismiss.targetValue }.drop(1).collect { if (it != SwipeToDismissBoxValue.Settled) Haptics.arm() }
    }
    val away = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    SwipeToDismissBox(
        state = dismiss,
        enableDismissFromStartToEnd = !next,
        enableDismissFromEndToStart = true,
        // No swipe while the row is carried, or while rows are being picked.
        gesturesEnabled = !dragging && !selecting,
        modifier = Modifier
            .graphicsLayer {
                val gone = leaving.value
                this.alpha = alpha * (1f - gone)
                translationX = away * size.width * gone
                scaleX = lift?.value ?: 1f
                scaleY = scaleX
            }
            // In the hand the row is a pane of glass: the veil, and the light along its edge.
            .then(if (dragging) Modifier.glassRim(RoundedCornerShape(14.dp)) else Modifier)
            .clip(RoundedCornerShape(14.dp))
            .background(veil),
        backgroundContent = {
            // Drawn only while swiping: the row is transparent, so at rest this × showed
            // through behind the drag handle.
            val dir = dismiss.dismissDirection
            if (dir != SwipeToDismissBoxValue.Settled) {
                // On the side the row has moved away from, and saying what that gesture will do.
                val removing = dir == SwipeToDismissBoxValue.EndToStart
                val armed = dismiss.targetValue != SwipeToDismissBoxValue.Settled
                val swell = animateFloatAsState(
                    if (armed) 1f else 0.78f, if (reduce) snap() else ImmersiveMotion.glassSpring(), label = "queueSwipe",
                )
                Box(
                    Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    contentAlignment = if (removing) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Icon(
                        if (removing) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.PlaylistPlay,
                        contentDescription = stringResource(if (removing) R.string.immersive_queue_remove else R.string.immersive_queue_play_next),
                        tint = when {
                            !armed -> Immersive.TextSecondary
                            removing -> Immersive.Destructive
                            else -> Immersive.Text
                        },
                        modifier = Modifier
                            .graphicsLayer { scaleX = swell.value; scaleY = scaleX }
                            .immersiveGlassPlate(CircleShape, fill = Immersive.Text.copy(alpha = 0.10f))
                            .padding(8.dp).size(22.dp),
                    )
                }
            }
        },
    ) {
        QueueRow(
            title = item.song.title,
            artist = item.song.singer,
            cover = item.song.coverUri,
            isCurrent = false,
            explicit = item.song.explicit,
            modifier = Modifier.semantics {
                if (selecting) {
                    // A tick box while picking: TalkBack reads it as one, ticked or not.
                    role = Role.Checkbox
                    toggleableState = androidx.compose.ui.state.ToggleableState(picked)
                } else customActions = buildList {
                    if (!next) add(CustomAccessibilityAction(nextLabel, playNext))
                    add(CustomAccessibilityAction(removeLabel, remove))
                    moveEarlier?.let { add(CustomAccessibilityAction(earlierLabel, it)) }
                    moveLater?.let { add(CustomAccessibilityAction(laterLabel, it)) }
                }
            },
            onClick = if (selecting) onPick else ({ SongPlayer.skipTo(item) }),
            handle = {
                if (selecting) Icon(
                    if (picked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (picked) Immersive.Accent else Immersive.TextSecondary,
                    modifier = Modifier.size(40.dp).padding(8.dp),
                ) else Icon(
                    Icons.Rounded.DragHandle,
                    contentDescription = null,
                    tint = if (fluid && dragging) Immersive.AccentInk else Immersive.TextSecondary,
                    modifier = handle.size(40.dp).padding(8.dp),
                )
            },
        )
    }
}

@Composable
internal fun QueueHeader(
    shuffle: Boolean,
    repeatMode: Int,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    smart: Boolean = false,
    announceMode: Boolean = false,
    /** Deals the songs after this one again; null hides the button (shuffle off, or smart shuffle). */
    onReshuffle: (() -> Unit)? = null,
    selecting: Boolean = false,
    /** Starts or ends picking songs; null hides the button (nothing in the queue to pick). */
    onSelect: (() -> Unit)? = null,
) {
    val shuffleState = stringResource(when {
        smart -> R.string.smart_shuffle_title
        shuffle -> R.string.immersive_player_shuffle_on
        else -> R.string.immersive_player_shuffle_off
    })
    val repeatState = stringResource(when (repeatMode) {
        ImmersiveRepeat.ONE -> R.string.immersive_player_repeat_one
        ImmersiveRepeat.ONCE -> R.string.immersive_player_repeat_once
        ImmersiveRepeat.ALL -> R.string.immersive_player_repeat_all
        else -> R.string.immersive_player_repeat_off
    })
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.immersive_queue_title),
            style = Immersive.Title,
            modifier = Modifier.weight(1f),
        )
        if (onSelect != null) {
            ImmersiveToggleChip(
                Icons.Rounded.Checklist,
                stringResource(if (selecting) R.string.immersive_queue_select_done else R.string.immersive_queue_select),
                selecting,
                onSelect,
            )
            Spacer(Modifier.width(8.dp))
        }
        if (onReshuffle != null) {
            ImmersiveToggleChip(Icons.Rounded.Autorenew, stringResource(R.string.immersive_queue_reshuffle), false, onReshuffle)
            Spacer(Modifier.width(8.dp))
        }
        ImmersiveToggleChip(
            if (smart) Icons.Rounded.AutoAwesome else Icons.Rounded.Shuffle,
            stringResource(R.string.immersive_queue_shuffle),
            shuffle,
            onShuffle,
            modifier = if (announceMode) Modifier.semantics { stateDescription = shuffleState } else Modifier,
        )
        Spacer(Modifier.width(8.dp))
        ImmersiveToggleChip(
            when (repeatMode) {
                ImmersiveRepeat.ONE -> Icons.Rounded.RepeatOne
                ImmersiveRepeat.ONCE -> RepeatIcons.once
                else -> Icons.Rounded.Repeat
            },
            stringResource(R.string.immersive_queue_repeat),
            repeatMode != ImmersiveRepeat.OFF,
            onRepeat,
            modifier = if (announceMode) Modifier.semantics { stateDescription = repeatState } else Modifier,
        )
    }
}

/**
 * The bar at the foot of the queue while songs are being picked: how many, then Play next and
 * Remove. Both are off until at least one song is ticked.
 */
@Composable
private fun QueueSelectionBar(count: Int, onPlayNext: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val enabled = count > 0
    Row(
        modifier
            .fillMaxWidth()
            // Near opaque: the rows go on scrolling under it, and its words have to stay readable.
            .immersiveGlassPlate(RoundedCornerShape(26.dp), fill = Immersive.GlassFill)
            .padding(start = 18.dp, end = 6.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = androidx.compose.ui.res.pluralStringResource(R.plurals.immersive_queue_selected, count, count),
            style = Immersive.BodyStrong,
            color = Immersive.Text,
            modifier = Modifier.weight(1f).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
        )
        TextButton(onClick = onPlayNext, enabled = enabled) {
            Text(stringResource(R.string.immersive_queue_play_next), color = if (enabled) Immersive.Text else Immersive.TextTertiary)
        }
        TextButton(onClick = onRemove, enabled = enabled) {
            Text(stringResource(R.string.immersive_queue_remove_selected), color = if (enabled) Immersive.Destructive else Immersive.TextTertiary)
        }
    }
}

/**
 * A heading over a part of the queue. With [onClick] the whole line is a way into what it names
 * (the queue's own list) and reads as the action [linkLabel] says it is.
 */
@Composable
private fun QueueHeading(
    title: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    linkLabel: String? = null,
    editorial: Boolean = false,
    trailing: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick == null) Modifier
                else Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = com.music.spotui.ui.components.FocusOnlyIndication, role = Role.Button, onClick = onClick)
                    .semantics { if (linkLabel != null) contentDescription = linkLabel },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = if (editorial) Immersive.Subhead.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = 0.6.sp)
                else Immersive.BodyStrong,
            color = if (editorial) Immersive.TextSecondary else Immersive.Text.copy(alpha = 0.75f),
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing()
    }
}

@OptIn(ExperimentalGlideComposeApi::class, ExperimentalFoundationApi::class)
@Composable
private fun QueueRow(
    title: String,
    artist: String,
    cover: String,
    isCurrent: Boolean,
    explicit: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    handle: (@Composable () -> Unit)? = null,
    /** The tint drawn behind the row, if any: the playing title is deepened to read on it. */
    plate: Color? = null,
) {
    // What TalkBack says of the row that is playing, in place of the level meter's own name.
    val nowPlaying = stringResource(R.string.immersive_queue_now_playing)
    val fluid = com.music.spotui.ui.look.rememberFluidMotion()
    Row(
        modifier = modifier
            .fillMaxWidth()
            // As tall as its two lines ask for: at a large text size both stay whole.
            .heightIn(min = Immersive.RowHeight)
            .clip(Immersive.CoverMedium)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = if (fluid) QUEUE_PRESS else com.music.spotui.ui.components.FocusOnlyIndication,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics {
                if (isCurrent) {
                    selected = true
                    stateDescription = nowPlaying
                }
            }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!com.music.spotui.ui.screens.curatedTextFirstQueue()) {
            GlideImage(
                model = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(Immersive.CoverSmall)
                    .background(Immersive.Text.copy(alpha = 0.08f)),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                text = title,
                style = Immersive.Body,
                color = when {
                    !isCurrent -> Immersive.Text
                    // On the plate the page's ink measures under 4.5:1 in light: measure it on the plate itself.
                    plate != null -> Immersive.inkOn(Immersive.Accent, plate.compositeOver(Immersive.Page))
                    else -> Immersive.AccentInk
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (explicit) {
                    ExplicitBadge()
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = artist,
                    style = Immersive.Subhead,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (handle != null) handle()
        if (isCurrent) {
            Spacer(Modifier.width(10.dp))
            // The row's own state says this to TalkBack (see above): the meter is drawn only.
            Icon(
                Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = Immersive.Accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
