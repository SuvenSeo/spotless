/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.queue

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.SongPlayer
import com.music.spotui.queue.PlayedLog
import com.music.spotui.queue.QueueRules
import com.music.spotui.queue.QueueTools
import com.music.spotui.queue.StopAfter
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveSongRow
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.pages.ImmersiveNameDialog
import com.music.spotui.ui.immersive.shell.immersiveGlassPlate
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetNote
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetOption
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle
import com.music.spotui.ui.immersive.sheets.ImmersiveSleepTimerSheet
import com.music.spotui.ui.look.rememberReduceMotion

private enum class QueueTool { PLAYED, SAVE, STOP, TUNE }

/** What can be done with the queue as a whole, under its title: a row of small buttons that scrolls sideways. */
@Composable
internal fun QueueToolsRow(queue: SongPlayer.EngineQueue, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf<QueueTool?>(null) }
    val stopping = StopAfter.goal != null || SongPlayer.sleepEndsAt.value != null
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (queue.queued.size > 1) ToolChip(Icons.Rounded.Shuffle, stringResource(R.string.queue_tool_shuffle_added)) { QueueTools.shuffleAdded() }
        ToolChip(Icons.Rounded.History, stringResource(R.string.queue_tool_played)) { open = QueueTool.PLAYED }
        if (queue.queued.isNotEmpty() || queue.nextUp.isNotEmpty()) {
            ToolChip(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.queue_tool_save)) { open = QueueTool.SAVE }
        }
        if (queue.current != null) {
            ToolChip(Icons.Rounded.Timer, stringResource(R.string.queue_tool_stop), lit = stopping) { open = QueueTool.STOP }
            ToolChip(Icons.Rounded.Tune, stringResource(R.string.queue_tool_tune)) { open = QueueTool.TUNE }
        }
    }
    when (open) {
        QueueTool.PLAYED -> PlayedSheet { open = null }
        QueueTool.SAVE -> SaveQueueSheet { open = null }
        QueueTool.STOP -> ImmersiveSleepTimerSheet { open = null }
        QueueTool.TUNE -> TasteTunerSheet { open = null }
        null -> Unit
    }
}

/** A small labelled button; its touch target is a full 48 dp high. */
@Composable
private fun ToolChip(icon: ImageVector, label: String, lit: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp).immersiveClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val light by animateFloatAsState(
            if (lit) 0.24f else 0.10f,
            if (rememberReduceMotion()) snap() else tween(ImmersiveMotion.FADE_MS),
            label = "toolLit",
        )
        Row(
            Modifier
                .immersiveGlassPlate(CircleShape, fill = Immersive.Text.copy(alpha = light))
                .padding(start = 10.dp, end = 13.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = Immersive.Text, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = Immersive.Subhead, color = Immersive.Text, maxLines = 1)
        }
    }
}

/** What played before this song, newest first; a tap plays it again and the queue goes on after it. */
@Composable
internal fun PlayedSheet(onDismiss: () -> Unit) {
    val played = PlayedLog.before
    ImmersiveSheet(onDismiss = onDismiss, scrollable = false, expand = played.size > 6) {
        ImmersiveSheetTitle(
            stringResource(R.string.queue_played_title),
            subtitle = if (played.isEmpty()) null else stringResource(R.string.queue_played_detail),
        )
        if (played.isEmpty()) ImmersiveSheetNote(stringResource(R.string.queue_played_empty))
        else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(played, key = { it.id }) { entry ->
                ImmersiveSongRow(
                    song = entry.song, playing = false, onMore = null,
                    onClick = { PlayedLog.stepBack(entry); onDismiss() },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Which songs go in the new playlist, then its name; nothing is made before Save is tapped. */
@Composable
private fun SaveQueueSheet(onDismiss: () -> Unit) {
    // Taken when the sheet opens: a song that ends meanwhile does not change what is saved.
    val added = remember { QueueTools.songs(everything = false) }
    val all = remember { QueueTools.songs(everything = true) }
    val addedCount = remember { QueueRules.playlistUris(added).size }
    val allCount = remember { QueueRules.playlistUris(all).size }
    var naming by remember { mutableStateOf<List<SongsModel>?>(null) }
    val songs = naming
    if (songs != null) {
        val today = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date()) }
        ImmersiveNameDialog(
            title = stringResource(R.string.queue_save_title),
            initial = stringResource(R.string.queue_save_name, today),
            confirm = stringResource(R.string.queue_save_confirm),
            onDismiss = onDismiss,
            onConfirm = { name -> QueueTools.save(name, songs); onDismiss() },
        )
        return
    }
    ImmersiveSheet(onDismiss = onDismiss) {
        ImmersiveSheetTitle(stringResource(R.string.queue_save_title), subtitle = stringResource(R.string.queue_save_detail))
        if (allCount == 0) ImmersiveSheetNote(stringResource(R.string.queue_save_nothing))
        if (addedCount > 0) ImmersiveSheetOption(
            label = stringResource(R.string.queue_save_added), selected = false,
            detail = pluralStringResource(R.plurals.queue_save_songs, addedCount, addedCount),
        ) { naming = added }
        if (allCount > addedCount) ImmersiveSheetOption(
            label = stringResource(R.string.queue_save_all), selected = false,
            detail = pluralStringResource(R.plurals.queue_save_songs, allCount, allCount),
        ) { naming = all }
        Spacer(Modifier.height(12.dp))
    }
}
