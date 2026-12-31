/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import app.myspoti.host.android.Logbook
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.history.HistoryCovers
import com.music.spotui.data.history.HistoryImporter
import com.music.spotui.data.history.TripSoundtrack
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.di.Haptics
import com.music.spotui.transfer.CatalogTrack
import com.music.spotui.transfer.TransferWriter
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton
import com.music.spotui.ui.immersive.screens.playHistorySong
import com.music.spotui.ui.immersive.screens.toHomeSong
import com.music.spotui.ui.immersive.screens.withCovers
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import com.music.spotui.ui.navigation.playlistRoute
import com.music.spotui.ui.screens.num
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone

/** Where saving the playlist stands. */
private sealed interface Saving {
    data object No : Saving
    data object Busy : Saving
    data object Failed : Saving
    /** [added] of [asked] songs are in the playlist [uri]. */
    class Done(val uri: String, val added: Int, val asked: Int) : Saving
}

/**
 * "Trip soundtrack": pick the days of a trip and see the songs played then, in the order the trip
 * heard them, under a cover made of its dates. Nothing is written to Spotify until Save is tapped.
 */
@Composable
internal fun ImmersiveTripSoundtrackScreen(navController: NavController) {
    val context = LocalContext.current
    // The two days as the date picker gives them (midnight UTC); 0 until some are picked.
    var from by rememberSaveable { mutableStateOf(0L) }
    var to by rememberSaveable { mutableStateOf(0L) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var saving by remember(from, to) { mutableStateOf<Saving>(Saving.No) }
    var menu by remember { mutableStateOf<SongsModel?>(null) }
    val changes by HistoryImporter.changes.collectAsState()
    val picked = from > 0L && to > 0L
    val trip by produceState<TripSoundtrack.Trip?>(null, from, to, changes) {
        value = null
        if (!picked) return@produceState
        val found = withContext(Dispatchers.IO) {
            TripSoundtrack.of(ListenHistory.all(), TripSoundtrack.localDay(from), TripSoundtrack.localDay(to, plusDays = 1))
        }
        value = found
        val covers = HistoryCovers.find(found.songs)
        if (covers.isNotEmpty()) value = found.copy(songs = found.songs.withCovers(covers))
    }
    val days = if (picked) remember(from, to) {
        // The end of the range is the midnight it runs up to, so the last day needs one more.
        DateUtils.formatDateRange(
            context, java.util.Formatter(java.util.Locale.getDefault()), from, to + DateUtils.DAY_IN_MILLIS,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH, "UTC",
        ).toString()
    } else ""

    fun save(name: String, songs: List<CatalogTrack>) {
        saving = Saving.Busy
        // Apart from the page: leaving it does not stop the playlist half-way.
        MyspotiRuntime.scope.launch {
            val outcome: Saving = try {
                TransferWriter.createPlaylist(name, songs).let { Saving.Done(it.playlistUri, it.added, songs.size) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logbook.log("trip soundtrack not saved: ${e.javaClass.simpleName}")
                Saving.Failed
            }
            withContext(Dispatchers.Main) {
                saving = outcome
                if (outcome is Saving.Done) Haptics.confirm()
            }
        }
    }

    // The songs with a Spotify id, and with it a place in a playlist.
    val songs = remember(trip) { trip?.songs.orEmpty().map { it to it.listen.toHomeSong() } }
    val tracks = remember(songs) {
        songs.mapNotNull { it.second }.map { CatalogTrack(it.spotifyTrackId, it.title, it.singer, it.album, it.durationMs.toLong()) }
    }
    ImmersivePage(title = stringResource(R.string.history_trip_title), onBack = { navController.popBackStack() }) {
        val now = trip
        when {
            !picked -> item(key = "trip:start") {
                ImmersiveMessageState(
                    stringResource(R.string.history_trip_intro),
                    actionLabel = stringResource(R.string.history_trip_pick), onAction = { picking = true },
                )
            }
            now == null -> immersiveSongListSkeleton(count = 6, keyPrefix = "skeleton:trip")
            now.songs.isEmpty() -> {
                item(key = "trip:cover") { TripCover(days, null) }
                item(key = "trip:none") {
                    ImmersiveMessageState(
                        stringResource(R.string.history_trip_empty),
                        actionLabel = stringResource(R.string.history_trip_change), onAction = { picking = true },
                    )
                }
            }
            else -> {
                item(key = "trip:cover") { TripCover(days, now) }
                item(key = "trip:actions") {
                    TripActions(
                        saving, canSave = tracks.isNotEmpty(), phoneOnly = songs.size - tracks.size,
                        onSave = { naming = true }, onDates = { picking = true },
                        onOpen = { uri -> navController.navigate(playlistRoute(uri.substringAfterLast(':'))) },
                    )
                }
                if (now.heard > now.songs.size) item(key = "trip:most") {
                    Text(
                        stringResource(R.string.history_trip_most, now.songs.size, now.heard), style = Immersive.Caption,
                        modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp),
                    )
                }
                itemsIndexed(songs, key = { i, _ -> "trip:song:$i" }, contentType = { _, _ -> "trip:song" }) { _, (song, model) ->
                    val plays = pluralStringResource(R.plurals.browse_plays, song.plays, song.plays)
                    val under = listOf(song.listen.artist, plays).filter { it.isNotBlank() }.joinToString(" · ")
                    if (model == null) ReadOnlyRow(song.listen.title, under, song.listen.cover, round = false)
                    else ImmersiveListRow(
                        title = model.title, subtitle = under, imageUrl = model.coverUri, round = false,
                        onClick = { playHistorySong(model, context) }, onMore = { menu = model },
                    )
                }
            }
        }
    }

    if (picking) TripDates(from, to, onDismiss = { picking = false }) { a, b -> from = a; to = b; picking = false }
    if (naming) ImmersiveNameDialog(
        title = stringResource(R.string.history_trip_save_name),
        initial = stringResource(R.string.history_trip_name, days),
        confirm = stringResource(R.string.history_trip_save_yes),
        onDismiss = { naming = false },
        onConfirm = { name -> naming = false; save(name, tracks) },
    )
    menu?.let { song -> ImmersiveSongOptionsSheet(song = song, navController = navController, context = context, onDismiss = { menu = null }) }
}

/** The trip's cover: its dates in large type on the accent, and what was heard. */
@Composable
private fun TripCover(days: String, trip: TripSoundtrack.Trip?) {
    val ink = Immersive.OnAccent
    Box(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 10.dp), contentAlignment = Alignment.Center) {
        // A near-square sleeve; large type makes it taller instead of cutting the dates.
        Column(
            Modifier.widthIn(max = 320.dp).fillMaxWidth().heightIn(min = 280.dp).clip(Immersive.CoverLarge).background(Immersive.Accent)
                .semantics(mergeDescendants = true) {}.padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.history_trip_cover), style = Immersive.Headline.copy(color = ink))
            Column(Modifier.padding(top = 24.dp)) {
                Text(days, style = Immersive.LargeTitle.copy(color = ink))
                if (trip != null) Text(
                    pluralStringResource(R.plurals.history_trip_songs, trip.heard, trip.heard) + " · " +
                        stringResource(R.string.recap2_minutes_short, num(trip.minutes)),
                    style = Immersive.Subhead.copy(color = ink), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun TripActions(
    saving: Saving, canSave: Boolean, phoneOnly: Int, onSave: () -> Unit, onDates: () -> Unit, onOpen: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (saving is Saving.Done) ImmersiveButton(
            stringResource(R.string.history_trip_open), onClick = { onOpen(saving.uri) }, filled = true, modifier = Modifier.fillMaxWidth(),
        ) else if (canSave) ImmersiveButton(
            stringResource(if (saving == Saving.Busy) R.string.history_trip_saving else R.string.history_trip_save),
            onClick = onSave, filled = true, enabled = saving != Saving.Busy, modifier = Modifier.fillMaxWidth(),
        )
        val said = when (saving) {
            is Saving.Done -> if (saving.added == saving.asked) pluralStringResource(R.plurals.history_trip_saved, saving.added, saving.added)
                else stringResource(R.string.history_trip_saved_part, saving.added, saving.asked)
            Saving.Failed -> stringResource(R.string.history_trip_save_failed)
            else -> null
        }
        if (said != null) Text(said, style = Immersive.Subhead, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        ImmersiveButton(stringResource(R.string.history_trip_change), onClick = onDates, modifier = Modifier.fillMaxWidth())
        if (phoneOnly > 0) Text(pluralStringResource(R.plurals.history_trip_phone_only, phoneOnly, phoneOnly), style = Immersive.Caption)
    }
}

/** The two days, no later than today. One day alone is a trip too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TripDates(from: Long, to: Long, onDismiss: () -> Unit, onPicked: (Long, Long) -> Unit) {
    val today = remember {
        // Today here, written as the picker writes a day: its midnight in UTC.
        val here = Calendar.getInstance()
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).run {
            clear()
            set(here.get(Calendar.YEAR), here.get(Calendar.MONTH), here.get(Calendar.DAY_OF_MONTH))
            timeInMillis
        }
    }
    val thisYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = from.takeIf { it > 0L },
        initialSelectedEndDateMillis = to.takeIf { it > 0L },
        // Spotify's own history can reach back to its first year.
        yearRange = 2008..thisYear,
        selectableDates = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= today
                override fun isSelectableYear(year: Int): Boolean = year <= thisYear
            }
        },
    )
    val start = state.selectedStartDateMillis
    val colors = DatePickerDefaults.colors(
        containerColor = Immersive.Raised,
        selectedDayContainerColor = Immersive.Accent, selectedDayContentColor = Immersive.OnAccent,
        dayInSelectionRangeContainerColor = Immersive.Accent.copy(alpha = 0.25f), dayInSelectionRangeContentColor = Immersive.Text,
        todayContentColor = Immersive.AccentInk,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(enabled = start != null, onClick = { if (start != null) onPicked(start, state.selectedEndDateMillis ?: start) }) {
                Text(stringResource(R.string.history_trip_done), style = Immersive.BodyStrong.copy(color = Immersive.AccentInk))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), style = Immersive.BodyStrong) } },
        colors = colors,
    ) {
        DateRangePicker(state = state, modifier = Modifier.weight(1f), title = null, colors = colors)
    }
}
