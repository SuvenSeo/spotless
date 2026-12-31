/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.queue

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.api.best
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.api.Api
import com.music.spotui.data.preferences.ContentFilters
import com.music.spotui.di.Graph
import com.music.spotui.queue.CommuteMix
import com.music.spotui.queue.CommuteRules
import com.music.spotui.queue.CommuteSetup
import com.music.spotui.queue.CommuteShow
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton
import com.music.spotui.ui.immersive.pages.ImmersiveGroupRow
import com.music.spotui.ui.immersive.pages.ImmersivePage
import com.music.spotui.ui.immersive.pages.ImmersiveSegmentedControl
import com.music.spotui.ui.immersive.pages.ImmersiveSwitchRow
import com.music.spotui.ui.immersive.pages.immersiveBlock
import com.music.spotui.ui.immersive.pages.immersiveGroup
import com.music.spotui.ui.immersive.pages.immersiveLazyGroup
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetNote
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetOption
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The commute mix: one button that builds and plays it, and its setup under it, kept as it is changed. */
@Composable
fun CommuteMixScreen(navController: NavController) {
    var asking by remember { mutableStateOf(false) }
    var choosingMusic by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    // null while they are read, a failure when Spotify did not answer.
    val followed by produceState<Result<List<CommuteShow>>?>(null, attempt) {
        value = null
        value = withContext(Dispatchers.IO) { Graph.api.followedShows() }.map { list ->
            list.filter { it.spotifyId.startsWith(Api.HomeCache.SHOW_PREFIX) }
                .map { CommuteShow(it.spotifyId.removePrefix(Api.HomeCache.SHOW_PREFIX), it.name, it.coverUri) }
        }
    }
    val setup = CommuteMix.setup
    ImmersivePage(
        title = stringResource(R.string.queue_commute_title),
        subtitle = stringResource(R.string.queue_commute_detail),
        onBack = { navController.popBackStack() },
    ) {
        if (ContentFilters.hidePodcasts) {
            item(key = "hidden") { ImmersiveMessageState(stringResource(R.string.queue_commute_hidden)) }
            return@ImmersivePage
        }
        immersiveBlock("start") {
            Column {
                ImmersiveButton(
                    text = stringResource(if (CommuteMix.building) R.string.queue_commute_building else if (setup.shows.isEmpty()) R.string.queue_commute_setup else R.string.queue_commute_start),
                    icon = Icons.Rounded.PlayArrow,
                    filled = setup.shows.isNotEmpty(),
                    enabled = CommuteMix.ready && !CommuteMix.building,
                    onClick = { if (CommuteMix.handQueue > 0) asking = true else CommuteMix.start() },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (setup.shows.isNotEmpty()) Text(
                    commuteSummary(setup), style = Immersive.Subhead, modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp),
                )
            }
        }
        immersiveGroup("length", headerRes = R.string.queue_commute_section_length) {
            row {
                Segments(CommuteRules.LENGTHS, setup.minutes) { minutes -> CommuteMix.change { it.copy(minutes = minutes) } }
            }
        }
        immersiveGroup("between", headerRes = R.string.queue_commute_section_between) {
            row {
                Segments(CommuteRules.SONGS_BETWEEN.toList(), setup.songsBetween) { count -> CommuteMix.change { it.copy(songsBetween = count) } }
            }
        }
        immersiveGroup("music", headerRes = R.string.queue_commute_section_music) {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.queue_commute_music_from), value = commuteMusicName(setup), chevron = true,
                    onClick = { choosingMusic = true },
                )
            }
        }
        val answer = followed
        // A show chosen before stays in the list when Spotify leaves it out, so it can be taken off.
        val shows = answer?.getOrNull()?.let { list -> list + setup.shows.filter { s -> list.none { it.id == s.id } } }
        when {
            answer == null -> immersiveSongListSkeleton(count = 5)
            shows == null -> item(key = "shows:failed") {
                ImmersiveMessageState(stringResource(R.string.queue_commute_shows_failed), actionLabel = stringResource(R.string.home_retry), onAction = { attempt++ })
            }
            shows.isEmpty() -> item(key = "shows:none") { ImmersiveMessageState(stringResource(R.string.queue_commute_shows_none)) }
            else -> immersiveLazyGroup("shows", shows, rowKey = { it.id }, headerRes = R.string.queue_commute_section_shows) { show ->
                ImmersiveSwitchRow(
                    show.name, checked = setup.shows.any { it.id == show.id },
                    onChecked = { on ->
                        CommuteMix.change { s -> s.copy(shows = s.shows.filterNot { it.id == show.id } + (if (on) listOf(show) else emptyList())) }
                    },
                )
            }
        }
        val mix = CommuteMix.last
        if (mix.isNotEmpty()) immersiveLazyGroup("last", mix.withIndex().toList(), rowKey = { "${it.index}" }, headerRes = R.string.queue_commute_section_last) { (_, item) ->
            ImmersiveGroupRow(item.title, detail = item.singer)
        }
    }
    if (asking) CommuteQueueAsk { asking = false }
    if (choosingMusic) MusicSheet(setup) { choosingMusic = false }
}

