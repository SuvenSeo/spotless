/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.RequestBuilderTransform
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.data.art.Artwork
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Haptics
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.look.rememberReduceMotion
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How far a song is pulled aside before letting go changes it. */
internal val TRACK_SWIPE_THRESHOLD = 64.dp

/** How far ahead a release is read: a short quick flick counts for where it was going. */
private const val PROJECTED_SECONDS = 0.14f

/** A flick this small (a share of the threshold) is a slip of the finger, however fast it was. */
private const val LEAST_PULL = 0.15f

/** Where a pull with nothing on the other side stops giving (a share of the width). */
private const val RUBBER_SHARE = 0.32f

/** How long the landed cover waits for the engine to name the new song before it goes back. */
private const val SONG_WAIT_MS = 1_600L

/** How long the landed cover stays over the new one, which is still being decoded at full size. */
private const val COVER_HOLD_MS = 260L

/** What letting go does: 1 the next song, -1 the one before, 0 stays. */
internal fun trackSwipeDecision(dragged: Float, velocity: Float, threshold: Float): Int {
    if (!dragged.isFinite() || threshold <= 0f || abs(dragged) < threshold * LEAST_PULL) return 0
    val projected = dragged + (velocity.takeIf { it.isFinite() } ?: 0f) * PROJECTED_SECONDS
    return when {
        dragged < 0f && projected <= -threshold -> 1
        dragged > 0f && projected >= threshold -> -1
        else -> 0
    }
}

/** How far the cover moves for a pull of [dragged]: with the finger, or on rubber when there is no song there. */
internal fun trackSwipeTravel(dragged: Float, width: Float, hasNeighbour: Boolean): Float {
    if (!dragged.isFinite() || width <= 0f) return 0f
    if (hasNeighbour) return dragged.coerceIn(-width, width)
    val limit = width * RUBBER_SHARE
    val pull = abs(dragged)
    val moved = limit * (1f - 1f / (pull * 0.55f / limit + 1f))
    return if (dragged < 0f) -moved else moved
}

/**
 * A song held by its cover, shared by the mini player and every full player. The cover and the
 * title go with the finger and the neighbouring song's cover comes in beside it; letting go either
 * lands that song or lets this one spring back. Everything here is read while drawing.
 */
@Stable
internal class TrackSwipe(private val scope: CoroutineScope) {
    /** How far the song is pulled aside (px). */
    var offset by mutableFloatStateOf(0f)
        private set

    /** The side the neighbour comes in from: 1 the next song, -1 the one before, 0 none is shown. */
    var side by mutableIntStateOf(0)
        private set

    /** The neighbouring song, kept as it was when it came in: the queue moves on under it. */
    var peek by mutableStateOf<SongsModel?>(null)
        private set

    /** The landed neighbour lies over the new song's own cover until that one is there. */
    private var cover by mutableFloatStateOf(0f)

    /** The new song's words coming in after the change. */
    private var words by mutableFloatStateOf(1f)

    /** The width of what slides, when it is less than what is touched (the mini player's cover and words). */
    var stageWidth = 0

    /** Air between this cover and the next one. */
    var gap = 0f

    internal var reduce = false
    internal var neighbour: (Int) -> SongsModel? = { null }
    internal var song: () -> Any = { Unit }

    private var width = 0f
    private var dragged = 0f
    private var felt = false
    private var job: Job? = null
    private var owed: (() -> Unit)? = null
    /** The change was made and its landing is not over: the cover still stands aside, with no finger on it. */
    private var landed = false

    fun start(touchedWidth: Int) {
        val landing = owed != null || landed
        job?.cancel()
        settleDebt()
        cover = 0f
        words = 1f
        if (landing) {
            // A new pull starts from the new song at rest, or a touch back would count as another skip.
            landed = false
            offset = 0f
            side = 0
            peek = null
        }
        width = (if (stageWidth > 0) stageWidth else touchedWidth) + gap
        dragged = offset
        felt = false
    }

    fun move(dx: Float, threshold: Float) {
        dragged += dx
        val toward = if (dragged < 0f) 1 else if (dragged > 0f) -1 else side
        if (toward != side) {
            peek = neighbour(toward)
            side = toward
        }
        if (!reduce) offset = trackSwipeTravel(dragged, width, peek != null)
        // One cue for the whole pull: crossing back and over again does not tick again.
        if (!felt && abs(dragged) >= threshold) {
            felt = true
            Haptics.arm()
        }
    }

    fun release(velocity: Float, threshold: Float, next: () -> Unit, previous: () -> Unit) {
        val decision = trackSwipeDecision(dragged, velocity, threshold)
        if (decision == 0) return back(velocity)
        if (!felt) Haptics.arm()
        val change = { Haptics.withoutTransportClick { if (decision == 1) next() else previous() } }
        if (reduce || peek == null || width <= 0f) {
            change()
            return back(velocity)
        }
        owed = change
        val before = song()
        job = scope.launch {
            val limit = width
            Animatable(offset).animateTo(
                -decision * limit,
                spring(dampingRatio = 1f, stiffness = 620f, visibilityThreshold = 1f),
                initialVelocity = velocity.coerceIn(-12f * limit, 12f * limit),
            ) { offset = value.coerceIn(-limit, limit) }
            settleDebt()
            landed = true
            val changed = withTimeoutOrNull(SONG_WAIT_MS) { snapshotFlow { song() }.first { it != before } } != null
            if (!changed) {
                landed = false
                return@launch springBack(0f)
            }
            // The new song's own cover is at rest under the one that came in: it takes over in a fade.
            cover = 1f
            words = 0f
            offset = 0f
            launch { Animatable(0f).animateTo(1f, tween(220)) { words = value } }
            delay(COVER_HOLD_MS)
            Animatable(1f).animateTo(0f, tween(180)) { cover = value }
            clear()
        }
    }

