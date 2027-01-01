/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.di.Haptics
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.LoadedFade
import com.music.spotui.ui.components.speedLabel
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.shell.glassRim

/**
 * What an episode puts into the song player's frame: skips of 15 seconds in place of the next and
 * the previous song, its own row at the foot, its own menu. Everything else is the song player.
 */
@Stable
internal class PlayerEpisode(
    val back: () -> Unit,
    val forward: () -> Unit,
    val openSpeed: () -> Unit,
    val openSleep: () -> Unit,
    /** The episode's menu: how it opens the queue, and how it is put away. */
    val menu: @Composable (openQueue: () -> Unit, dismiss: () -> Unit) -> Unit,
)

/** Set while an episode plays; null for a song. */
internal val LocalPlayerEpisode = staticCompositionLocalOf<PlayerEpisode?> { null }

/** 15 s back, play/pause, 15 s forward, pressed and waited for like the song player's transport. */
@Composable
internal fun EpisodeTransportRow(
    state: ImmersivePlayerState,
    episode: PlayerEpisode,
    onPlayPause: () -> Unit,
    compact: Boolean = false,
) {
    val playTouch = if (compact) 72.dp else 92.dp
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EpisodeSkip(back = true, compact = compact, onClick = episode.back)
        LoadedFade(state.buffering) { loading ->
            if (loading) BufferingTransportTarget(
                requested = state.buffering && state.playbackRequested,
                onPause = onPlayPause,
                modifier = Modifier.size(playTouch),
                tint = Immersive.OnArtwork,
                indicatorSize = 38.dp,
                strokeWidth = 3.dp,
            ) else OriginalTransportGlyph(
                icon = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(if (state.playing) R.string.immersive_player_pause else R.string.immersive_player_play),
                size = if (compact) 68.dp else 88.dp,
                touchSize = playTouch,
                onClick = onPlayPause,
            )
        }
        EpisodeSkip(back = false, compact = compact, onClick = episode.forward)
    }
}

/** The circular arrow with the number inside, as the official player draws a 15 s skip. */
@Composable
private fun EpisodeSkip(back: Boolean, compact: Boolean, onClick: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        OriginalTransportGlyph(
            icon = if (back) Icons.Rounded.RotateLeft else Icons.Rounded.RotateRight,
            contentDescription = stringResource(if (back) R.string.player_back_15 else R.string.player_forward_15),
            size = if (compact) 46.dp else 56.dp,
            touchSize = if (compact) 56.dp else 72.dp,
            onClick = onClick,
        )
        // The button's own name says it to TalkBack.
        Text(
            text = "15",
            style = Immersive.Caption.copy(fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold),
            color = Immersive.OnArtwork,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** Speed, sleep timer, devices and the queue: the row an episode's player ends on. */
@Composable
internal fun EpisodeActionRow(
    state: ImmersivePlayerState,
    episode: PlayerEpisode,
    queueOpen: Boolean,
    onOpenDevices: () -> Unit,
    onToggleQueue: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .immersiveClickable(pressedScale = 0.92f, onClick = { Haptics.click(); episode.openSpeed() })
                .heightIn(min = 44.dp)
                .glassRim(CircleShape)
                .clip(CircleShape)
                .then(tintBackground(0.14f))
                .drawBehind { drawControlSheen() }
                .padding(horizontal = 16.dp),
        ) {
            Text(
                stringResource(R.string.player_speed_chip, speedLabel(SongPlayer.speed.value)),
                style = Immersive.Subhead.copy(fontWeight = FontWeight.Bold),
                color = LocalPlayerTint.current.value,
                maxLines = 1,
            )
        }
        OriginalBottomGlyph(
            icon = Icons.Rounded.Timer,
            contentDescription = stringResource(R.string.player_sleep_timer),
            onClick = episode.openSleep,
            highlighted = SongPlayer.sleepEndsAt.value != null || com.music.spotui.queue.StopAfter.goal != null,
        )
        val output = rememberOutputGlyph(muted = false)
        OriginalBottomGlyph(
            icon = output.icon,
            contentDescription = output.description,
            onClick = onOpenDevices,
            highlighted = state.deviceName != null,
        )
        // With "Show lyrics and queue buttons in the player" off, the queue opens from the
        // episode's menu instead, as in the song player.
        if (com.music.spotui.data.preferences.PlayerButtonsPref.on) OriginalBottomGlyph(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            contentDescription = stringResource(if (queueOpen) R.string.immersive_player_queue_close else R.string.immersive_player_queue),
            onClick = onToggleQueue,
            highlighted = queueOpen,
        )
    }
}