@Composable
private fun Segments(values: List<Int>, chosen: Int, onChoose: (Int) -> Unit) {
    ImmersiveSegmentedControl(
        options = values.map { it.toString() },
        selectedIndex = values.indexOf(chosen),
        onSelect = { onChoose(values[it]) },
        modifier = Modifier.padding(8.dp),
    )
}

/** Songs added by hand play before the rest of the mix: the listener says whether they go. */
@Composable
internal fun CommuteQueueAsk(onDismiss: () -> Unit) {
    val count = remember { CommuteMix.handQueue }
    ImmersiveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.queue_commute_added_title)) },
        text = { Text(pluralStringResource(R.plurals.queue_commute_added_text, count, count)) },
        confirmButton = { TextButton(onClick = { onDismiss(); CommuteMix.start(clearQueue = true) }) { Text(stringResource(R.string.queue_commute_added_clear)) } },
        dismissButton = { TextButton(onClick = { onDismiss(); CommuteMix.start() }) { Text(stringResource(R.string.queue_commute_added_keep)) } },
    )
}

/** Liked Songs or one of the playlists. */
@Composable
private fun MusicSheet(setup: CommuteSetup, onDismiss: () -> Unit) {
    val playlists by produceState<Result<List<app.myspoti.api.Playlist>>?>(null) {
        value = withContext(Dispatchers.IO) {
            try {
                Result.success(MyspotiRuntime.api.playlists.mine())
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }
    ImmersiveSheet(onDismiss = onDismiss, scrollable = false, expand = true) {
        ImmersiveSheetTitle(stringResource(R.string.queue_commute_music_from))
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            item(key = "liked") {
                ImmersiveSheetOption(stringResource(R.string.collection_liked_songs_title), selected = setup.musicUri == CommuteSetup.LIKED) {
                    CommuteMix.change { it.copy(musicUri = CommuteSetup.LIKED, musicName = "") }
                    onDismiss()
                }
            }
            val answer = playlists
            when {
                answer == null -> immersiveSongListSkeleton(count = 6)
                answer.isFailure -> item(key = "failed") { ImmersiveSheetNote(stringResource(R.string.queue_commute_playlists_failed)) }
                else -> items(answer.getOrDefault(emptyList()).distinctBy { it.uri }, key = { it.uri }) { p ->
                    ImmersiveListRow(
                        title = p.name, subtitle = p.owner, imageUrl = p.images.best(100)?.url, round = false,
                        trailing = if (p.uri != setup.musicUri) null else ({ Icon(Icons.Rounded.Check, null, tint = Immersive.AccentInk, modifier = Modifier.size(22.dp)) }),
                        onClick = {
                            CommuteMix.change { it.copy(musicUri = p.uri, musicName = p.name) }
                            onDismiss()
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
