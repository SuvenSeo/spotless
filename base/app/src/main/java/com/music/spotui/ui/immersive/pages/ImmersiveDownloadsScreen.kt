package com.music.spotui.ui.immersive.pages

import androidx.compose.runtime.saveable.rememberSaveable
import com.music.spotui.ui.immersive.components.rememberKept
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.offline.OfflineDownloader
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.offline.OfflineTrack
import com.music.spotui.data.offline.selectDownloadQueue
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.ui.components.FindQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.music.spotui.di.Haptics
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.DownloadBadge
import com.music.spotui.ui.components.FastScrollbar
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersivePlayShuffleButtons
import com.music.spotui.ui.immersive.components.ImmersiveSongRow
import com.music.spotui.ui.immersive.components.ImmersiveRowDividerInset
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.screens.ImmersiveRowDivider
import com.music.spotui.ui.immersive.shell.ImmersiveLargeTitle
import com.music.spotui.ui.immersive.shell.ImmersiveBarAction
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.navigation.Routes

private class DownloadRows(
    val rows: List<OfflineTrack> = emptyList(),
    val songs: Map<OfflineTrack, SongsModel> = emptyMap(),
    val bytes: Long = 0L,
)

/**
 * "Downloaded" of the Immersive look, replacing the Classic `DownloadsScreen`: a large title with
 * the count and size, Play / Shuffle pills, the notice cards (SpotiFLAC verification, stop all),
 * the songs still on their way and the downloaded songs, played from the phone by [LocalPlayer].
 * A downloaded row swipes away to un-download it; its menu is the song sheet.
 */