    fun cancel() = back(0f)

    /** A change promised by a release is made even when its slide is cut short. */
    fun settleDebt() {
        val due = owed ?: return
        owed = null
        due()
    }

    private fun back(velocity: Float) {
        job?.cancel()
        if (offset == 0f) return clear()
        job = scope.launch { springBack(velocity) }
    }

    private suspend fun springBack(velocity: Float) {
        Animatable(offset).animateTo(
            0f, spring(dampingRatio = 0.86f, stiffness = 480f, visibilityThreshold = 0.5f),
            initialVelocity = velocity.coerceIn(-6f * width, 6f * width),
        ) { offset = value }
        clear()
    }

    private fun clear() {
        landed = false
        offset = 0f
        cover = 0f
        words = 1f
        side = 0
        peek = null
    }

    /** Where the neighbour's cover is drawn (px from this one's place). */
    fun peekOffset(): Float = if (cover > 0f) 0f else offset + side * width

    fun peekAlpha(): Float = if (cover > 0f) cover else 1f

    /** The song's words fade as they are pulled away, and the new ones come in. */
    fun wordsAlpha(): Float =
        words * if (width <= 0f || offset == 0f) 1f else (1f - abs(offset) / width * 1.25f).coerceIn(0f, 1f)
}

/** [song] is what is on screen now; its change is what a landed swipe waits for. */
@Composable
internal fun rememberTrackSwipe(song: () -> Any): TrackSwipe {
    val scope = rememberCoroutineScope()
    val swipe = remember { TrackSwipe(scope) }
    val reduce = rememberReduceMotion()
    val next = remember {
        derivedStateOf {
            val queue = SongPlayer.engineQueue.value
            (queue.queued.asSequence() + queue.nextUp.asSequence()).firstOrNull { it.song.playable }?.song
                ?: SongPlayer.nowPlaying.value.next
        }
    }
    val current by rememberUpdatedState(song)
    SideEffect {
        swipe.reduce = reduce
        swipe.song = { current() }
        swipe.neighbour = { side ->
            // Past its first seconds a song is started again rather than left for the one before.
            if (side == 1) next.value
            else SongPlayer.nowPlaying.value.prev?.takeIf { SongPlayer.getCurrentPosition() <= 3_000L }
        }
    }
    DisposableEffect(swipe) { onDispose { swipe.settleDebt() } }
    return swipe
}

/**
 * A swipe along the cover changes track: to the left the next song, to the right the previous one.
 * Only a mostly sideways move is taken (and consumed); a vertical one is left untouched for
 * [dragToClose] and a tap for the cover's click. Off while [enabled] is false (the cover is the
 * header's thumbnail under an open panel). [direction] is -1 where the next song waits on the left
 * (Studio's sleeves in a right-to-left language): the pull is then read the other way round.
 */
@Composable
internal fun Modifier.swipeToChangeTrack(enabled: Boolean, actions: ImmersivePlayerActions, swipe: TrackSwipe, direction: Int = 1): Modifier {
    val on by rememberUpdatedState(enabled)
    val current by rememberUpdatedState(actions)
    return pointerInput(swipe, direction) {
        val threshold = TRACK_SWIPE_THRESHOLD.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!on) return@awaitEachGesture
            val slopped = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                val moved = change.position - down.position
                if (abs(moved.x) > abs(moved.y)) change.consume()
            } ?: return@awaitEachGesture
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            tracker.addPointerInputChange(slopped)
            swipe.start(size.width)
            swipe.move(pastSlop((slopped.position - down.position).x, viewConfiguration.touchSlop) * direction, threshold)
            var finished = false
            try {
                finished = drag(slopped.id) { change ->
                    tracker.addPointerInputChange(change)
                    swipe.move(change.positionChange().x * direction, threshold)
                    change.consume()
                }
            } finally {
                if (finished) swipe.release(tracker.calculateVelocity().x * direction, threshold, { current.next() }, { current.previous() })
                else swipe.cancel()
            }
        }
    }
}

/** The pull without the few pixels that told it from a tap: the cover starts from rest, not with a hop. */
internal fun pastSlop(dx: Float, slop: Float): Float = if (dx < 0f) (dx + slop).coerceAtMost(0f) else (dx - slop).coerceAtLeast(0f)

/** This song's artwork ([content]) going aside with the finger, the neighbouring song's coming in beside it. */
@Composable
internal fun BoxScope.TrackSwipeStage(
    swipe: TrackSwipe,
    contentScale: ContentScale = ContentScale.Crop,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(Modifier.matchParentSize().graphicsLayer { translationX = swipe.offset }, content = content)
    if (swipe.side != 0 && swipe.peek != null) Box(
        Modifier.matchParentSize().graphicsLayer {
            translationX = swipe.peekOffset()
            alpha = swipe.peekAlpha()
        },
    ) { TrackPeekCover(swipe.peek, contentScale) }
}

private val PeekRequest: RequestBuilderTransform<Drawable> = { it.override(640) }

/** The neighbouring song's cover, at the size the app keeps every cover in. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
internal fun TrackPeekCover(song: SongsModel?, contentScale: ContentScale = ContentScale.Crop, modifier: Modifier = Modifier.fillMaxSize()) {
    GlideImage(
        model = song?.coverUri?.takeIf { it.isNotBlank() }?.let { Artwork.cover(null, it) },
        contentDescription = null,
        contentScale = contentScale,
        loading = placeholder(R.drawable.placeholder),
        failure = placeholder(R.drawable.placeholder),
        modifier = modifier,
        requestBuilderTransform = PeekRequest,
    )
}
