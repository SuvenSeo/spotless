/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * app/src/main/java/com/music/bitchord/ui/components/MiniPlayer.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 *
 * Changes: the 56dp capsule (radius 28) with cover, credits, play/pause and next, a swipe along
 * it to change track and a pull up to open the player. The dock and the
 * loading/locked states of a shared session are left out; the capsule is the Immersive glass
 * (immersiveGlassSurface: Liquid Glass or frost).
 */
package com.music.spotui.ui.immersive.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.data.art.Artwork
import com.music.spotui.ui.immersive.studioMusicPlayerActive
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.pressScale
import com.music.spotui.ui.components.titleMarquee
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.LocalMiniDock
import com.music.spotui.ui.immersive.shell.immersiveBrowsingChromeSurface
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val GLYPH_SLOT = 40.dp
private val GLYPH_SIZE = 32.dp
private val ART_CORNER = 8.dp
private val MINI_HEIGHT = 56.dp

/** How far the capsule travels as it arrives and as it leaves: enough to read as a rise, not a hop. */
private val MINI_RISE = 16.dp

/**
 * The floating capsule over the pages: cover, title and artist, play/pause and next. A tap (or a
 * pull up) opens the player ([PlayerSheet.show]); a swipe along it changes track. It fades and
 * rises in over the tab bar when a song starts, and fades and sinks when playback stops, taking
 * its room with it. Give it the horizontal margin and the room above the tab bar through
 * [modifier]; it fills the width it is given. Inside the phone's one dock ([LocalMiniDock]) the
 * dock draws the glass, and Next steps aside while the dock is parted (a swipe still changes track).
 */
@OptIn(ExperimentalGlideComposeApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ImmersiveMiniPlayer(modifier: Modifier = Modifier) {
    val vm: PlayerViewModel = viewModel()
    // A crossfade: the words stay the outgoing song's until half way (see SongBlend).
    val blend = com.music.spotui.ui.components.rememberSongBlend()
    val outgoing = blend?.takeIf { it.outgoingWords }?.song
    val title = outgoing?.title ?: vm.currentSongTitle.value
    val singer = outgoing?.artist ?: vm.currentSongSinger.value
    val cover = vm.currentSongCoverUri.value
    val studioActive = studioMusicPlayerActive()
    val playing = vm.currentSongPlayingState.value
    val adPlaying = SongPlayer.adPlaying
    val buffering = SongPlayer.isBuffering
    val playbackRequested = SongPlayer.playbackRequested
    val shape = RoundedCornerShape(MINI_HEIGHT / 2)
    val capsuleSource = remember { MutableInteractionSource() }

    // Arrives and leaves the way the Classic mini player does: a fade behind a short rise,
    // with the room it takes above the tab bar opening and closing with it, so the bar slides
    // instead of jumping when a song starts or stops. Gone, it is not composed at all and the
    // bar sits back at the screen's edge (the chrome lays out only what it is given).
    val reduceMotion = rememberReduceMotion()
    val rise = with(LocalDensity.current) { MINI_RISE.roundToPx() }
    AnimatedVisibility(
        visible = title.isNotBlank(),
        enter = ImmersiveMotion.miniPlayerEnter(reduceMotion, rise),
        exit = ImmersiveMotion.miniPlayerExit(reduceMotion, rise),
    ) {
        val continuity = com.music.spotui.ui.look.rememberFluidMotion() && !reduceMotion
        val anchor = if (continuity) {
            val measured = remember { FluidMiniAnchor() }
            androidx.compose.runtime.DisposableEffect(measured) {
                FluidMiniAnchor.current = measured
                onDispose { if (FluidMiniAnchor.current === measured) FluidMiniAnchor.current = null }
            }
            measured
        } else null
        // Same cover identity as the full player's continuity check, including enhanced artwork fallback.
        val handoffModel = Artwork.cover(null, cover)
        // The song under the finger: it goes aside with a swipe, the next one coming in beside it.
        val swipe = rememberTrackSwipe { "$title|$singer|$cover" }
        val artworkFrame = if (anchor != null) rememberGraphicsLayer() else null
        if (anchor != null && artworkFrame != null) {
            SideEffect {
                anchor.previewArtwork = artworkFrame
                anchor.previewModel = handoffModel
            }
            DisposableEffect(anchor, artworkFrame) {
                onDispose {
                    anchor.movingDock = null
                    anchor.previewArtwork = null
                }
            }
        }
        // One window transform per placement. Both the dock and the default slide use
        // exactly this frame, including while the bottom bar folds on a scroll.
        DisposableEffect(Unit) { onDispose { PlayerSheet.miniTop = 0f } }
        val positionAnchor = Modifier.onGloballyPositioned {
            val bounds = it.boundsInWindow()
            PlayerSheet.miniTop = bounds.top
            anchor?.bar = bounds
        }.miniPlayerGestures(anchor, swipe)
        val coverAnchor = if (anchor == null) Modifier else Modifier.onGloballyPositioned { anchor.cover = it.boundsInWindow() }
        val recordedArt = if (anchor != null && artworkFrame != null) Modifier.recordMiniArtwork(anchor, artworkFrame) else Modifier
        val mini = modifier.semantics { testTagsAsResourceId = true }
            .testTag("spotless_mini_player")
            .fillMaxWidth()
        fun toggleStudioPlayPause() {
            val nowPlaying = vm.currentSongPlayingState.value || SongPlayer.playbackRequested
            if (nowPlaying) SongPlayer.pause() else SongPlayer.play()
            vm.updateSongState(cover, vm.currentSongTitle.value, vm.currentSongSinger.value, !nowPlaying, vm.currentSongId.value, vm.currentSongIndex.value, vm.currentSongAlbum.value)
        }
        if (studioActive) {
            StudioMiniPlayerContent(
                modifier = mini.then(positionAnchor),
                coverModifier = coverAnchor.then(recordedArt),
                swipe = swipe,
                progress = rememberMiniProgress(playing, "$title|$singer|$cover"),
                title = title,
                artist = singer,
                cover = cover,
                playing = playing,
                buffering = buffering,
                playbackRequested = playbackRequested,
                blend = blend,
                textAlpha = { (blend?.wordsAlpha() ?: 1f) * (anchor?.dockedTextAlpha() ?: 1f) },
                onOpen = PlayerSheet::showFromGesture,
                onPrevious = { SongPlayer.previous() },
                onTogglePlayPause = ::toggleStudioPlayPause,
                onNext = SongPlayer::swipeNext,
            )
            return@AnimatedVisibility
        }
        val handoff = anchor?.takeIf { artworkFrame != null }
        // Retire the old controls with the text, not through the new player's material.
        val transportSlot = Modifier.size(GLYPH_SLOT).then(
            if (handoff == null) Modifier else Modifier.graphicsLayer { alpha = handoff.dockedTextAlpha() },
        )
        val previousLabel = stringResource(R.string.immersive_player_previous)
        val nextLabel = stringResource(R.string.immersive_player_next)
        val queueLabel = stringResource(R.string.player_half_show)
        val halfFits = rememberPlayerHalfFits()
        val progress = rememberMiniProgress(playing, "$title|$singer|$cover")
        val dock = LocalMiniDock.current
        val showNext by remember(dock) { derivedStateOf { dock == null || dock.nextShare() > 0.001f } }
        Row(
            modifier = mini.heightIn(min = MINI_HEIGHT)
                .then(positionAnchor)
                .then(
                    when {
                        dock == null -> Modifier.immersiveBrowsingChromeSurface(shape, interactionSource = capsuleSource)
                        // The dock's glass is not this row's to shrink: the row alone answers a press.
                        reduceMotion -> Modifier
                        else -> Modifier.pressScale(capsuleSource, pressedScale = 0.97f)
                    },
                )
                .clickable(
                    interactionSource = capsuleSource,
                    indication = com.music.spotui.ui.components.FocusOnlyIndication,
                    onClickLabel = stringResource(R.string.player_mini_open),
                    role = androidx.compose.ui.semantics.Role.Button,
                ) { PlayerSheet.showFromGesture() }
                .semantics {
                    // The swipe along the capsule, for those who do not see or cannot make it.
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(previousLabel) { SongPlayer.previous(); true },
                        CustomAccessibilityAction(nextLabel) { SongPlayer.swipeNext(); true },
                        CustomAccessibilityAction(queueLabel) { PlayerSheet.showHalf(); true }.takeIf { halfFits },
                    )
                }
                .miniProgressLine(progress) { anchor?.dockedTextAlpha() ?: 1f }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).onSizeChanged { swipe.stageWidth = it.width }.clipToBounds()) {
            Row(
                Modifier.fillMaxWidth().graphicsLayer { translationX = swipe.offset },
                verticalAlignment = Alignment.CenterVertically,
            ) {
            Box(
                Modifier.size(40.dp)
                    .then(coverAnchor)
                    .clip(RoundedCornerShape(ART_CORNER))
                    .then(recordedArt)
                    .background(Immersive.Scrim.copy(alpha = 0.18f)),
            ) {
                GlideImage(
                    model = cover.takeIf { it.isNotBlank() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    loading = placeholder(R.drawable.placeholder),
                    failure = placeholder(R.drawable.placeholder),
                    modifier = Modifier.size(40.dp),
                )
                // The outgoing cover dissolving into this one.
                com.music.spotui.ui.components.SongBlendCover(blend, Modifier.size(40.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)
                .then(if (handoff == null) Modifier else Modifier.clipToBounds())
                .graphicsLayer {
                    alpha = (blend?.wordsAlpha() ?: 1f) * (anchor?.dockedTextAlpha() ?: 1f) * swipe.wordsAlpha()
                    translationX = handoff?.movingDock?.outgoingTextShift() ?: 0f
                }) {
                Text(
                    text = if (adPlaying) stringResource(R.string.immersive_player_ad) else title,
                    // Title and artist set close, as the official mini player: the default line heights left a gap.
                    style = Immersive.BodyStrong.copy(fontSize = 15.sp, lineHeight = 19.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // Once per song then rests: the mini player is always on screen.
                    modifier = Modifier.titleMarquee(iterations = 1),
                )
                if (!adPlaying) {
                    Text(
                        text = singer, style = Immersive.Subhead.copy(lineHeight = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.titleMarquee(iterations = 1),
                    )
                }
            }
            }
            if (swipe.side != 0) MiniPeek(swipe, Modifier.matchParentSize())
            }
            // The spinner and the button hand over in a short fade, not in one frame.
            com.music.spotui.ui.components.LoadedFade(buffering) { loading ->
            if (loading) {
                BufferingTransportTarget(
                    requested = buffering && playbackRequested,
                    onPause = { if (SongPlayer.playbackRequested) SongPlayer.pause() },
                    modifier = transportSlot,
                    tint = Immersive.Text,
                    indicatorSize = 22.dp,
                    strokeWidth = 2.dp,
                )
            } else {
                Box(
                    transportSlot.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = com.music.spotui.ui.components.FocusOnlyIndication,
                        role = androidx.compose.ui.semantics.Role.Button,
                    ) {
                        val active = playing || playbackRequested
                        // The same optimistic update as the Classic mini player: the glyph flips at once.
                        if (active) SongPlayer.pause() else SongPlayer.play()
                        vm.updateSongState(cover, vm.currentSongTitle.value, vm.currentSongSinger.value, !active, vm.currentSongId.value, vm.currentSongIndex.value, vm.currentSongAlbum.value)
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    // Play and pause swap as in the full player.
                    com.music.spotui.ui.components.GlyphSwap(playing) { on ->
                        Icon(
                            imageVector = if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(if (on) R.string.immersive_player_pause else R.string.immersive_player_play),
                            tint = Immersive.Text,
                            modifier = Modifier.size(GLYPH_SIZE),
                        )
                    }
                }
            }
            }
            if (showNext) Box(
                (if (dock == null) Modifier else Modifier.shrinkingSlot(dock.nextShare)).then(transportSlot).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = com.music.spotui.ui.components.FocusOnlyIndication,
                    role = androidx.compose.ui.semantics.Role.Button,
                ) {
                    SongPlayer.swipeNext()
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.immersive_player_next),
                    tint = Immersive.Text,
                    modifier = Modifier.size(GLYPH_SIZE),
                )
            }
        }
    }
}

