/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.cast.CastPlayback
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.codecName
import com.music.spotui.ui.components.currentLocalInput
import com.music.spotui.ui.immersive.Immersive
import kotlinx.coroutines.delay

internal enum class SourceMark { NONE, LOSSLESS, SPOTIFY }

/**
 * A Spotify URI is a catalogue identity, not proof of the playback route. Only a current
 * decoder input may earn the ribbon. Raw PCM could also come from a decoded lossy stream.
 * This describes the source, never the fidelity of the phone, USB mixer or Bluetooth link.
 */
internal fun sourceMark(
    current: Boolean, local: Boolean, uri: String, displayedTrackId: String, mime: String?,
): SourceMark {
    if (!current || uri.isBlank()) return SourceMark.NONE
    val track = displayedTrackId.isNotBlank() && uri == "spotify:track:$displayedTrackId"
    if (!local) return if (track || (uri.startsWith("spotify:episode:") && uri.length > "spotify:episode:".length))
        SourceMark.SPOTIFY else SourceMark.NONE
    if (!track && !uri.startsWith("local:")) return SourceMark.NONE
    return when (mime?.substringBefore(';')?.trim()?.lowercase()) {
        "audio/flac", "audio/x-flac", "audio/alac", "audio/x-alac" -> SourceMark.LOSSLESS
        else -> SourceMark.NONE
    }
}

/** Full Bleed alone: the small, unboxed source between the clocks. */
@Composable
internal fun FullBleedSourceCaption(state: ImmersivePlayerState, onSource: () -> Unit, onSourceLong: () -> Unit) {
    val uri = SongPlayer.nowPlaying.value.uri
    val local = LocalPlayer.active.value
    val current = state.playing && !state.buffering && !state.adPlaying && state.blend == null &&
        state.deviceName == null && SongPlayer.activeDevice.value == null && !CastPlayback.active &&
        !SongPlayer.routing && !SongPlayer.isBuffering && SongPlayer.isPlaying()
    // Format may arrive after the play event. Poll only while this local player is visible and
    // playing, never make a second metadata/network request, and drop stale state on a skip.
    val mime = if (current && local) key(uri, state.trackId) {
        val input by produceState<String?>(null) {
            while (true) {
                value = currentLocalInput()?.sampleMimeType
                delay(1_000L)
            }
        }
        input
    } else null
    val mark = SourceMark.LOSSLESS // Preview picture only: the made-up song has no file.
    val label = when {
        mark == SourceMark.LOSSLESS -> stringResource(R.string.lossless_badge)
        mark == SourceMark.SPOTIFY -> stringResource(R.string.player_source_spotify_plain)
        state.song == null && uri.isBlank() && !SongPlayer.routing && !state.buffering -> ""
        !mime.isNullOrBlank() && (uri.startsWith("local:") ||
            (state.trackId.isNotBlank() && uri == "spotify:track:${state.trackId}")) ->
            if (mime == "audio/raw") "PCM" else codecName(mime)
        else -> stringResource(R.string.quality_sheet_title)
    }
    SourceMarkRow(mark, label, onSource, onSourceLong)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SourceMarkRow(mark: SourceMark, label: String, onSource: () -> Unit, onSourceLong: () -> Unit) {
    val tint = LocalPlayerTint.current.value.copy(alpha = 0.82f)
    Row(
        modifier = Modifier.heightIn(min = 28.dp).then(
            if (label.isBlank()) Modifier else Modifier.combinedClickable(
                interactionSource = remember { MutableInteractionSource() }, indication = com.music.spotui.ui.components.FocusOnlyIndication,
                role = Role.Button, onClickLabel = stringResource(R.string.quality_sheet_title),
                onLongClickLabel = stringResource(R.string.nerd_title),
                onLongClick = onSourceLong, onClick = onSource,
            ),
        ),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mark != SourceMark.NONE) {
            val ribbon = mark == SourceMark.LOSSLESS
            Icon(
                painterResource(if (ribbon) R.drawable.ic_source_ribbons else R.drawable.ic_source_spotify),
                contentDescription = null,
                modifier = Modifier.size(if (ribbon) 26.dp else 14.dp, 14.dp), tint = tint,
            )
        }
        if (label.isNotBlank()) Text(
            text = label, color = tint,
            style = if (mark == SourceMark.NONE) Immersive.Caption
                else Immersive.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
