/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.ui.components.LoadedFade
import com.music.spotui.ui.components.windowSize
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.LocalInlinePlayerPlate
import com.music.spotui.ui.immersive.lyrics.ImmersiveQueuePanel
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.screens.themedGround
import com.music.spotui.ui.look.rememberPlayerColors
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import kotlinx.coroutines.delay

private const val HALF_PROGRESS_MS = 500L

/** A phone held upright with room for a song, its controls and some of the queue in half its height. */
@Composable
internal fun rememberPlayerHalfFits(): Boolean = windowSize().let {
    !it.large && it.heightDp >= 600 && it.heightDp > it.widthDp
}

/** "Show the queue" for TalkBack on the full player's handle: the half stop, without the drag. */
@Composable
internal fun Modifier.halfStopAction(enabled: Boolean): Modifier {
    if (!enabled || !rememberPlayerHalfFits()) return this
    val label = stringResource(R.string.player_half_show)
    return semantics {
        customActions = listOf(CustomAccessibilityAction(label) { PlayerSheet.showHalf(); true })
    }
}

/** What is left of the page above the half stop, a little darker. A tap on it puts the player away. */
@Composable
internal fun HalfPlayerScrim(share: () -> Float) {
    val open = PlayerSheet.open.value
    val depth = if (Immersive.light) 0.20f else 0.42f
    Box(
        Modifier.fillMaxSize()
            // TalkBack has the handle's own actions and Back; the page itself is not read here.
            .clearAndSetSemantics {}
            .drawBehind { drawRect(Color.Black, alpha = depth * share().coerceIn(0f, 1f)) }
            .then(
                if (open) Modifier.pointerInput(Unit) { detectTapGestures { PlayerSheet.closeFromGesture() } } else Modifier,
            ),
    )
}

/**
 * The player at its half stop: the song that plays, play and next, and the queue under them. It
 * lies over the full player, which is still there behind it, and fades as the player goes on to
 * either end. The part above the queue is the handle: pulled up it opens the whole player, down
 * it goes back to the mini player. The queue keeps its own scroll.
 *
 * @param height what is on screen at the stop; the ground goes on below it for a pull upwards.
 */
@Composable
internal fun HalfPlayer(navController: NavController, drag: PlayerSheetDrag, height: Dp, share: () -> Float) {
    val bridge = rememberImmersivePlayer(navController)
    val state = bridge.state
    val actions = bridge.actions
    val light = Immersive.light
    val palette = rememberPlayerColors(state.fallbackCoverUrl.takeIf { it.isNotBlank() })
    // Kept on the theme's side, as an artist's page is, so the theme's own words read all over it.
    val ground = remember(palette, light) { themedGround(layaPaletteBackground(palette), light) }
    val ink = remember(palette, ground, light) {
        playerInk(ground, playerTintOf(palette), Immersive.OnArtwork, Immersive.Scrim)
    }
    val fade = if (rememberReduceMotion()) snap<Color>() else tween(ImmersiveMotion.TINT_MS)
    val paint = animateColorAsState(ground, fade, label = "halfGround")
    val tint = animateColorAsState(ink.tint, fade, label = "halfTint")
    val foot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = share().coerceIn(0f, 1f) }
            .drawBehind { drawRect(paint.value) }
            .playerTouchShield()
            .testTag("spotless_half_player"),
    ) {
        CompositionLocalProvider(LocalPlayerTint provides tint, LocalPlayerQuiet provides ink.quiet, LocalInlinePlayerPlate provides 0f) {
            Column(Modifier.fillMaxWidth().height(height)) {
                Column(Modifier.fillMaxWidth().pullSheet(drag)) {
                    HalfPlayerHandle(actions)
                    HalfPlayerSong(state, actions)
                    Spacer(Modifier.height(12.dp))
                    HalfPlayerProgress(state)
                }
                ImmersiveQueuePanel(
                    Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = foot),
                    fullBleedState = state,
                    fullBleedActions = actions,
                    // The song is already above the list.
                    showCurrent = false,
                )
            }
        }
    }
}

