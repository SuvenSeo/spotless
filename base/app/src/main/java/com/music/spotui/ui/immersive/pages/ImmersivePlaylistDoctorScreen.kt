package com.music.spotui.ui.immersive.pages

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.library.DoctorFinding
import com.music.spotui.data.library.DoctorPlaylist
import com.music.spotui.data.library.PlaylistBackup
import com.music.spotui.data.library.PlaylistDoctor
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveLargeTitle
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.text.DateFormat
import java.util.Date

/**
 * The Playlist doctor: what is wrong with the playlists — a song twice, the same playlist saved
 * twice, two lists that are the same in another order, rows Spotify no longer plays, empty or
 * untouched playlists, phone files that are gone — with one action each, plus a whole-library
 * backup (one JSON file) and a restore. Every action goes through the same playlist calls the
 * app's own edits use: nothing here is written to Spotify that Spotify cannot do.
 */
@Composable
fun ImmersivePlaylistDoctorScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var generation by remember { mutableIntStateOf(0) }
    var playlists by remember { mutableStateOf<List<DoctorPlaylist>>(emptyList()) }
    var findings by remember { mutableStateOf<List<DoctorFinding>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0 to 0) }
    var busy by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Ask?>(null) }

    fun say(text: String) = com.music.spotui.ui.feedback.Feedback.show(context, text)

    LaunchedEffect(generation) {
        loading = true
        failure = null
        progress = 0 to 0
        runCatching { PlaylistDoctor.snapshots { done, total -> progress = done to total } }
            .onSuccess { read ->
                playlists = read
                findings = DoctorRulesUi.find(read, PlaylistDoctor.missingLocalFiles(context))
                loading = false
            }
            .onFailure {
                failure = it.message ?: it.javaClass.simpleName
                loading = false
            }
    }

    /** Runs one action off the list, says how it went, and reads the playlists again. */
    fun act(key: String, success: String, block: suspend () -> Boolean) {
        scope.launch {
            busy = key
            val ok = runCatching { block() }.getOrDefault(false)
            busy = null
            say(if (ok) success else context.getString(R.string.doctor_failed))
            if (ok) generation++
        }
    }

    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "restore"
            val text = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
            }
            val json = text
            if (json == null) say(context.getString(R.string.doctor_failed))
            else {
                val (created, songs) = PlaylistDoctor.restore(json, playlists)
                say(context.getString(R.string.doctor_restore_done, created, songs))
                if (created > 0) generation++
            }
            busy = null
        }
    }

    val title = stringResource(R.string.playlist_doctor_title)
    // Read here, where a composable may: the groups are built inside the list, which is not one.
    val groupHeaders = DoctorKind.entries.associateWith { stringResource(it.header) }
    val groupFooters = DoctorKind.entries.associateWith { stringResource(it.footer) }
    val listState = rememberLazyListState()
    ImmersivePageFrame {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
        ) {
            immersiveLargeTitle(title)
            item(key = "doctor:intro") {
                Text(
                    stringResource(R.string.doctor_intro),
                    style = Immersive.Subhead.copy(color = Immersive.TextSecondary),
                    modifier = Modifier.padding(horizontal = Immersive.Gutter + 6.dp).padding(top = 10.dp),
                )
            }

            when {
                loading && progress.second == 0 -> item(key = "doctor:loading") {
                    ImmersiveMessageState(stringResource(R.string.doctor_checking_start))
                }
                loading -> item(key = "doctor:progress") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 14.dp)) {
                        Text(
                            stringResource(R.string.doctor_checking, progress.first, progress.second),
                            style = Immersive.Caption.copy(color = Immersive.TextSecondary),
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { if (progress.second <= 0) 0f else progress.first.toFloat() / progress.second },
                            modifier = Modifier.fillMaxWidth(),
                            color = Immersive.Accent,
                            trackColor = Immersive.Separator,
                            drawStopIndicator = {},
                        )
                    }
                }
                failure != null -> item(key = "doctor:failed") {
                    ImmersiveMessageState(
                        message = com.music.spotui.ui.immersive.components.ErrorCopy.of(failure.orEmpty()),
                        actionLabel = stringResource(R.string.home_retry),
                        onAction = { generation++ },
                    )
                }
                else -> {
                    if (findings.isEmpty()) item(key = "doctor:clean") {
                        ImmersiveMessageState(stringResource(R.string.doctor_all_clean))
                    } else {
                        item(key = "doctor:summary", contentType = "section-header") {
                            com.music.spotui.ui.immersive.components.SectionHeader(
                                stringResource(R.string.doctor_summary, playlists.size, findings.size),
                            )
                        }
                        val kinds = DoctorKind.entries
                        kinds.forEach { kind ->
                            val rows = findings.filter { kind.holds(it) }
                            if (rows.isEmpty()) return@forEach
                            immersiveGroup("doctor:${kind.name}", header = groupHeaders[kind],
                                footer = groupFooters[kind]) {
                                rows.forEach { finding ->
                                    row {
                                        FindingRow(
                                            finding = finding,
                                            busy = busy,
                                            say = { say(it) },
                                            act = { key, success, block -> act(key, success, block) },
                                            confirm = { confirm = it },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "doctor:playlists-header", contentType = "section-header") {
                        com.music.spotui.ui.immersive.components.SectionHeader(stringResource(R.string.doctor_playlists_header))
                    }
                    immersiveGroup("doctor:playlists", footerRes = R.string.doctor_playlists_footer) {
                        playlists.forEach { p ->
                            row {
                                ImmersiveGroupRow(
                                    title = p.name,
                                    detail = stringResource(R.string.doctor_playlist_detail, p.tracks.size),
                                    icon = Icons.Rounded.PlaylistPlay,
                                    trailing = {
                                        ImmersiveButton(
                                            text = stringResource(R.string.doctor_action_m3u),
                                            onClick = {
                                                scope.launch {
                                                    val ok = runCatching {
                                                        val text = PlaylistBackup.m3u(p.name, p.tracks.map {
                                                            PlaylistBackup.Track(it.uri, it.title, it.artist, it.album, it.durationMs)
                                                        })
                                                        shareText(context, "${safeFileName(p.name)}.m3u", "audio/x-mpegurl", text)
                                                        true
                                                    }.getOrDefault(false)
                                                    if (!ok) say(context.getString(R.string.doctor_failed))
                                                }
                                            },
                                            filled = false,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (!loading && failure == null) {
                immersiveGroup("doctor:tools", headerRes = R.string.doctor_tools_header) {
                    row {
                        ImmersiveGroupRow(
                            title = stringResource(R.string.doctor_backup_title),
                            detail = stringResource(R.string.doctor_backup_detail),
                            icon = Icons.Rounded.CloudUpload,
                            enabled = busy == null,
                            onClick = {
                                scope.launch {
                                    busy = "backup"
                                    val ok = runCatching {
                                        val json = PlaylistDoctor.backup(playlists)
                                        shareText(context, backupName(), "application/json", json)
                                        true
                                    }.getOrDefault(false)
                                    busy = null
                                    if (!ok) say(context.getString(R.string.doctor_failed))
                                }
                            },
                        )
                    }
                    row {
                        ImmersiveGroupRow(
                            title = stringResource(R.string.doctor_restore_title),
                            detail = stringResource(R.string.doctor_restore_detail),
                            icon = Icons.Rounded.Download,
                            enabled = busy == null,
                            onClick = { restore.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        )
                    }
                }
            }
            if (busy != null) item(key = "doctor:busy") {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Immersive.Accent, trackColor = Immersive.Separator)
            }
        }
        ImmersiveTopBar(title = title, listState = listState, onBack = { navController.navigateUp() })
    }

    confirm?.let { ask ->
        ImmersiveAlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(ask.title) },
            text = ask.detail.takeIf { it.isNotBlank() }?.let { detail ->
                { Text(detail, modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) }
            },
            confirmButton = {
                TextButton(onClick = { confirm = null; ask.action() }) {
                    Text(ask.button, color = Immersive.Destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.doctor_cancel), color = Immersive.TextSecondary) }
            },
        )
    }
}

/** What a finding's button is about to do, shown before it is done. */
private class Ask(val title: String, val detail: String, val button: String, val action: () -> Unit)

/** The titles a removal takes, one a line. */
private fun listed(titles: List<String>): String = titles.filter { it.isNotBlank() }.joinToString("\n") { "• $it" }

/** One finding as a row: what it is, which playlists, and the one action it offers. */
@Composable
private fun FindingRow(
    finding: DoctorFinding,
    busy: String?,
    say: (String) -> Unit,
    act: (String, String, suspend () -> Boolean) -> Unit,
    confirm: (Ask) -> Unit,
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val enabled = busy == null
    // The single action a finding offers, or nothing when Spotify would refuse it.
    var label: String? = null
    var run: (() -> Unit)? = null
    when (finding) {
        is DoctorFinding.Duplicates -> if (finding.uids.isNotEmpty()) {
            label = resources.getString(R.string.doctor_action_clean)
            run = {
                val n = finding.uids.size
                confirm(Ask(
                    resources.getQuantityString(R.plurals.browse_doctor_remove_copies, n, n, finding.playlist.name),
                    resources.getString(R.string.browse_doctor_first_stays) + "\n\n" + listed(finding.titles),
                    resources.getString(R.string.doctor_action_remove),
                ) {
                    act(finding.key, resources.getString(R.string.doctor_done_removed, n)) {
                        PlaylistDoctor.removeRows(finding.playlist.id, finding.uids)
                    }
                })
            }
        }
        is DoctorFinding.Unplayable -> if (finding.uids.isNotEmpty()) {
            label = resources.getString(R.string.doctor_action_remove)
            run = {
                val n = finding.uids.size
                // The finding names a few of them; the preview names every row that goes.
                val gone = finding.uids.toSet()
                confirm(Ask(
                    resources.getQuantityString(R.plurals.browse_doctor_remove_songs, n, n, finding.playlist.name),
                    listed(finding.playlist.tracks.filter { it.uid in gone }.map { it.title }),
                    resources.getString(R.string.doctor_action_remove),
                ) {
                    act(finding.key, resources.getString(R.string.doctor_done_removed, n)) {
                        PlaylistDoctor.removeRows(finding.playlist.id, finding.uids)
                    }
                })
            }
        }
        is DoctorFinding.SameTwice -> {
            label = resources.getString(R.string.doctor_action_merge)
            run = { confirm(mergeAsk(context, finding.first, finding.second) { target, source ->
                act(finding.key, resources.getString(R.string.doctor_done_merged)) { PlaylistDoctor.merge(target, source) }
            }) }
        }
        is DoctorFinding.NearIdentical -> {
            label = resources.getString(R.string.doctor_action_merge)
            run = { confirm(mergeAsk(context, finding.first, finding.second) { target, source ->
                act(finding.key, resources.getString(R.string.doctor_done_merged)) { PlaylistDoctor.merge(target, source) }
            }) }
        }
        is DoctorFinding.Empty -> {
            label = resources.getString(R.string.doctor_action_delete)
            run = { confirm(Ask(resources.getString(R.string.doctor_confirm_delete, finding.playlist.name), "", label.orEmpty()) {
                act(finding.key, resources.getString(R.string.doctor_done_deleted)) { PlaylistDoctor.delete(finding.playlist.id) }
            }) }
        }
        is DoctorFinding.Stale -> {
            label = resources.getString(R.string.doctor_action_delete)
            run = { confirm(Ask(resources.getString(R.string.doctor_confirm_delete, finding.playlist.name), "", label.orEmpty()) {
                act(finding.key, resources.getString(R.string.doctor_done_deleted)) { PlaylistDoctor.delete(finding.playlist.id) }
            }) }
        }
        is DoctorFinding.MissingLocalFile -> if (finding.keys.isNotEmpty()) {
            label = resources.getString(R.string.doctor_action_clean_files)
            run = {
                val n = finding.keys.size
                confirm(Ask(
                    resources.getQuantityString(R.plurals.browse_doctor_remove_songs, n, n, finding.playlistName),
                    listed(finding.titles),
                    resources.getString(R.string.doctor_action_remove),
                ) {
                    act(finding.key, resources.getString(R.string.doctor_done_removed, n)) {
                        PlaylistDoctor.removeLocalFiles(finding.playlistId, finding.keys)
                    }
                })
            }
        }
    }

    ImmersiveGroupRow(
        title = titleOf(finding),
        detail = detailOf(finding),
        icon = when (finding) {
            is DoctorFinding.MissingLocalFile -> Icons.Rounded.DeleteOutline
            is DoctorFinding.Empty, is DoctorFinding.Stale -> Icons.Rounded.DeleteOutline
            else -> Icons.Rounded.PlaylistPlay
        },
        trailing = if (label != null && run != null) {
            {
                ImmersiveButton(text = label!!, onClick = run!!, filled = false, enabled = enabled)
            }
        } else null,
    )
}

@Composable
private fun titleOf(f: DoctorFinding): String = when (f) {
    is DoctorFinding.Duplicates -> stringResource(R.string.doctor_duplicates_title, f.playlist.name)
    is DoctorFinding.SameTwice -> stringResource(R.string.doctor_same_twice_title)
    is DoctorFinding.NearIdentical -> stringResource(R.string.doctor_near_title)
    is DoctorFinding.Unplayable -> stringResource(R.string.doctor_unplayable_title, f.playlist.name)
    is DoctorFinding.Empty -> stringResource(R.string.doctor_empty_title)
    is DoctorFinding.Stale -> stringResource(R.string.doctor_stale_title, f.playlist.name)
    is DoctorFinding.MissingLocalFile -> stringResource(R.string.doctor_local_title, f.playlistName)
}

@Composable
private fun detailOf(f: DoctorFinding): String = when (f) {
    is DoctorFinding.Duplicates -> stringResource(R.string.doctor_duplicates_detail, f.titles.joinToString(", "), f.uids.size)
    is DoctorFinding.SameTwice -> stringResource(R.string.doctor_same_twice_detail, f.first.name, f.second.name, f.first.tracks.size)
    is DoctorFinding.NearIdentical -> stringResource(
        R.string.doctor_near_detail, f.first.name, f.second.name, f.shared, f.onlyFirst, f.onlySecond,
    )
    is DoctorFinding.Unplayable -> f.titles.joinToString(", ")
    is DoctorFinding.Empty -> stringResource(R.string.doctor_empty_detail)
    is DoctorFinding.Stale -> stringResource(R.string.doctor_stale_detail, f.playlist.tracks.size, dateOf(f.lastUsedMs))
    is DoctorFinding.MissingLocalFile -> f.titles.joinToString(", ")
}

/** Which playlist keeps the songs: one of the user's own when possible, and the bigger of the two. */
private fun mergePair(a: DoctorPlaylist, b: DoctorPlaylist): Pair<DoctorPlaylist, DoctorPlaylist> = when {
    a.editable && !b.editable -> a to b
    b.editable && !a.editable -> b to a
    a.tracks.size >= b.tracks.size -> a to b
    else -> b to a
}

/** The preview of a merge: which playlist stays, which songs it gains and which playlist goes. */
private fun mergeAsk(
    context: Context,
    a: DoctorPlaylist,
    b: DoctorPlaylist,
    merge: (target: DoctorPlaylist, source: DoctorPlaylist) -> Unit,
): Ask {
    val (target, source) = mergePair(a, b)
    // The songs [PlaylistDoctor.merge] adds.
    val have = target.tracks.mapTo(HashSet()) { it.key }
    val added = source.tracks.filter { it.uri.startsWith("spotify:track:") && it.key !in have }.distinctBy { it.uri }
    val gains = if (added.isEmpty()) context.getString(R.string.browse_doctor_adds_none, target.name)
    else context.resources.getQuantityString(R.plurals.browse_doctor_adds, added.size, added.size, target.name) + "\n" + listed(added.map { it.title })
    return Ask(
        context.getString(R.string.browse_doctor_merge_title, source.name, target.name),
        gains + "\n\n" + context.resources.getQuantityString(
            R.plurals.browse_doctor_then_deletes, source.tracks.size, source.name, source.tracks.size,
        ),
        context.getString(R.string.doctor_action_merge),
    ) { merge(target, source) }
}

/** The groups of findings, in the order they are shown. */
private enum class DoctorKind(val header: Int, val footer: Int) {
    DUPLICATES(R.string.doctor_group_duplicates, R.string.doctor_group_duplicates_footer),
    SAME(R.string.doctor_group_same, R.string.doctor_group_same_footer),
    NEAR(R.string.doctor_group_near, R.string.doctor_group_near_footer),
    UNPLAYABLE(R.string.doctor_group_unplayable, R.string.doctor_group_unplayable_footer),
    EMPTY(R.string.doctor_group_empty, R.string.doctor_group_empty_footer),
    STALE(R.string.doctor_group_stale, R.string.doctor_group_stale_footer),
    LOCAL(R.string.doctor_group_local, R.string.doctor_group_local_footer);

    fun holds(f: DoctorFinding): Boolean = when (this) {
        DUPLICATES -> f is DoctorFinding.Duplicates
        SAME -> f is DoctorFinding.SameTwice
        NEAR -> f is DoctorFinding.NearIdentical
        UNPLAYABLE -> f is DoctorFinding.Unplayable
        EMPTY -> f is DoctorFinding.Empty
        STALE -> f is DoctorFinding.Stale
        LOCAL -> f is DoctorFinding.MissingLocalFile
    }
}

private object DoctorRulesUi {
    fun find(playlists: List<DoctorPlaylist>, local: List<DoctorFinding>): List<DoctorFinding> =
        com.music.spotui.data.library.DoctorRules.find(playlists, PlaylistDoctor.lastUsed()) + local
}

private fun dateOf(ms: Long): String =
    runCatching { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms)) }.getOrDefault("")

private fun safeFileName(name: String): String =
    name.replace(Regex("[^A-Za-z0-9._ -]"), "-").trim().ifBlank { "playlist" }

private fun backupName(): String {
    val today = runCatching { LocalDate.now().toString() }.getOrDefault("backup")
    return PlaylistBackup.fileName("spotless-playlists", "json", today)
}

/** Writes [text] to the app's shared cache and hands it to the share sheet. */
private fun shareText(context: Context, name: String, mime: String, text: String) {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, name)
    file.writeText(text)
    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, null).apply {
        if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { context.startActivity(chooser) } }
}
