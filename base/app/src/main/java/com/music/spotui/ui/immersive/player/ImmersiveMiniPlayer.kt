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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.myspoti.engine.R
import com.music.spotui.data.art.Artwork
import com.music.spotui.ui.immersive.studioMusicPlayerActive
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.pressScale
import com.music.spotui.ui.components.titleMarquee
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.LocalMiniDock
import com.music.spotui.ui.immersive.shell.chromeText
import com.music.spotui.ui.immersive.shell.immersiveBrowsingChromeSurface
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val GLYPH_SLOT = 44.dp
private val GLYPH_SIZE = 32.dp
/** The next glyph's box: its two triangles are as wide as Apple's at this. */
private val NEXT_SIZE = 31.dp
/** A button's slot and the leading inset in the folded row, where the title needs the room. */
private val FOLDED_SLOT = 38.dp
private val FOLDED_START = 10.dp
private val OPEN_START = 16.dp
private val ART_CORNER = 5.dp
private val ART_SIZE = 31.dp
private val MINI_HEIGHT = 50.dp

/** How far the capsule travels as it arrives and as it leaves: enough to read as a rise, not a hop. */
private val MINI_RISE = 16.dp

/**
 * The floating capsule over the pages: cover, title and artist, play/pause and next. A tap (or a
 * pull up) opens the player ([PlayerSheet.show]); a swipe along it changes track. It fades and
 * rises in over the tab bar when a song starts, and fades and sinks when playback stops, taking
 * its room with it. Give it the horizontal margin and the room above the tab bar through
 * [modifier]; it fills the width it is given. In the phone's folded row ([LocalMiniDock]) its
 * buttons stand a little closer so the title keeps its room, and where the chrome draws one piece of
 * glass for everything, it draws none of its own.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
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
        val lineInk = chromeText()
        // In the folded row a long title ends in an ellipsis: there is no room to run it past.
        val folded by remember(dock) { derivedStateOf { dock != null && dock.openShare() < 0.5f } }
        Row(
            modifier = mini.heightIn(min = MINI_HEIGHT)
                .then(positionAnchor)
                .then(
                    when {
                        dock?.drawsGlass != true -> Modifier.immersiveBrowsingChromeSurface(shape, interactionSource = capsuleSource)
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
                .miniProgressLine(progress, ink = lineInk) { anchor?.dockedTextAlpha() ?: 1f }
                .then(if (dock == null) Modifier.padding(start = OPEN_START) else Modifier.foldingStart(dock.openShare))
                .padding(end = 10.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).onSizeChanged { swipe.stageWidth = it.width }.clipToBounds()) {
            Row(
                Modifier.fillMaxWidth().graphicsLayer { translationX = swipe.offset },
                verticalAlignment = Alignment.CenterVertically,
            ) {
            Box(
                Modifier.size(ART_SIZE)
                    .then(coverAnchor)
                    .clip(RoundedCornerShape(ART_CORNER))
                    .then(recordedArt)
                    .background(Immersive.Scrim.copy(alpha = 0.18f)),
            ) {
                PlayerCover(
                    url = cover, contentDescription = null, modifier = Modifier.size(ART_SIZE),
                    skip = swipe.side != 0 || blend != null,
                )
                // The outgoing cover dissolving into this one.
                com.music.spotui.ui.components.SongBlendCover(blend, Modifier.size(ART_SIZE))
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)
                .then(if (handoff == null) Modifier else Modifier.clipToBounds())
                .graphicsLayer {
                    alpha = (blend?.wordsAlpha() ?: 1f) * (anchor?.dockedTextAlpha() ?: 1f) * swipe.wordsAlpha()
                    translationX = handoff?.movingDock?.outgoingTextShift() ?: 0f
                }) {
                Text(
                    text = if (adPlaying) stringResource(R.string.immersive_player_ad) else title,
                    // Title and artist set close and small, as Apple's mini player.
                    style = Immersive.BodyStrong.copy(fontSize = 14.sp, lineHeight = 17.sp),
                    color = chromeText(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // Once per song then rests: the mini player is always on screen.
                    modifier = Modifier.titleMarquee(enabled = !folded, iterations = 1),
                )
                if (!adPlaying) {
                    Text(
                        text = singer, style = Immersive.Subhead.copy(fontSize = 12.6.sp, lineHeight = 16.sp), color = chromeText(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.titleMarquee(enabled = !folded, iterations = 1),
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
                    tint = chromeText(),
                    indicatorSize = 22.dp,
                    strokeWidth = 2.dp,
                )
            } else {
                Box(
                    transportSlot.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = PlayerControlPress,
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
                            imageVector = if (on) miniPause else miniPlay,
                            contentDescription = stringResource(if (on) R.string.immersive_player_pause else R.string.immersive_player_play),
                            tint = chromeText(),
                            modifier = Modifier.size(GLYPH_SIZE),
                        )
                    }
                }
            }
            }
            Box(
                (if (dock == null) Modifier else Modifier.narrowingSlot(dock.openShare)).then(transportSlot).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = PlayerControlPress,
                    role = androidx.compose.ui.semantics.Role.Button,
                ) {
                    SongPlayer.swipeNext()
                },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = miniNext,
                    contentDescription = stringResource(R.string.immersive_player_next),
                    tint = chromeText(),
                    modifier = Modifier.size(NEXT_SIZE),
                )
            }
        }
    }
}

/** A button's slot that draws in to [FOLDED_SLOT] as [share] goes from 1 to 0, its glyph the same size. */
private fun Modifier.narrowingSlot(share: () -> Float): Modifier = layout { measurable, constraints ->
    val button = measurable.measure(constraints)
    val folded = minOf(FOLDED_SLOT.roundToPx(), button.width)
    val width = folded + ((button.width - folded) * share().coerceIn(0f, 1f)).roundToInt()
    layout(width, button.height) { button.place((width - button.width) / 2, 0) }
}

