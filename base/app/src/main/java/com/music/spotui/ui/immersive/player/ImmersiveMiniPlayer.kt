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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.data.art.Artwork
import com.music.spotui.ui.immersive.studioMusicPlayerActive
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.titleMarquee
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.immersiveBrowsingChromeSurface
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlin.math.abs
import kotlin.math.roundToInt

private val GLYPH_SLOT = 40.dp
private val GLYPH_SIZE = 32.dp
private val ART_CORNER = 8.dp
private val MINI_HEIGHT = 56.dp

/** How far the capsule is swiped along to change track. */
private val TRACK_SWIPE_THRESHOLD = 72.dp

/** How far the capsule travels as it arrives and as it leaves: enough to read as a rise, not a hop. */
private val MINI_RISE = 16.dp

/**
 * The floating capsule over the pages: cover, title and artist, play/pause and next. A tap (or a
 * pull up) opens the player ([PlayerSheet.show]); a swipe along it changes track. It fades and
 * rises in over the tab bar when a song starts, and fades and sinks when playback stops, taking
 * its room with it. Give it the horizontal margin and the room above the tab bar through
 * [modifier]; it fills the width it is given.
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
        val handoffModel = if (studioActive) Artwork.cover(null, cover) else cover
        val artworkFrame = if (anchor != null && (studioActive || immersiveFullBleedPlayer)) rememberGraphicsLayer() else null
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
        }.miniPlayerGestures(anchor)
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
        Row(
            modifier = mini.heightIn(min = MINI_HEIGHT)
                .then(positionAnchor)
                .immersiveBrowsingChromeSurface(shape, interactionSource = capsuleSource)
                .clickable(
                    interactionSource = capsuleSource,
                    indication = null,
                    role = androidx.compose.ui.semantics.Role.Button,
                ) { PlayerSheet.showFromGesture() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                    alpha = (blend?.wordsAlpha() ?: 1f) * (anchor?.dockedTextAlpha() ?: 1f)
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
                        indication = null,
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
            Box(
                transportSlot.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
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


/**
 * A swipe along the capsule changes track (past [TRACK_SWIPE_THRESHOLD]); a pull up opens the
 * player. A tap is left to the capsule's own click.
 */
private fun Modifier.miniPlayerGestures(anchor: FluidMiniAnchor?): Modifier = pointerInput(anchor) {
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
                    if (finished && miniPullOpens(pull.distance, velocity, travel)) PlayerSheet.acceptOpenPull()
                    else PlayerSheet.close()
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
        var dragged = moved.x
        val finished = drag(slopped.id) { change ->
            // Signal one committed track change on release, not both arming and release.
            dragged += change.positionChange().x
            change.consume()
        }
        if (!finished) return@awaitEachGesture
        when {
            dragged <= -threshold -> SongPlayer.swipeNext()
            dragged >= threshold -> SongPlayer.previous()
        }
    }
}
