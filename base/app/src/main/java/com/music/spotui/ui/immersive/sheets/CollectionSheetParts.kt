package com.music.spotui.ui.immersive.sheets

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.myspoti.engine.R
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.offline.OfflineCollections
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.offline.OfflineTrack
import com.music.spotui.di.CollectionQueue
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.DownloadAsk
import com.music.spotui.ui.components.ShareTarget
import com.music.spotui.ui.components.SpotifyCode
import com.music.spotui.ui.screens.TrackOrder
import com.music.spotui.ui.screens.TrackSort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/**
 * What an open album or playlist page can do with its own list, handed to the option sheet so the
 * page has one menu instead of two. A card's menu has none of it. A null action is not offered.
 */
internal class CollectionTools(
    val onToggleSaved: (() -> Unit)? = null,
    val saved: Boolean = false,
    val onFind: (() -> Unit)? = null,
    val sort: TrackOrder? = null,
    val onSort: (TrackOrder) -> Unit = {},
    val smart: Boolean = false,
    val onSmart: (() -> Unit)? = null,
    val moving: Boolean = false,
    val onMove: (() -> Unit)? = null,
    val onAskRemoveDownloads: () -> Unit = {},
)

/** How much of a list is on the phone. [kept]: the list itself was downloaded, not only some songs of it. */
internal data class CollectionDownload(val done: Int, val total: Int, val busy: Boolean, val kept: Boolean)

private class DownloadStoreView(val tracks: Map<String, OfflineTrack>, val status: Map<String, OfflineStatus>)

/** The store is written several times per song while a list downloads; the count follows at a pace a person can read. */
private const val COUNT_PAUSE_MS = 400L

/** [page]'s download, counted away from the main thread so a long list costs its page nothing. */
@Composable
internal fun rememberCollectionDownload(page: ContextPageModel): CollectionDownload {
    val ids = remember(page.tracks) { page.tracks.map { it.spotifyTrackId }.filter { it.isNotBlank() }.distinct() }
    val counted by produceState(0 to false, ids) {
        snapshotFlow { DownloadStoreView(OfflineStore.tracks.toMap(), OfflineStore.status.toMap()) }.conflate().collect { store ->
            value = withContext(Dispatchers.Default) {
                var done = 0
                var busy = false
                for (id in ids) {
                    val status = store.status[id]
                    // Songs with no matching recording count as settled: the list can still be removed.
                    if (id in store.tracks || status == OfflineStatus.Unavailable) done++
                    if (status == OfflineStatus.Queued || status is OfflineStatus.Downloading) busy = true
                }
                done to busy
            }
            delay(COUNT_PAUSE_MS)
        }
    }
    return CollectionDownload(counted.first, ids.size, counted.second, OfflineCollections.isDownloaded(page.uri))
}

/** Save, Add, Queue and Share for the album or playlist [uri]. */
@Composable
internal fun CollectionQuickActions(
    uri: String,
    name: String,
    owner: String,
    coverUri: String,
    known: ContextPageModel?,
    tools: CollectionTools?,
    onAdd: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val catalogue = uri.startsWith("spotify:album:") || uri.startsWith("spotify:playlist:")
    LaunchedEffect(uri) { if (catalogue) SongPlayer.requestSaved(uri) }
    val saved = SongPlayer.library[uri] ?: tools?.saved ?: false
    val savedLabel = stringResource(if (saved) R.string.sheet_quick_saved else R.string.sheet_quick_save)
    val addLabel = stringResource(R.string.sheet_quick_add)
    val queueLabel = stringResource(R.string.sheet_quick_queue)
    val shareLabel = stringResource(R.string.sheet_quick_share)
    ImmersiveSheetQuickActions(buildList {
        if (catalogue) add(ImmersiveQuickAction(if (saved) Icons.Rounded.Favorite else Icons.Rounded.Add, savedLabel, on = saved) {
            tools?.onToggleSaved?.invoke() ?: SongPlayer.setSaved(uri, !saved)
            onDismiss()
        })
        if (onAdd != null) add(ImmersiveQuickAction(Icons.AutoMirrored.Rounded.PlaylistAdd, addLabel, onClick = onAdd))
        add(ImmersiveQuickAction(Icons.AutoMirrored.Rounded.QueueMusic, queueLabel) {
            CollectionQueue.queue(uri, next = false, known = known)
            onDismiss()
        })
        if (catalogue) add(ImmersiveQuickAction(Icons.Rounded.IosShare, shareLabel) {
            SpotifyCode.show(ShareTarget(uri, name, owner, coverUri))
            onDismiss()
        })
    })
}

