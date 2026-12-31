/* SPDX-License-Identifier: GPL-3.0-only */
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.music.spotui.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.transfer.CatalogTrack
import com.music.spotui.transfer.Confidence
import com.music.spotui.transfer.ExportText
import com.music.spotui.transfer.ImportController
import com.music.spotui.transfer.LibraryExport
import com.music.spotui.transfer.PlaylistResolver
import com.music.spotui.transfer.ResolvedRow
import com.music.spotui.transfer.RowState
import com.music.spotui.transfer.SpotifyCatalogSearch
import com.music.spotui.transfer.TransferWriter
import com.music.spotui.ui.components.LookSheet
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.pages.ImmersivePageFrame
import com.music.spotui.ui.immersive.pages.ImmersiveSegmentedControl
import com.music.spotui.ui.immersive.screens.ImmersiveChip
import com.music.spotui.ui.immersive.shell.ImmersiveLargeTitle
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.navigation.isImmersive
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppDestructive
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Import and export. Import reads a track list (CSV, JSON, M3U/M3U8, "Artist - Title" text),
 * looks every row up on Spotify and shows the matches for review; nothing is written to Spotify
 * until the user confirms. Export writes a playlist, an album, Liked Songs or the whole library
 * to CSV or JSON, through the system file picker or the share sheet.
 */
@Composable
fun TransferScreen(navController: NavController, initialTab: String = "import") {
    var tab by rememberSaveable { mutableStateOf(if (initialTab == "export") 1 else 0) }
    Column(Modifier.fillMaxSize().background(AppBackground).safeTopPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.accessibility_navigate_back), tint = AppText)
            }
            Text(
                stringResource(R.string.transfer_title), color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        androidx.compose.material3.TabRow(
            selectedTabIndex = tab, containerColor = Color.Transparent, contentColor = AppText,
            indicator = { positions ->
                TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(positions[tab]), color = AppAccent)
            },
            divider = { HorizontalDivider(color = tone(0xFF2A2A2A)) },
        ) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.transfer_tab_import), fontSize = 14.sp) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.transfer_tab_export), fontSize = 14.sp) })
        }
        if (tab == 0) TransferImportPane(navController) else TransferExportPane()
    }
}

/** [TransferScreen] in the Immersive look: the glass bar, the large title and the sliding selector over the same two panes. */
@Composable
internal fun ImmersiveTransferScreen(navController: NavController, initialTab: String = "import") {
    var tab by rememberSaveable { mutableStateOf(if (initialTab == "export") 1 else 0) }
    val title = stringResource(R.string.transfer_title)
    ImmersivePageFrame {
        Column(Modifier.fillMaxSize().immersiveHazeSource().padding(top = immersiveTopContentPadding())) {
            ImmersiveLargeTitle(title)
            ImmersiveSegmentedControl(
                options = listOf(stringResource(R.string.transfer_tab_import), stringResource(R.string.transfer_tab_export)),
                selectedIndex = tab, onSelect = { tab = it },
                modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(bottom = 8.dp),
            )
            if (tab == 0) TransferImportPane(navController, Immersive.BottomChrome) else TransferExportPane(Immersive.BottomChrome)
        }
        ImmersiveTopBar(title = title, collapse = { 0f }, onBack = { navController.popBackStack() })
    }
}

/** The panes' colours: the Classic palette as it was, the theme's own (light and dark) in the Immersive look. */
private object Pane {
    val text: Color @Composable get() = if (isImmersive()) Immersive.Text else AppText
    val muted: Color @Composable get() = if (isImmersive()) Immersive.TextSecondary else AppMuted
    val accent: Color @Composable get() = if (isImmersive()) Immersive.AccentInk else AppAccent
    val danger: Color @Composable get() = if (isImmersive()) Immersive.Destructive else AppDestructive
    val caution: Color @Composable get() = if (isImmersive()) Immersive.inkOf(Color(0xFFE0A030)) else Color(0xFFE0A030)
    @Composable fun line(classic: Long): Color = if (isImmersive()) Immersive.Separator else tone(classic)
}

