package com.music.spotui.ui.components

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.api.PlaylistMerge
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.api.EditablePlaylist
import com.music.spotui.data.api.EditablePlaylists
import com.music.spotui.data.api.SpotifySync
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The tick before a library row while rows are picked: a hollow disc at rest, the accent disc and
 * a check once picked. A fixed box either way, so picking a row shifts nothing.
 */
@Composable
fun SelectionCheck(checked: Boolean, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(if (checked) AppAccent else Color.Transparent)
            .then(if (checked) Modifier else Modifier.border(1.5.dp, AppMuted.copy(alpha = 0.6f), CircleShape)),
    ) {
        if (checked) Icon(Icons.Default.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(14.dp))
    }
}

/**
 * What stands in for the library's title while rows are picked: how many are, and the two changes
 * the pick is for, each dimmed until something is picked. [onClose] leaves the mode.
 *
 * @param canAddToPlaylist false when the pick holds something a playlist cannot take (a show's
 * episodes are no songs): "Add to playlist" is then greyed, and taking them out of the library
 * is what the bar offers.
 */
@Composable
fun LibrarySelectionBar(
    count: Int,
    onClose: () -> Unit,
    canAddToPlaylist: Boolean,
    onAddToPlaylist: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = count > 0
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp).clip(CircleShape).pressable(0.94f, onClick = onClose)) {
            Icon(Icons.Default.Close, stringResource(R.string.library_more_selection_close), tint = AppText, modifier = Modifier.size(22.dp))
        }
        Text(
            if (enabled) stringResource(R.string.library_more_selected_count, count) else stringResource(R.string.library_more_selection_hint),
            color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 6.dp),
        )
        SelectionAction(Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.library_more_selection_add), enabled && canAddToPlaylist, onAddToPlaylist)
        Spacer(Modifier.width(4.dp))
        SelectionAction(Icons.Outlined.RemoveCircleOutline, stringResource(R.string.library_more_selection_remove), enabled, onRemove)
    }
}

@Composable
private fun SelectionAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).clip(CircleShape).pressable(0.94f, enabled = enabled, onClick = onClick),
    ) {
        Icon(icon, label, tint = if (enabled) AppText else AppMuted.copy(alpha = 0.5f), modifier = Modifier.size(22.dp))
    }
}

/**
 * "Add to playlist" for several library rows at once: every song of every picked playlist or album
 * (in the order they were read) goes to the bottom of the playlist chosen. Songs one collection
 * holds twice, or two of them share, are added once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCollectionsToPlaylistSheet(sources: List<String>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var playlists by remember { mutableStateOf(EditablePlaylists.cachedWithCovers()) }
    var query by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { playlists = EditablePlaylists.loadWithCovers() }
    // The picked rows' own playlists are no target for their songs.
    val shown = remember(playlists, query) {
        playlists.orEmpty().filter { "spotify:playlist:${it.id}" !in sources && matchesFind(query, it.name) }
    }

    fun say(text: String) = Handler(Looper.getMainLooper()).post { com.music.spotui.ui.feedback.Feedback.show(context, text) }

    fun pick(target: EditablePlaylist) {
        if (reading) return
        reading = true
        scope.launch {
            val uris = withContext(Dispatchers.IO) {
                runCatching {
                    // Every collection read to its last page; a song two of them share is added once.
                    val out = LinkedHashSet<String>()
                    for (source in sources) PlaylistMerge.sourceTracks(MyspotiRuntime.api, source).forEach { out += it }
                    out.toList()
                }.getOrNull()
            }
            reading = false
            onDismiss()
            when {
                uris == null -> say(context.getString(R.string.playlist_change_refused))
                uris.isEmpty() -> say(context.getString(R.string.add_collection_nothing))
                else -> SpotifySync.addUrisToPlaylist(context, target.id, uris) { ok ->
                    say(context.getString(if (ok) R.string.add_collection_done else R.string.playlist_change_refused, uris.size, target.name))
                }
            }
        }
    }

    LookSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = tone(0xFF1A1A1A)) {
        Column(modifier = Modifier.navigationBarsPadding().imePadding()) {
            Text(
                stringResource(R.string.context_menu_add_to_playlist), color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(20.dp, 4.dp, 20.dp, 12.dp),
            )
            FindInListField(
                query = query, onQuery = { query = it },
                hint = stringResource(R.string.add_to_playlist_search_hint),
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            val list = playlists
            when {
                list == null || reading -> Text(
                    stringResource(if (reading) R.string.add_collection_reading else R.string.loading_playlists),
                    color = AppMuted, fontSize = 14.sp, modifier = Modifier.padding(20.dp, 12.dp),
                )
                shown.isEmpty() -> Text(
                    stringResource(if (list.isEmpty()) R.string.add_to_playlist_empty else R.string.add_to_playlist_no_match, query.trim()),
                    color = AppMuted, fontSize = 14.sp, modifier = Modifier.padding(20.dp, 12.dp),
                )
                else -> LazyColumn(modifier = Modifier.heightIn(max = 420.dp).padding(top = 4.dp)) {
                    items(shown.size, key = { i -> "pick:${shown[i].folderUri ?: shown[i].id}" }, contentType = { "pick" }) { i ->
                        PickRow(shown[i]) { pick(shown[i]) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