@Composable
fun ImmersiveDownloadsScreen(navController: NavController) {
    val context = LocalContext.current
    val title = stringResource(R.string.collection_downloaded)
    // The persistent snapshot changes only with the library, never on progress. Sort and
    // resolve local artwork on IO, reusing the results for unchanged songs on the next insert.
    val stored = OfflineStore.tracks.toMap()
    val leaving = DownloadRemovals.hidden.toMap()
    val snapshot = remember(stored, leaving) { if (leaving.isEmpty()) stored else stored - leaving.keys }
    val folder = OfflineStore.folderGeneration
    // Kept while the page is on the back stack: its rows are there, and its place, when Back returns.
    var content by rememberKept("downloads:$folder") { mutableStateOf(DownloadRows()) }
    LaunchedEffect(folder, snapshot) {
        val previous = content
        val next = withContext(Dispatchers.IO) {
            val rows = snapshot.values.sortedByDescending { it.addedAt }
            val songs = rows.associateWith { t ->
                ensureActive()
                previous.songs[t] ?: OfflineStore.toSong(t)
            }
            DownloadRows(rows, songs, rows.sumOf { it.bytes })
        }
        if (folder == OfflineStore.folderGeneration) content = next
    }
    val tracks = content.rows
    // The queue as shown, recomputed when it or a download's state moves rather than at each
    // progress write of a running one, of which there are several a second.
    val waiting by remember {
        derivedStateOf { OfflineDownloader.requests.values.filter { !OfflineStore.tracks.containsKey(it.trackId) } }
    }
    // Only queued or running songs can be stopped; a failed one has nothing left to cancel.
    val stoppable by remember {
        derivedStateOf {
            waiting.any {
                val s = OfflineStore.status[it.trackId]
                s == OfflineStatus.Queued || s is OfflineStatus.Downloading
            }
        }
    }
    var menuSong by remember { mutableStateOf<SongsModel?>(null) }
    // Turned when a swiped row has to come back into place (a downloaded list still holds the song).
    var bounce by remember { mutableIntStateOf(0) }
    var stopping by remember { mutableStateOf(false) }
    if (stopping) ImmersiveAlertDialog(
        onDismissRequest = { stopping = false },
        title = { Text(stringResource(R.string.downloads_stop_all_title), style = Immersive.Headline) },
        text = { Text(pluralStringResource(R.plurals.browse_stop_downloads, waiting.size, waiting.size), style = Immersive.Body) },
        confirmButton = {
            TextButton(onClick = { stopping = false; OfflineDownloader.stopAll() }) {
                Text(stringResource(R.string.downloads_stop_all_title), style = Immersive.BodyStrong.copy(color = Immersive.Destructive))
            }
        },
        dismissButton = {
            TextButton(onClick = { stopping = false }) {
                Text(stringResource(R.string.browse_keep_downloading), style = Immersive.BodyStrong.copy(color = Immersive.AccentInk))
            }
        },
    )
    // Reported: the search of the Immersive look found songs in the whole catalogue, not here.
    // The page's own find field, as Local Files has.
    var find by rememberSaveable { mutableStateOf("") }
    var results by remember(folder) { mutableStateOf(Triple("", content, emptyList<OfflineTrack>())) }
    LaunchedEffect(content, find) {
        val source = content
        val query = find
        val filtered = withContext(Dispatchers.Default) {
            val match = FindQuery.compile(query)
            if (match.isEmpty) source.rows else source.rows.filter {
                ensureActive()
                match.matches(it.title, it.artist, it.album)
            }
        }
        results = Triple(query, source, filtered)
    }
    // Before the first answer there is nothing found yet, which is not "nothing found".
    val unfiltered = find.isBlank() || results.first.isBlank()
    val shown = if (unfiltered) tracks else results.third
    val visibleContent = if (unfiltered) content else results.second
    val scope = rememberCoroutineScope()
    var preparation by remember { mutableStateOf<Job?>(null) }
    var playingFilter by remember(folder) { mutableStateOf("") }
    menuSong?.let { sel ->
        ImmersiveSongOptionsSheet(song = sel, navController = navController, context = context, onDismiss = { menuSong = null })
    }
    fun play(picked: OfflineTrack? = null, shuffle: Boolean = false) {
        if (shown.isEmpty() || (find.isNotBlank() && results.first != find)) return
        preparation?.cancel()
        val owner = LibraryIndex.generation
        val query = find
        val only = StrictLosslessPref.onlyOn
        preparation = scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val token = SongPlayer.beginDownloadStart()
            try {
                val prepared = withContext(Dispatchers.IO) {
                    val selected = selectDownloadQueue(shown, picked, shuffle) { t ->
                        ensureActive()
                        OfflineStore.tracks[t.trackId] == t && OfflineStore.isPlayableDownload(t.trackId, only)
                    } ?: return@withContext null
                    val local = selected.rows.map { ensureActive(); OfflineStore.toLocalTrack(it) }
                    Triple(selected, local, LocalPlayer.prepareItems(local))
                }
                if (!SongPlayer.downloadStartCurrent(token) || owner != LibraryIndex.generation ||
                    folder != OfflineStore.folderGeneration || query != find || only != StrictLosslessPref.onlyOn) return@launch
                if (prepared == null) {
                    if (only) com.music.spotui.ui.feedback.Feedback.show(context, R.string.strict_lossless_unavailable, long = true)
                    return@launch
                }
                val (selected, local, media) = prepared
                val latest = OfflineStore.tracks.toMap()
                if (latest !== stored && selected.rows.any { latest[it.trackId] != it }) return@launch
                playingFilter = query
                LocalPlayer.play(local, selected.index, shuffle = shuffle, context = title,
                    savedOrder = null, preparedItems = media)
            } finally {
                SongPlayer.finishDownloadStart(token)
            }
        }
    }

    val listState = rememberLazyListState()
    ImmersivePageFrame {
        if (snapshot.isEmpty() && tracks.isEmpty() && waiting.isEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
            ) {
                Image(
                    painterResource(R.drawable.downloads_cover), null,
                    modifier = Modifier.size(120.dp).clip(Immersive.CoverMedium),
                )
                // Downloads come from an extension: with none installed, the next step is the store,
                // not a song's menu where Download would only fail.
                val noSource = !com.music.spotui.extensions.Extensions.hasDownloadSource()
                Text(
                    stringResource(if (noSource) R.string.downloads_need_source_title else R.string.downloads_empty_title),
                    style = Immersive.Title, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 24.dp),
                )
                Text(
                    stringResource(if (noSource) R.string.downloads_need_source_detail else R.string.downloads_empty_subtitle),
                    style = Immersive.Subhead, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
                com.music.spotui.ui.immersive.components.ImmersiveButton(
                    text = stringResource(if (noSource) R.string.downloads_open_extensions else R.string.downloads_browse_library),
                    onClick = {
                        navController.navigate(if (noSource) Routes.Extensions.route else Routes.Library.route) { launchSingleTop = true }
                    },
                    filled = true,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome),
                modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
            ) {
                item(key = "downloads:title") {
                    // Off the store itself: the rows are a moment behind, and read "0 songs" until then.
                    val n = snapshot.size
                    val size = Formatter.formatShortFileSize(context, remember(snapshot) { snapshot.values.sumOf { it.bytes } })
                    ImmersiveLargeTitle(
                        title = title,
                        subtitle = pluralStringResource(R.plurals.local_files_count, n, n) + " · " +
                            stringResource(R.string.downloads_size, size),
                    )
                    Text(
                        stringResource(R.string.downloads_source),
                        style = Immersive.Caption,
                        modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(bottom = 14.dp),
                    )
                }
                if (tracks.isNotEmpty()) item(key = "downloads:buttons") {
                    // The player, read in the item that shows it: a track change redraws these buttons.
                    val playingHere = LocalPlayer.active.value && LocalPlayer.contextName == title && playingFilter == find
                    ImmersivePlayShuffleButtons(
                        onPlay = {
                            when {
                                playingHere && SongPlayer.isPlaying() -> SongPlayer.pause()
                                playingHere -> SongPlayer.play()
                                else -> play()
                            }
                        },
                        onShuffle = { play(shuffle = true) },
                        modifier = Modifier.padding(bottom = 14.dp),
                    )
                }
                if (tracks.isNotEmpty()) item(key = "downloads:find") {
                    com.music.spotui.ui.immersive.components.ImmersiveSearchField(
                        query = find, onQueryChange = { find = it }, onSubmit = {},
                        placeholder = stringResource(R.string.immersive_detail_find),
                        modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp),
                    )
                }
                // No extension gives download files: say it where downloads would fail.
                if (!com.music.spotui.extensions.Extensions.hasDownloadSource()) item(key = "source") {
                    NoticeCard(
                        title = stringResource(R.string.downloads_need_source),
                        detail = null,
                        onClick = { navController.navigate(Routes.Extensions.route) },
                    )
                }
                // One tap empties the queue; the songs already downloaded stay untouched.
                if (stoppable) item(key = "stop_all") {
                    NoticeCard(
                        title = stringResource(R.string.downloads_stop_all_title),
                        detail = stringResource(R.string.downloads_stop_all_detail),
                        icon = true,
                        onClick = { Haptics.click(); stopping = true },
                    )
                }
                // Songs still on their way (or that could not be downloaded).
                items(waiting, key = { "w:" + it.trackId }) { r ->
                    // Per row, derived: one download's progress tick invalidates its own row, not
                    // every row in flight (a SnapshotStateMap read plain records the whole map).
                    val status by remember(r.trackId) { derivedStateOf { OfflineStore.status[r.trackId] } }
                    val line = when (val now = status) {
                        OfflineStatus.Queued -> stringResource(R.string.browse_download_waiting)
                        is OfflineStatus.Downloading -> if (now.progress < 0f) stringResource(R.string.download_notification_downloading)
                            else stringResource(R.string.browse_download_percent, (now.progress * 100).toInt().coerceIn(0, 100))
                        OfflineStatus.Unavailable -> stringResource(R.string.download_unavailable)
                        OfflineStatus.Failed ->
                            (OfflineStore.notAnswering[r.trackId]?.let { stringResource(R.string.download_source_not_answering, it) }
                                ?: stringResource(R.string.download_badge_error_content_description))
                        else -> stringResource(R.string.download_notification_downloading)
                    }
                    ImmersiveListRow(
                        title = r.title,
                        subtitle = line,
                        imageUrl = r.coverUrl,
                        round = false,
                        onClick = { if (status == OfflineStatus.Failed) OfflineDownloader.retry(r.trackId) },
                        modifier = removableRow(),
                        trailing = {
                            if (status == OfflineStatus.Failed) Text(
                                stringResource(R.string.download_retry),
                                style = Immersive.Subhead.copy(color = Immersive.AccentInk, fontWeight = FontWeight.Medium),
                                modifier = Modifier
                                    .immersiveClickable(onClick = { Haptics.click(); OfflineDownloader.retry(r.trackId) })
                                    .heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically)
                                    .padding(horizontal = 8.dp),
                            ) else DownloadBadge(status, size = 20.dp)
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.download_cancel),
                                tint = Immersive.TextSecondary,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .immersiveClickable(onClick = { Haptics.click(); OfflineDownloader.cancel(r.trackId) }, pressedScale = 0.9f)
                                    .padding(14.dp),
                            )
                        },
                    )
                }
                if (shown.isEmpty() && find.isNotBlank()) item(key = "downloads:find-empty") {
                    com.music.spotui.ui.immersive.components.ImmersiveMessageState(stringResource(R.string.assisted_curation_search_empty_view_no_result_title, find.trim()))
                }
                itemsIndexed(shown, key = { _, t -> t.trackId }, contentType = { _, _ -> "download" }) { i, t ->
                    // The player, read in the row that shows it: a track change redraws one row.
                    val current = LocalPlayer.active.value &&
                        SongPlayer.nowPlaying.value.uri == "local:${OfflineStore.localIdOf(t.trackId)}"
                    val song = visibleContent.songs[t] ?: return@itemsIndexed
                    Column(removableRow()) {
                        ImmersiveSwipeToRemove("${t.trackId}:$bounce", onRemove = {
                            if (!DownloadRemovals.remove(context, t.trackId)) bounce++
                        }) {
                            ImmersiveSongRow(
                                song = song,
                                playing = current && SongPlayer.isPlaying(),
                                current = current,
                                onClick = { play(t) },
                                onMore = { menuSong = song },
                            )
                        }
                        if (i < shown.lastIndex) ImmersiveRowDivider(ImmersiveRowDividerInset)
                    }
                }
            }
            FastScrollbar(listState, Modifier.align(Alignment.CenterEnd))
        }
        ImmersiveTopBar(title = title, listState = listState, onBack = { navController.navigateUp() }) {
            ImmersiveBarAction(
                Icons.Rounded.AutoAwesome, stringResource(R.string.settings_smart_downloads_title),
                onClick = { navController.navigate(Routes.SmartDownloads.route) },
            )
        }
    }
}

/** A rounded notice under the buttons: a title, an optional detail line and, with [icon], a cross. */
@Composable
private fun NoticeCard(title: String, detail: String?, onClick: () -> Unit, icon: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(horizontal = Immersive.Gutter, vertical = 6.dp)
            .fillMaxWidth()
            .immersiveClickable(onClick = onClick, pressedScale = 0.98f)
            .clip(Immersive.Card)
            .background(Immersive.Raised)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Immersive.Body.copy(fontSize = 14.sp, lineHeight = 19.sp))
            if (detail != null) Text(detail, style = Immersive.Caption)
        }
        if (icon) {
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Rounded.Close, contentDescription = title, tint = Immersive.TextSecondary, modifier = Modifier.size(20.dp))
        }
    }
}