/** A pane's button: the Classic Material one as it was, the look's own in Immersive. */
@Composable
private fun PaneButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    primary: Boolean = true,
    bold: Boolean = true,
    icon: ImageVector? = null,
) {
    if (isImmersive()) {
        if (busy) Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(22.dp), color = Immersive.AccentInk, strokeWidth = 2.dp)
        } else ImmersiveButton(text = label, onClick = onClick, modifier = modifier, icon = icon, filled = primary, enabled = enabled)
        return
    }
    val ink = if (primary) Color.White else AppText
    Button(
        enabled = enabled, onClick = onClick, modifier = modifier,
        colors = ButtonDefaults.buttonColors(containerColor = if (primary) AppAccent else tone(0xFF333333)),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
        else {
            if (icon != null) {
                Icon(icon, null, tint = AppText, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(label, color = ink, fontWeight = if (bold) FontWeight.Bold else null)
        }
    }
}

// ── Import ──

@Composable
private fun TransferImportPane(navController: NavController, bottom: Dp = 0.dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controller = remember { ImportController(PlaylistResolver(SpotifyCatalogSearch), SpotifyCatalogSearch) }
    val state by controller.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Int?>(null) }
    var filter by rememberSaveable { mutableStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }
    var writing by remember { mutableStateOf(false) }
    var written by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val file = withContext(Dispatchers.IO) { readImportFile(context, uri) }
            if (file == null) {
                controller.fail(context.getString(R.string.transfer_unreadable))
            } else {
                written = null
                name = file.first.substringBeforeLast('.').take(100).ifBlank { context.getString(R.string.transfer_playlist_name) }
                controller.load(file.first, file.second)
                controller.resolve()
            }
        }
    }

    val chosen = state.rows.count { it.accepted }
    if (state.rows.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(24.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Outlined.UploadFile, null, tint = Pane.muted, modifier = Modifier.size(56.dp).padding(bottom = 8.dp))
                Text(stringResource(R.string.transfer_import_empty_title), color = Pane.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.transfer_import_empty_detail), color = Pane.muted, fontSize = 14.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp),
                )
                PaneButton(
                    stringResource(R.string.transfer_choose_file), bold = false,
                    onClick = { picker.launch(arrayOf("text/*", "application/json", "audio/x-mpegurl", "application/vnd.apple.mpegurl", "application/octet-stream")) },
                )
                state.error?.let {
                    Text(it, color = Pane.danger, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
                }
            }
        return
    }

    // The Immersive bars float over the page: the form at its foot stays clear of them.
    Column(Modifier.fillMaxSize().padding(bottom = bottom)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.fileName, color = Pane.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = !state.resolving,
                    onClick = { picker.launch(arrayOf("text/*", "application/json", "audio/x-mpegurl", "application/vnd.apple.mpegurl", "application/octet-stream")) },
                ) { Text(stringResource(R.string.transfer_choose_another), color = Pane.accent, fontSize = 12.sp) }
            }
            Text(
                stringResource(R.string.transfer_summary, state.total, state.acceptedCount, state.uncertainCount, state.missingCount),
                color = Pane.muted, fontSize = 12.sp,
            )
            if (state.duplicates > 0 || state.skipped > 0) Text(
                stringResource(R.string.transfer_skipped, state.duplicates, state.skipped), color = Pane.muted, fontSize = 12.sp,
            )
            state.problems.firstOrNull()?.let { Text(it, color = Pane.muted, fontSize = 12.sp) }
            if (state.resolving) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { if (state.total == 0) 0f else state.resolvedCount.toFloat() / state.total },
                    modifier = Modifier.fillMaxWidth(), color = Pane.accent, trackColor = Pane.line(0xFF333333),
                )
                Text(
                    stringResource(R.string.transfer_matching, state.resolvedCount, state.total), color = Pane.muted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().then(if (isImmersive()) Modifier.horizontalScroll(rememberScrollState()) else Modifier).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isImmersive()) 8.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(stringResource(R.string.transfer_filter_all), filter == 0) { filter = 0 }
            FilterChip(stringResource(R.string.transfer_filter_review, state.uncertainCount), filter == 1) { filter = 1 }
            FilterChip(stringResource(R.string.transfer_filter_missing, state.missingCount), filter == 2) { filter = 2 }
        }
        Row(Modifier.fillMaxWidth().then(if (isImmersive()) Modifier.horizontalScroll(rememberScrollState()) else Modifier).padding(horizontal = 8.dp, vertical = 2.dp)) {
            TextButton(onClick = { controller.acceptAllHigh() }) { Text(stringResource(R.string.transfer_accept_high), color = Pane.accent, fontSize = 13.sp) }
            TextButton(onClick = { controller.dropUnmatched() }) { Text(stringResource(R.string.transfer_drop_unmatched), color = Pane.muted, fontSize = 13.sp) }
            TextButton(onClick = { controller.restoreAllDropped() }) { Text(stringResource(R.string.transfer_restore), color = Pane.muted, fontSize = 13.sp) }
        }
        HorizontalDivider(color = Pane.line(0xFF2A2A2A))

        val visible = state.rows.withIndex().filter { (_, row) ->
            when (filter) {
                1 -> row.state == RowState.UNCERTAIN
                2 -> row.match == null && !row.failed
                else -> true
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            itemsIndexed(visible, key = { _, item -> item.index }) { _, item ->
                ImportRow(
                    index = item.index, row = item.value,
                    onTap = { editing = item.index },
                    onAccept = { controller.accept(item.index) },
                    onDrop = { controller.drop(item.index) },
                    onRestore = { controller.restore(item.index) },
                )
            }
        }

        if (state.rows.isNotEmpty() && !state.resolving) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    placeholder = { Text(stringResource(R.string.transfer_playlist_name), color = Pane.muted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Pane.text, unfocusedTextColor = Pane.text, cursorColor = Pane.accent,
                        focusedBorderColor = Pane.accent, unfocusedBorderColor = Pane.line(0xFF3E3E3E),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                PaneButton(
                    stringResource(R.string.transfer_create_playlist, chosen),
                    enabled = chosen > 0 && !writing, busy = writing, modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val tracks = controller.selected()
                        if (tracks.isEmpty()) return@PaneButton
                        scope.launch {
                            writing = true
                            val result = runCatching { TransferWriter.createPlaylist(name, tracks) }
                            writing = false
                            written = result.fold(
                                onSuccess = {
                                    if (it.failed) context.getString(R.string.transfer_partial, it.added, tracks.size)
                                    else context.getString(R.string.transfer_created, it.added)
                                },
                                onFailure = { context.getString(R.string.transfer_failed) },
                            )
                            result.getOrNull()?.let { done ->
                                if (done.added > 0) navController.navigate(com.music.spotui.ui.navigation.playlistRoute(done.playlistUri.substringAfterLast(':')))
                            }
                        }
                    },
                )
                written?.let { Text(it, color = Pane.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
            }
        }
    }

    editing?.let { index ->
        val row = state.rows.getOrNull(index) ?: return@let
        AlternativesSheet(
            row = row,
            search = controller::search,
            current = controller,
            index = index,
            onPick = { candidate -> controller.replace(index, candidate); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun FilterChip(label: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    if (isImmersive()) {
        ImmersiveChip(if (count > 0) "$label $count" else label, selected = selected, onClick = onClick)
        return
    }
    Text(
        if (count > 0) "$label $count" else label,
        color = if (selected) Pane.text else Pane.muted, fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier
            .padding(end = 6.dp, top = 6.dp)
            .background(if (selected) tone(0xFF3A3A3A) else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(label, 0, selected, onClick)

@Composable
private fun ImportRow(
    index: Int,
    row: ResolvedRow,
    onTap: () -> Unit,
    onAccept: () -> Unit,
    onDrop: () -> Unit,
    onRestore: () -> Unit,
) {
    val dim = row.state == RowState.DROPPED
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onTap).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                row.source.title, color = if (dim) Pane.muted else Pane.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                row.source.artist.ifBlank { stringResource(R.string.transfer_no_artist) }, color = Pane.muted, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val match = row.match
            when {
                row.failed -> Text(stringResource(R.string.transfer_search_failed), color = Pane.danger, fontSize = 12.sp)
                match == null -> Text(stringResource(R.string.transfer_no_match), color = Pane.muted, fontSize = 12.sp)
                else -> {
                    Text(
                        "${match.title} • ${match.artist}" + (if (match.album.isNotBlank()) " • ${match.album}" else ""),
                        color = if (dim) Pane.muted else Pane.accent, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    // The file's own length against Spotify's: a different take is worth a look.
                    if (row.source.durationMs > 0 && match.durationMs > 0 &&
                        kotlin.math.abs(row.source.durationMs - match.durationMs) > 12_000
                    ) Text(
                        stringResource(
                            R.string.transfer_length_differs,
                            com.music.spotui.transfer.TrackText.formatDuration(row.source.durationMs),
                            com.music.spotui.transfer.TrackText.formatDuration(match.durationMs),
                        ),
                        color = Pane.caution, fontSize = 11.sp,
                    )
                }
            }
        }
        if (row.match != null && !row.failed) {
            Text(
                "${(row.score * 100).toInt()}%", color = confidenceColor(row.confidence), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        when {
            row.state == RowState.DROPPED -> TextButton(onClick = onRestore) { Text(stringResource(R.string.transfer_restore_one), color = Pane.accent, fontSize = 12.sp) }
            row.match == null -> TextButton(onClick = onDrop) { Text(stringResource(R.string.transfer_drop), color = Pane.muted, fontSize = 12.sp) }
            row.state == RowState.ACCEPTED -> IconButton(onClick = onDrop) { Icon(Icons.Filled.Check, stringResource(R.string.transfer_drop), tint = Pane.accent, modifier = Modifier.size(22.dp)) }
            else -> TextButton(onClick = onAccept) { Text(stringResource(R.string.transfer_accept), color = Pane.accent, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun confidenceColor(confidence: Confidence): Color = when (confidence) {
    Confidence.HIGH -> Pane.accent
    Confidence.MEDIUM -> Pane.caution
    Confidence.LOW -> Pane.danger
}

@Composable
private fun AlternativesSheet(
    row: ResolvedRow,
    index: Int,
    current: ImportController,
    search: suspend (String) -> List<CatalogTrack>,
    onPick: (CatalogTrack) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<CatalogTrack>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(query) {
        if (query.length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(420)
        searching = true
        results = search(query)
        searching = false
    }
    LookSheet(onDismissRequest = onDismiss, containerColor = tone(0xFF282828)) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                "${row.source.title}${if (row.source.artist.isNotBlank()) " — ${row.source.artist}" else ""}",
                color = Pane.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            row.source.album.takeIf { it.isNotBlank() }?.let {
                Text(stringResource(R.string.transfer_from_album, it), color = Pane.muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.transfer_search_spotify), color = Pane.muted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Pane.text, unfocusedTextColor = Pane.text, cursorColor = Pane.accent,
                    focusedBorderColor = Pane.accent, unfocusedBorderColor = Pane.line(0xFF3E3E3E),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            if (searching) CircularProgressIndicator(Modifier.padding(top = 8.dp).size(20.dp), color = Pane.accent, strokeWidth = 2.dp)
            val list = if (query.length >= 2) results else row.alternatives.map { it.track } + listOfNotNull(row.match)
            LazyColumn(Modifier.fillMaxWidth().height(340.dp).padding(top = 6.dp)) {
                items(list.distinctBy { it.id }, key = { it.id }) { track ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(track) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = Pane.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" • "),
                                color = Pane.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (track.id == row.match?.id) Icon(Icons.Filled.Check, null, tint = Pane.accent, modifier = Modifier.size(18.dp))
                    }
                    HorizontalDivider(color = Pane.line(0xFF333333))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                TextButton(onClick = { current.drop(index); onDismiss() }) { Text(stringResource(R.string.transfer_drop), color = Pane.danger) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.transfer_close), color = Pane.muted) }
            }
        }
    }
}

/** The file's name and text; null when it cannot be read or is too big for an import. */
private fun readImportFile(context: Context, uri: Uri): Pair<String, String>? {
    val name = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (col >= 0 && c.moveToFirst()) c.getString(col) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    val bytes = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(32 * 1024)
            while (out.size() <= MAX_IMPORT_BYTES) {
                val read = input.read(buf)
                if (read < 0) break
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }
    }.getOrNull() ?: return null
    if (bytes.size > MAX_IMPORT_BYTES) return null
    val text = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> String(bytes, Charsets.UTF_16LE)
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> String(bytes, Charsets.UTF_16BE)
        else -> String(bytes, Charsets.UTF_8)
    }
    return name to text
}

private const val MAX_IMPORT_BYTES = 8 * 1024 * 1024

// ── Export ──

@Composable
private fun TransferExportPane(bottom: Dp = 0.dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by rememberSaveable { mutableStateOf(0) }
    var format by rememberSaveable { mutableStateOf(0) }
    var playlists by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var albums by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var chosen by remember { mutableStateOf<Pair<String, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun prepare(text: String, baseName: String) {
        pending = baseName to text
    }

    fun writeTo(uri: Uri) {
        val job = pending ?: return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(job.second.toByteArray(Charsets.UTF_8)) }
                }.isSuccess
            }
            pending = null
            message = context.getString(if (ok) R.string.transfer_saved else R.string.transfer_save_failed)
        }
    }

    val csvPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> if (uri != null) writeTo(uri) }
    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) writeTo(uri) }

    fun export(share: Boolean) {
        scope.launch {
            busy = true
            message = null
            val name = when (source) {
                0 -> "Liked Songs"
                1 -> chosen?.second ?: "Playlist"
                2 -> chosen?.second ?: "Album"
                else -> "Spotless library"
            }
            val rows = withContext(Dispatchers.IO) {
                runCatching {
                    when (source) {
                        0 -> LibraryExport.liked()
                        1 -> chosen?.first?.let { LibraryExport.playlist(it) } ?: emptyList()
                        2 -> chosen?.first?.let { LibraryExport.album(it) } ?: emptyList()
                        else -> LibraryExport.wholeLibrary()
                    }
                }.getOrDefault(emptyList())
            }
            busy = false
            if (rows.isEmpty()) {
                message = context.getString(R.string.transfer_nothing_to_export)
                return@launch
            }
            val text = if (format == 0) ExportText.csv(rows)
            else ExportText.json(rows, name, java.time.Instant.now().toString())
            val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "-").ifBlank { "Spotless" }
            val fileName = "$safe.${if (format == 0) "csv" else "json"}"
            if (share) {
                val file = withContext(Dispatchers.IO) { runCatching { writeShared(context, fileName, text) }.getOrNull() }
                if (file == null) message = context.getString(R.string.transfer_save_failed)
                else {
                    val uri = runCatching {
                        androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    }.getOrNull()
                    if (uri == null) message = context.getString(R.string.transfer_save_failed)
                    else {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = if (format == 0) "text/csv" else "application/json"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, name)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(send, context.getString(R.string.transfer_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        message = context.getString(R.string.transfer_shared, rows.size)
                    }
                }
            } else {
                prepare(text, fileName)
                if (format == 0) csvPicker.launch(fileName) else jsonPicker.launch(fileName)
            }
        }
    }

    LaunchedEffect(source) {
        if (source == 1 && playlists == null) playlists = withContext(Dispatchers.IO) { runCatching { LibraryExport.playlists() }.getOrDefault(emptyList()) }
        if (source == 2 && albums == null) albums = withContext(Dispatchers.IO) { runCatching { LibraryExport.albums() }.getOrDefault(emptyList()) }
        if (source < 2) chosen = null
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.transfer_export_source), color = Pane.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        SourceRows(
            labels = listOf(
                stringResource(R.string.transfer_liked_songs),
                stringResource(R.string.transfer_a_playlist),
                stringResource(R.string.transfer_an_album),
                stringResource(R.string.transfer_whole_library),
            ),
            selected = source,
            onSelect = { source = it; message = null },
        )
        if (source == 1) PickerList(playlists, chosen) { chosen = it }
        if (source == 2) PickerList(albums, chosen) { chosen = it }

        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.transfer_export_format), color = Pane.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        SourceRows(labels = listOf("CSV", "JSON"), selected = format, onSelect = { format = it })
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(if (format == 0) R.string.transfer_csv_detail else R.string.transfer_json_detail),
            color = Pane.muted, fontSize = 12.sp,
        )

        Spacer(Modifier.height(20.dp))
        val ready = !busy && (source == 0 || source == 3 || chosen != null)
        PaneButton(
            stringResource(R.string.transfer_save_file), enabled = ready, busy = busy,
            modifier = Modifier.fillMaxWidth(), onClick = { export(share = false) },
        )
        Spacer(Modifier.height(8.dp))
        PaneButton(
            stringResource(R.string.transfer_share), enabled = ready, primary = false, bold = false, icon = Icons.Outlined.FileDownload,
            modifier = Modifier.fillMaxWidth(), onClick = { export(share = true) },
        )
        message?.let {
            Text(it, color = Pane.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        }
        Spacer(Modifier.height(32.dp + bottom))
    }
}