/** A button that gives its room back as [share] goes from 1 to 0, shrinking and fading with it. */
private fun Modifier.shrinkingSlot(share: () -> Float): Modifier = layout { measurable, constraints ->
    val s = share().coerceIn(0f, 1f)
    val button = measurable.measure(constraints)
    val width = (button.width * s).roundToInt()
    layout(width, button.height) {
        button.placeWithLayer((width - button.width) / 2, 0) {
            alpha = s
            scaleX = s
            scaleY = s
        }
    }
}

/** The neighbouring song in the capsule, cover and words, coming in beside the one that goes. */
@Composable
private fun MiniPeek(swipe: TrackSwipe, modifier: Modifier) {
    val song = swipe.peek ?: return
    Row(
        modifier.graphicsLayer {
            translationX = swipe.peekOffset()
            alpha = swipe.peekAlpha()
        }.clearAndSetSemantics {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackPeekCover(song, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(ART_CORNER)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = Immersive.BodyStrong.copy(fontSize = 15.sp, lineHeight = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.singer, style = Immersive.Subhead.copy(lineHeight = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** How often the capsule's line moves while a song plays: a pixel or two at a time. */
private const val MINI_PROGRESS_MS = 500L

/** How far the song is (0..1), read a couple of times a second and only while the capsule is on screen. */
@Composable
internal fun rememberMiniProgress(playing: Boolean, song: Any): FloatState {
    val progress = remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(playing, song, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val length = SongPlayer.getDuration()
                progress.floatValue = if (length > 0L) (SongPlayer.getCurrentPosition().toFloat() / length).coerceIn(0f, 1f) else 0f
                // Paused, it only has a seek made elsewhere to follow.
                delay(if (playing) MINI_PROGRESS_MS else 2 * MINI_PROGRESS_MS)
            }
        }
    }
    return progress
}

/** A thin line along the capsule's lower edge: how far the song is. Drawn only, and not a control. */
internal fun Modifier.miniProgressLine(progress: FloatState, ink: Color = Color.Unspecified, alpha: () -> Float): Modifier = graphicsLayer().drawBehind {
    val share = progress.floatValue
    if (share <= 0f) return@drawBehind
    val thickness = 2.dp.toPx()
    val from = size.height / 2f
    val to = size.width - from
    if (to <= from) return@drawBehind
    val y = size.height - thickness / 2f - 1.dp.toPx()
    val shown = alpha().coerceIn(0f, 1f)
    val line = if (ink == Color.Unspecified) Immersive.Text else ink
    drawLine(line.copy(alpha = 0.14f * shown), Offset(from, y), Offset(to, y), thickness, StrokeCap.Round)
    drawLine(line.copy(alpha = 0.80f * shown), Offset(from, y), Offset(from + (to - from) * share, y), thickness, StrokeCap.Round)
}

/**
 * A swipe along the capsule carries the song with it and changes track (see [TrackSwipe]); a pull
 * up opens the player. A tap is left to the capsule's own click.
 */
private fun Modifier.miniPlayerGestures(anchor: FluidMiniAnchor?, swipe: TrackSwipe): Modifier = pointerInput(anchor, swipe) {
    val threshold = TRACK_SWIPE_THRESHOLD.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slopped = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
        val moved = slopped.position - down.position
        if (abs(moved.y) > abs(moved.x)) {
            val travel = PlayerSheet.miniTop
            if (anchor != null && moved.y < 0f && travel > 0f && !PlayerSheet.open.value) {
                val pull = FluidMiniAnchor.MiniPull(-moved.y)
                anchor.opening = pull
                val tracker = VelocityTracker()
                tracker.addPointerInputChange(down)
                tracker.addPointerInputChange(slopped)
                PlayerSheet.show()
                var finished = false
                try {
                    finished = drag(slopped.id) { change ->
                        tracker.addPointerInputChange(change)
                        pull.distance = (pull.distance - change.positionChange().y).coerceIn(0f, travel)
                        change.consume()
                    }
                } finally {
                    val velocity = if (finished) tracker.calculateVelocity().y else 0f
                    val half = PlayerSheet.halfPx
                    val stop = when {
                        !finished -> PlayerStop.MINI
                        half > 0f -> playerStopFor(PlayerStop.MINI, travel - pull.distance, velocity, travel, half)
                        miniPullOpens(pull.distance, velocity, travel) -> PlayerStop.FULL
                        else -> PlayerStop.MINI
                    }
                    if (stop == PlayerStop.MINI) PlayerSheet.close()
                    else {
                        PlayerSheet.landAt(half = stop == PlayerStop.HALF)
                        PlayerSheet.acceptOpenPull()
                    }
                    pull.velocity = velocity
                    if (anchor.opening === pull) anchor.opening = null
                }
            } else {
                val opens = moved.y < 0f && !PlayerSheet.open.value
                if (opens) PlayerSheet.show()
                if (drag(slopped.id) { it.consume() } && opens) PlayerSheet.acceptOpenPull()
            }
            return@awaitEachGesture
        }
        val tracker = VelocityTracker()
        tracker.addPointerInputChange(down)
        tracker.addPointerInputChange(slopped)
        swipe.start(size.width)
        swipe.move(pastSlop(moved.x, viewConfiguration.touchSlop), threshold)
        var finished = false
        try {
            finished = drag(slopped.id) { change ->
                tracker.addPointerInputChange(change)
                swipe.move(change.positionChange().x, threshold)
                change.consume()
            }
        } finally {
            if (finished) swipe.release(tracker.calculateVelocity().x, threshold, { SongPlayer.swipeNext() }, { SongPlayer.previous() })
            else swipe.cancel()
        }
    }
}