/** "Listen": play next, keep it on the phone, smart shuffle, put it on an NFC sticker. */
@Composable
internal fun CollectionUseGroup(uri: String, known: ContextPageModel?, tools: CollectionTools?, onDismiss: () -> Unit, name: String = "") {
    val context = LocalContext.current
    ImmersiveSheetGroup(stringResource(R.string.sheet_group_use)) {
        ImmersiveSheetRow(Icons.AutoMirrored.Rounded.PlaylistPlay, stringResource(R.string.context_menu_play_next)) {
            CollectionQueue.queue(uri, next = true, known = known)
            onDismiss()
        }
        // Only an open page has the songs a download needs.
        if (tools != null && known != null && known.tracks.isNotEmpty()) CollectionDownloadRow(known, tools, onDismiss)
        tools?.onSmart?.let { toggle ->
            ImmersiveSheetRow(
                Icons.Rounded.AutoAwesome, stringResource(R.string.smart_shuffle_title), tinted = tools.smart,
                value = if (tools.smart) stringResource(R.string.collection_on) else null,
            ) { onDismiss(); toggle() }
        }
        val stickers = remember { com.music.spotui.nfc.NfcSticker.available(context) }
        if (stickers && com.music.spotui.nfc.NfcSticker.link(uri) != null) ImmersiveSheetRow(
            Icons.Rounded.Nfc, stringResource(R.string.outside_nfc_row),
        ) {
            onDismiss()
            com.music.spotui.nfc.NfcSticker.request.value = com.music.spotui.nfc.StickerTarget(uri, name.ifBlank { known?.name.orEmpty() })
        }
    }
}

@Composable
private fun CollectionDownloadRow(page: ContextPageModel, tools: CollectionTools, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val state = rememberCollectionDownload(page)
    val removing = state.kept
    ImmersiveSheetRow(
        if (removing) Icons.Rounded.DeleteOutline else Icons.Rounded.ArrowCircleDown,
        stringResource(if (removing) R.string.context_menu_undownload else R.string.context_menu_download),
        value = if (state.kept && state.busy) stringResource(R.string.collection_download_count, state.done, state.total) else null,
    ) {
        onDismiss()
        if (removing) tools.onAskRemoveDownloads()
        else DownloadAsk.start(context) { quality ->
            com.music.spotui.di.Haptics.confirm()
            OfflineCollections.download(page, quality)
            com.music.spotui.ui.feedback.Feedback.show(context, resources.getString(R.string.download_notification_downloading))
        }
    }
}

/** "Arrange": find in the list, its order, and moving songs by hand. Nothing when the page offers none. */
@Composable
internal fun CollectionArrangeGroup(tools: CollectionTools?, onDismiss: () -> Unit) {
    if (tools == null || (tools.onFind == null && tools.sort == null && tools.onMove == null)) return
    var sorting by remember { mutableStateOf(false) }
    ImmersiveSheetGroup(stringResource(R.string.sheet_group_arrange)) {
        tools.onFind?.let { find ->
            ImmersiveSheetRow(Icons.Rounded.Search, stringResource(R.string.immersive_detail_find)) { onDismiss(); find() }
        }
        tools.sort?.let { order ->
            ImmersiveSheetRow(
                Icons.Rounded.SwapVert, stringResource(R.string.filter_and_sort_sort_section_title),
                value = stringResource(order.sort.label),
            ) { sorting = !sorting }
            if (sorting) TrackSort.entries.forEach { option ->
                val chosen = option == order.sort
                ImmersiveSheetOption(
                    stringResource(option.label), selected = chosen,
                    detail = if (chosen && order.reversed) stringResource(R.string.sheet_sort_reversed) else null,
                ) {
                    // Picking the order in use again turns it round.
                    tools.onSort(if (chosen) order.copy(reversed = !order.reversed) else TrackOrder(option))
                    onDismiss()
                }
            }
        }
        tools.onMove?.let { move ->
            ImmersiveSheetRow(
                if (tools.moving) Icons.Rounded.Check else Icons.Rounded.DragHandle,
                stringResource(if (tools.moving) R.string.done else R.string.edit_playlist_items_move_chip),
            ) { onDismiss(); move() }
        }
    }
}