@Composable
private fun SourceRows(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, label ->
            Row(
                Modifier.fillMaxWidth()
                    .then(if (isImmersive()) Modifier.heightIn(min = 48.dp).selectable(selected == i, role = Role.RadioButton) { onSelect(i) }
                        else Modifier.clickable { onSelect(i) })
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, color = if (selected == i) Pane.text else Pane.muted, fontSize = 15.sp, modifier = Modifier.weight(1f))
                if (selected == i) Icon(Icons.Filled.Check, null, tint = Pane.accent, modifier = Modifier.size(18.dp))
            }
            HorizontalDivider(color = Pane.line(0xFF2A2A2A))
        }
    }
}

@Composable
private fun PickerList(items: List<Pair<String, String>>?, chosen: Pair<String, String>?, onPick: (Pair<String, String>) -> Unit) {
    if (items == null) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Pane.accent, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.transfer_loading), color = Pane.muted, fontSize = 12.sp)
        }
        return
    }
    if (items.isEmpty()) {
        Text(stringResource(R.string.transfer_none_found), color = Pane.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
        return
    }
    Column(Modifier.fillMaxWidth()) {
        items.forEach { item ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(item) }.heightIn(min = if (isImmersive()) 48.dp else 0.dp).padding(vertical = 8.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(item.second, color = if (chosen == item) Pane.text else Pane.muted, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (chosen == item) Icon(Icons.Filled.Check, null, tint = Pane.accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** Writes the export under cache/shared, which the manifest's FileProvider already shares. */
private fun writeShared(context: Context, name: String, text: String): File {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, name)
    file.writeText(text, Charsets.UTF_8)
    return file
}