/** The capsule's leading inset, drawn in a little in the folded row. */
private fun Modifier.foldingStart(share: () -> Float): Modifier = layout { measurable, constraints ->
    val start = (FOLDED_START.toPx() + (OPEN_START - FOLDED_START).toPx() * share().coerceIn(0f, 1f)).roundToInt()
    val content = measurable.measure(constraints.offset(horizontal = -start))
    layout(content.width + start, content.height) { content.place(start, 0) }
}

/** Play, pause and next drawn as Apple's mini player sets them: heavy bars and rounded triangles. */
private val miniPlay = miniGlyph("Mini play", 32f,
    "M10,6.9 Q10,5.2 11.5,6.05 L25.6,14.65 Q27.7,16 25.6,17.35 L11.5,25.95 Q10,26.8 10,25.1 Z")
private val miniPause = miniGlyph("Mini pause", 32f,
    "M9.6,6 H13.4 Q14.6,6 14.6,7.2 V24.8 Q14.6,26 13.4,26 H9.6 Q8.4,26 8.4,24.8 V7.2 Q8.4,6 9.6,6 Z " +
        "M18.6,6 H22.4 Q23.6,6 23.6,7.2 V24.8 Q23.6,26 22.4,26 H18.6 Q17.4,26 17.4,24.8 V7.2 Q17.4,6 18.6,6 Z")
private val miniNext = miniGlyph("Mini next", 35f,
    "M3.6,10.4 Q3.6,8.9 4.9,9.7 L16.9,16.75 Q18.1,17.5 16.9,18.25 L4.9,25.3 Q3.6,26.1 3.6,24.6 Z " +
        "M17.7,10.4 Q17.7,8.9 19,9.7 L31,16.75 Q32.2,17.5 31,18.25 L19,25.3 Q17.7,26.1 17.7,24.6 Z")

private fun miniGlyph(name: String, box: Float, path: String): ImageVector =
    ImageVector.Builder(name, box.dp, box.dp, box, box)
        .addPath(PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.White))
        .build()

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
        TrackPeekCover(song, modifier = Modifier.size(ART_SIZE).clip(RoundedCornerShape(ART_CORNER)))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = Immersive.BodyStrong.copy(fontSize = 14.sp, lineHeight = 17.sp), color = chromeText(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.singer, style = Immersive.Subhead.copy(fontSize = 12.6.sp, lineHeight = 16.sp), color = chromeText(), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
