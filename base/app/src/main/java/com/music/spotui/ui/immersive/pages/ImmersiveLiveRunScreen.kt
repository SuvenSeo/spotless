/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.local.LocalMusic
import com.music.spotui.run.LiveRun
import com.music.spotui.run.RunPicker
import com.music.spotui.run.RunSong
import com.music.spotui.run.TapTempo
import com.music.spotui.run.TempoLibrary
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle
import kotlin.math.roundToInt

/**
 * Live run: start and stop, the pace, and the songs it can choose from. The page is plain about how
 * few those are, because only songs with a known tempo count.
 */
@Composable
internal fun ImmersiveLiveRunScreen(navController: NavController) {
    val context = LocalContext.current
    val supported = remember { LiveRun.supported(context) }
    var filesAllowed by remember { mutableStateOf(LocalMusic.hasPermission(context)) }
    var stepsRefused by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        filesAllowed = LocalMusic.hasPermission(context)
        if (LiveRun.allowed(context)) stepsRefused = false
    }
    var songs by remember { mutableStateOf<List<RunSong>?>(null) }
    val tapped = TempoLibrary.tapped
    LaunchedEffect(filesAllowed, tapped) {
        val known = TempoLibrary.songs(context)
        songs = known
        LiveRun.update(known)
    }
    var tapping by remember { mutableStateOf<RunSong?>(null) }

    val askSteps = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        stepsRefused = !granted
        if (granted) LiveRun.start(context, songs.orEmpty())
    }
    val askFiles = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> filesAllowed = granted }

    ImmersivePage(title = stringResource(R.string.outside_run_title), onBack = { navController.navigateUp() }) {
        if (!supported) {
            immersiveBlock("unsupported") { ImmersiveMessageState(stringResource(R.string.outside_run_no_sensor)) }
            return@ImmersivePage
        }
        val known = songs
        immersiveBlock("run") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (LiveRun.on) RunNow() else Text(stringResource(R.string.outside_run_intro), style = Immersive.Subhead)
                if (stepsRefused) {
                    Text(stringResource(R.string.outside_run_permission), style = Immersive.Subhead)
                    ImmersiveButton(stringResource(R.string.outside_run_permission_open), modifier = Modifier.fillMaxWidth(), onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    })
                }
                if (LiveRun.on) {
                    ImmersiveButton(stringResource(R.string.outside_run_skip), onClick = { LiveRun.skipToMatch() },
                        modifier = Modifier.fillMaxWidth(), filled = true, enabled = LiveRun.cadence != null)
                    ImmersiveButton(stringResource(R.string.outside_run_stop), onClick = { LiveRun.stop() }, modifier = Modifier.fillMaxWidth())
                } else ImmersiveButton(
                    stringResource(R.string.outside_run_start), modifier = Modifier.fillMaxWidth(), filled = true, enabled = !known.isNullOrEmpty(),
                    onClick = {
                        if (LiveRun.allowed(context)) LiveRun.start(context, known.orEmpty())
                        else runCatching { askSteps.launch(Manifest.permission.ACTIVITY_RECOGNITION) }
                    },
                )
                // Too few songs is said before the start and during the run, not discovered on the road.
                if (known != null && known.size < RunPicker.ENOUGH_SONGS) Text(
                    if (known.isEmpty()) stringResource(R.string.outside_run_none)
                    else pluralStringResource(R.plurals.outside_run_few, known.size, known.size),
                    style = Immersive.Body,
                )
            }
        }
        immersiveGroup("songs", headerRes = R.string.outside_run_songs, footerRes = R.string.outside_run_songs_footer) {
            row {
                val fromTaps = known?.count { it.tapped } ?: 0
                val fromFiles = (known?.size ?: 0) - fromTaps
                if (known == null) ImmersiveGroupRow(stringResource(R.string.outside_run_reading))
                else ImmersiveGroupRow(
                    pluralStringResource(R.plurals.outside_run_from_files, fromFiles, fromFiles),
                    detail = pluralStringResource(R.plurals.outside_run_from_taps, fromTaps, fromTaps),
                )
            }
            if (!filesAllowed) row {
                ImmersiveGroupRow(stringResource(R.string.outside_run_allow_files), detail = stringResource(R.string.outside_run_allow_files_detail),
                    chevron = true, onClick = { runCatching { askFiles.launch(LocalMusic.permission) } })
            }
            row {
                val playing = TempoLibrary.playing()
                if (playing == null) ImmersiveGroupRow(stringResource(R.string.outside_run_tap_nothing), icon = Icons.Rounded.TouchApp)
                else ImmersiveGroupRow(stringResource(R.string.outside_run_tap_row), detail = titleLine(playing), icon = Icons.Rounded.TouchApp,
                    chevron = true, onClick = { tapping = playing })
            }
        }
        immersiveLazyGroup("tapped", tapped, rowKey = { it.key }, headerRes = R.string.outside_run_tapped_header) { song ->
            ImmersiveGroupRow(song.title, detail = song.artist, trailing = {
                Text(stringResource(R.string.outside_run_bpm, song.bpm.roundToInt()), style = Immersive.Subhead)
                Box(Modifier.size(48.dp).immersiveClickable(onClick = { TempoLibrary.forget(song.key) }), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.outside_run_forget, song.title), tint = Immersive.TextSecondary,
                        modifier = Modifier.size(20.dp))
                }
            })
        }
    }

    tapping?.let { song -> TapTempoSheet(song) { tapping = null } }
}

