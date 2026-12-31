/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.di.SongPlayer
import com.music.spotui.queue.StopAfter
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetOption

/** What the music stops after, in words, while "stop after" is set; null otherwise. */
@Composable
internal fun stopAfterText(): String? {
    val goal = StopAfter.goal ?: return null
    return if (goal.album != null) stringResource(R.string.queue_stop_album_on, goal.albumName)
    else pluralStringResource(R.plurals.queue_stop_songs_on, goal.songs, goal.songs)
}

/** The sleep timer's two choices that count music rather than minutes. */
@Composable
internal fun StopAfterRows(onDone: () -> Unit) {
    val goal = StopAfter.goal
    val album = StopAfter.albumNow()
    if (album != null) ImmersiveSheetOption(
        label = stringResource(R.string.queue_stop_album), selected = goal?.album != null, detail = album,
    ) { StopAfter.album(); onDone() }
    if (SongPlayer.engineQueue.value.current == null && goal == null) return
    var count by rememberSaveable { mutableIntStateOf(goal?.songs?.takeIf { it > 1 } ?: 3) }
    Row(Modifier.fillMaxWidth().padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        ImmersiveSheetOption(
            label = pluralStringResource(R.plurals.queue_stop_songs, count, count),
            selected = goal != null && goal.album == null && goal.songs == count,
            detail = stringResource(R.string.queue_stop_songs_detail),
            modifier = Modifier.weight(1f),
        ) { StopAfter.songs(count); onDone() }
        Step(Icons.Rounded.Remove, stringResource(R.string.queue_stop_fewer), enabled = count > 2) { count-- }
        Step(Icons.Rounded.Add, stringResource(R.string.queue_stop_more), enabled = count < 50) { count++ }
    }
}

@Composable
private fun Step(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).alpha(if (enabled) 1f else 0.4f).immersiveClickable(onClick = onClick, enabled = enabled),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(Immersive.PressedFill), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = Immersive.Text, modifier = Modifier.size(19.dp))
        }
    }
}