@Composable
private fun HalfPlayerHandle(actions: ImmersivePlayerActions) {
    val whole = stringResource(R.string.player_half_expand)
    val mini = stringResource(R.string.player_half_mini)
    Box(
        Modifier.fillMaxWidth().height(28.dp)
            .semantics {
                contentDescription = whole
                customActions = listOf(CustomAccessibilityAction(mini) { actions.close(); true })
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = com.music.spotui.ui.components.FocusOnlyIndication, role = Role.Button, onClick = PlayerSheet::showFromGesture,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 36.dp, height = 5.dp).clip(CircleShape).background(Immersive.Text.copy(alpha = 0.32f)))
    }
}

@Composable
private fun HalfPlayerSong(state: ImmersivePlayerState, actions: ImmersivePlayerActions) {
    Row(
        Modifier.fillMaxWidth().padding(start = Immersive.Gutter, end = Immersive.Gutter - 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = com.music.spotui.ui.components.FocusOnlyIndication,
                onClickLabel = stringResource(R.string.player_half_expand),
                role = Role.Button,
                onClick = PlayerSheet::showFromGesture,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ImmersiveCover(state.fallbackCoverUrl, Modifier.size(56.dp), RoundedCornerShape(8.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (state.adPlaying) stringResource(R.string.immersive_player_ad) else state.title,
                    style = Immersive.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!state.adPlaying && state.artist.isNotBlank()) Text(
                    state.artist, style = Immersive.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        // The spinner and the button hand over in a short fade, as on the whole player.
        LoadedFade(state.buffering) { loading ->
            if (loading) BufferingTransportTarget(
                requested = state.buffering && state.playbackRequested,
                onPause = actions.playPause,
                modifier = Modifier.size(48.dp),
                tint = Immersive.OnArtwork,
                indicatorSize = 24.dp,
                strokeWidth = 2.dp,
            ) else OriginalTransportGlyph(
                icon = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(if (state.playing) R.string.immersive_player_pause else R.string.immersive_player_play),
                size = 38.dp,
                touchSize = 48.dp,
                onClick = actions.playPause,
            )
        }
        OriginalTransportGlyph(
            icon = Icons.Rounded.SkipNext,
            contentDescription = stringResource(R.string.immersive_player_next),
            size = 34.dp,
            touchSize = 48.dp,
            onClick = actions.next,
        )
    }
}

/** How far the song is: a hairline under it, drawn only. The bar to seek with is on the whole player. */
@Composable
private fun HalfPlayerProgress(state: ImmersivePlayerState) {
    val latest by rememberUpdatedState(state)
    val progress = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            val length = latest.durationMs
            progress.floatValue = if (length > 0L) (latest.positionMs().toFloat() / length).coerceIn(0f, 1f) else 0f
            delay(HALF_PROGRESS_MS)
        }
    }
    val line = Immersive.OnArtwork
    Box(
        Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter).height(2.dp).drawBehind {
            val y = size.height / 2f
            val reach = size.width - size.height
            if (reach <= 0f) return@drawBehind
            drawLine(line.copy(alpha = 0.18f), Offset(y, y), Offset(y + reach, y), size.height, StrokeCap.Round)
            val share = progress.floatValue
            if (share > 0f) drawLine(line.copy(alpha = 0.85f), Offset(y, y), Offset(y + reach * share, y), size.height, StrokeCap.Round)
        },
    )
}

/** A vertical drag either way, handed to the player: from its half stop it goes up as well as down. */
@Composable
private fun Modifier.pullSheet(owner: PlayerSheetDrag): Modifier {
    val current by rememberUpdatedState(owner)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var pulled = 0f
            val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                pulled = overSlop
                change.consume()
            } ?: return@awaitEachGesture
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            tracker.addPointerInputChange(start)
            val held = current
            var finished = false
            held.drag(pulled)
            try {
                finished = verticalDrag(start.id) { change ->
                    tracker.addPointerInputChange(change)
                    held.drag(change.positionChange().y)
                    change.consume()
                }
                if (finished) held.release(tracker.calculateVelocity().y)
            } finally {
                // Taken over by something else, or gone: back to the stop it came from.
                if (!finished) held.cancel()
            }
        }
    }
}
