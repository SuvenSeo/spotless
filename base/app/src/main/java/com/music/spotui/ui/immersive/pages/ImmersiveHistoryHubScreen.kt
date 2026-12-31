/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.history.DontCount
import com.music.spotui.data.history.HistoryImporter
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.sheets.DontCountSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.ui.immersive.sheets.dontCountUntil
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.TripSoundtrackRoute
import com.music.spotui.ui.screens.num
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings > History in the Immersive look: "Don't count this", the import of Spotify's own
 * history and its removal, and the ways into what is made from the record.
 */
@Composable
internal fun ImmersiveHistoryHubScreen(navController: NavController) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val state by HistoryImporter.state.collectAsState()
    val changes by HistoryImporter.changes.collectAsState()
    val imported by produceState(0, changes) { value = withContext(Dispatchers.IO) { ListenHistory.importedCount() } }
    var choosing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    // A zip as Spotify sends it, or the files from inside it. Some file apps know neither type by
    // name, so any file can be picked and the reader says when it is the wrong one.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        HistoryImporter.start(context, files)
    }
    // How the last import went is said once: the next visit starts clean.
    DisposableEffect(Unit) { onDispose { HistoryImporter.seen() } }

    val quiet = dontCountUntil()
    ImmersivePage(title = stringResource(R.string.history_hub_title), onBack = { navController.popBackStack() }) {
        immersiveGroup("history:quiet", footerRes = R.string.history_quiet_footer) {
            row {
                ImmersiveSwitchRow(
                    stringResource(R.string.history_quiet_title), checked = quiet != null,
                    onChecked = { on -> if (on) choosing = true else DontCount.turnOff() },
                    detail = quiet ?: stringResource(R.string.history_quiet_detail),
                    detailColor = if (quiet != null) Immersive.AccentInk else Immersive.TextSecondary,
                )
            }
        }
        immersiveBlock("history:import") {
            ImportCard(state, imported, onChoose = { picker.launch(arrayOf("application/json", "application/zip", "application/x-zip-compressed", "*/*")) })
        }
        if (imported > 0) immersiveGroup("history:imported") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.history_import_remove), detail = stringResource(R.string.history_import_remove_detail),
                    icon = Icons.Rounded.DeleteOutline, destructive = true, enabled = !busy(state), onClick = { removing = true },
                )
            }
        }
        immersiveGroup("history:back", headerRes = R.string.history_hub_look_back) {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.history_trip_title), detail = stringResource(R.string.history_trip_detail),
                    icon = Icons.Rounded.DateRange, chevron = true, onClick = { navController.navigate(TripSoundtrackRoute.route) },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.recap2_title), detail = stringResource(R.string.history_hub_recap_detail),
                    icon = Icons.Rounded.AutoAwesome, chevron = true, onClick = { navController.navigate(Routes.RecapDashboard.route) },
                )
            }
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.history_title), detail = stringResource(R.string.history_hub_time_machine_detail),
                    icon = Icons.Rounded.Restore, chevron = true, onClick = { navController.navigate(Routes.History.route) },
                )
            }
        }
    }

    if (choosing) DontCountSheet(onDismiss = { choosing = false })
    if (removing) ImmersiveAlertDialog(
        onDismissRequest = { removing = false },
        title = { Text(stringResource(R.string.history_import_remove_ask), style = Immersive.Headline) },
        text = { Text(stringResource(R.string.history_import_remove_text), style = Immersive.Subhead) },
        confirmButton = {
            TextButton(onClick = {
                removing = false
                HistoryImporter.remove { ok ->
                    HistoryImporter.seen()
                    Feedback.show(context, resources.getString(if (ok) R.string.history_import_removed else R.string.history_import_remove_failed))
                }
            }) { Text(stringResource(R.string.history_import_remove_yes), style = Immersive.BodyStrong.copy(color = Immersive.Destructive)) }
        },
        dismissButton = {
            TextButton(onClick = { removing = false }) { Text(stringResource(R.string.cancel), style = Immersive.BodyStrong) }
        },
    )
}

private fun busy(state: HistoryImporter.State) = state is HistoryImporter.State.Reading || state is HistoryImporter.State.Joining

/** The import from start to end on one card: how to get the file, how far it is, and how it went. */
@Composable
private fun ImportCard(state: HistoryImporter.State, imported: Int, onChoose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(Immersive.Card).background(Immersive.Raised).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.history_import_title), style = Immersive.Headline)
        if (busy(state)) Progress(state) else {
            Column(
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when (state) {
                    is HistoryImporter.State.Done -> Outcome(state)
                    is HistoryImporter.State.Failed -> Text(
                        stringResource(when (state.problem) {
                            HistoryImporter.Problem.NOT_HISTORY -> R.string.history_import_not_history
                            HistoryImporter.Problem.SHORT_HISTORY -> R.string.history_import_short_kind
                            HistoryImporter.Problem.UNREADABLE -> R.string.history_import_unreadable
                            HistoryImporter.Problem.NOT_SAVED -> R.string.history_import_not_saved
                        }),
                        style = Immersive.Subhead.copy(color = Immersive.Destructive),
                    )
                    else -> Text(
                        if (imported > 0) pluralStringResource(R.plurals.history_import_have, imported, num(imported.toLong()))
                        else stringResource(R.string.history_import_how),
                        style = Immersive.Subhead,
                    )
                }
            }
            ImmersiveButton(
                stringResource(if (imported > 0) R.string.history_import_more else R.string.history_import_choose),
                onClick = onChoose, filled = imported == 0, modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(stringResource(R.string.history_import_privacy), style = Immersive.Caption.copy(color = Immersive.TextTertiary))
    }
}

@Composable
private fun Progress(state: HistoryImporter.State) {
    val reading = state as? HistoryImporter.State.Reading
    Text(
        stringResource(if (reading != null) R.string.history_import_reading else R.string.history_import_joining),
        style = Immersive.Subhead, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    val fraction = reading?.fraction
    val bar = Modifier.fillMaxWidth()
    if (fraction != null) LinearProgressIndicator(
        progress = { fraction }, modifier = bar, color = Immersive.Accent, trackColor = Immersive.Separator, drawStopIndicator = {},
    ) else LinearProgressIndicator(modifier = bar, color = Immersive.Accent, trackColor = Immersive.Separator)
    if (reading != null && reading.plays > 0) Text(
        pluralStringResource(R.plurals.history_import_found, reading.plays, num(reading.plays.toLong())), style = Immersive.Caption,
    )
    if (reading != null) ImmersiveButton(
        stringResource(R.string.cancel), onClick = HistoryImporter::cancel, modifier = Modifier.fillMaxWidth(),
    )
}

/** What came in, and a line for each kind of play that did not. */
@Composable
private fun Outcome(done: HistoryImporter.State.Done) {
    Text(
        if (done.added > 0) pluralStringResource(R.plurals.history_import_added, done.added, num(done.added.toLong()))
        else stringResource(R.string.history_import_added_none),
        style = Immersive.BodyStrong,
    )
    val left = listOf(
        R.plurals.history_import_already to done.alreadyHere, R.plurals.history_import_short to done.short,
        R.plurals.history_import_private to done.privateSession, R.plurals.history_import_quiet to done.paused,
    )
    for ((words, count) in left) if (count > 0) Text(pluralStringResource(words, count, num(count.toLong())), style = Immersive.Caption)
    if (done.incomplete) Text(stringResource(R.string.history_import_incomplete), style = Immersive.Caption)
}