private fun titleLine(song: RunSong) = if (song.artist.isBlank()) song.title else "${song.title} · ${song.artist}"

/** The pace in large figures, and what comes next. */
@Composable
private fun RunNow() {
    val pace = LiveRun.cadence
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (pace == null) stringResource(R.string.outside_run_waiting) else pluralStringResource(R.plurals.outside_run_cadence, pace, pace),
            style = Immersive.LargeTitle)
        val next = LiveRun.upNext
        Text(
            when {
                next != null -> stringResource(R.string.outside_run_next, titleLine(next))
                pace == null -> stringResource(R.string.outside_run_waiting_detail)
                LiveRun.noMatch -> stringResource(R.string.outside_run_no_match)
                else -> stringResource(R.string.outside_run_choosing)
            },
            style = Immersive.Subhead,
        )
    }
}

/** Tapping along with a song: a wide pad, the tempo so far, and saving it once it can be trusted. */
@Composable
private fun TapTempoSheet(song: RunSong, onDismiss: () -> Unit) {
    val taps = remember(song.key) { TapTempo() }
    // The counter lives outside Compose: this is what a tap redraws.
    var count by remember(song.key) { mutableIntStateOf(0) }
    val bpm = remember(song.key, count) { taps.bpm() }
    ImmersiveSheet(onDismiss = onDismiss) {
        ImmersiveSheetTitle(song.title, subtitle = song.artist)
        Column(Modifier.padding(horizontal = 22.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 180.dp)
                    .immersiveClickable(onClick = { taps.tap(SystemClock.elapsedRealtime()); count++ }, pressedScale = 0.98f)
                    .clip(Immersive.Card).background(Immersive.PressedFill).padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (bpm != null) Text(stringResource(R.string.outside_run_bpm, bpm), style = Immersive.LargeTitle)
                    else if (count > 0 && taps.count < TapTempo.ENOUGH) {
                        val more = TapTempo.ENOUGH - taps.count
                        Text(pluralStringResource(R.plurals.outside_run_tap_more, more, more), style = Immersive.Headline)
                    }
                    Text(stringResource(R.string.outside_run_tap_pad), style = Immersive.Subhead, textAlign = TextAlign.Center)
                }
            }
            ImmersiveButton(stringResource(R.string.outside_run_tap_save), modifier = Modifier.fillMaxWidth(), filled = true, enabled = bpm != null, onClick = {
                bpm?.let { TempoLibrary.save(song, it) }
                onDismiss()
            })
            ImmersiveButton(stringResource(R.string.outside_run_tap_again), modifier = Modifier.fillMaxWidth(), enabled = count > 0, onClick = {
                taps.clear()
                count = 0
            })
        }
    }
}
