/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.Connection
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.Response
import com.music.spotui.data.api.ScreenCache
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.offline.OfflineCollections
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.di.Graph
import com.music.spotui.di.Haptics
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.AlbumOptionsSheet
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.immersive.motion.ImmersiveHomeAlbumCover
import com.music.spotui.ui.immersive.motion.rememberImmersiveHomeAlbumCover
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.screens.ContextViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** No network query for the five layouts. History must belong to this account and this session. */
@Composable
internal fun rememberHomeEditionLibrary(layout: HomeLayout, session: FrontRowSession?): HomeEditionLibrary {
    val token by LibraryIndex.ready.collectAsState()
    val owner = LibraryIndex.ownerKey
    val desk = layout == HomeLayout.RECORD_DESK
    val likedRevision = if (desk) SongPlayer.likedChanges.collectAsState().value else 0
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val history = key(token, owner) {
        produceState(emptyList<ListenHistory.Listen>(), refresh, session?.uri) {
            val active = token ?: return@produceState
            if (owner == null || LibraryIndex.session != active) return@produceState
            val recent = withContext(Dispatchers.IO) {
                if (ListenHistory.ownedBy(owner)) {
                    runCatching { ListenHistory.everything().takeLast(240) }.getOrDefault(emptyList())
                        .takeIf { ListenHistory.ownedBy(owner) }.orEmpty()
                } else emptyList()
            }
            if (LibraryIndex.session == active && LibraryIndex.ownerKey == owner) value = recent
        }.value
    }
    // The desk needs three sleeves and a count, never a second copy of a large library.
    // A track change refreshes history only; it does not deserialize Liked Songs again.
    val likes = if (!desk) null else key(token, owner) {
        produceState<Pair<List<SongsModel>, Int>?>(null, refresh, likedRevision) {
            val active = token ?: return@produceState
            if (owner == null || LibraryIndex.session != active) return@produceState
            val sample = withContext(Dispatchers.IO) {
                (Api.LikedCache.tracks ?: ScreenCache.liked.read())?.let { it.take(30) to it.size }
            }
            if (LibraryIndex.session == active && LibraryIndex.ownerKey == owner) value = sample
        }.value
    }
    val album = if (layout == HomeLayout.REWIND && session != null && session.uri == SongPlayer.nowPlaying.value.uri) {
        Graph.currentSongState.album.value
    } else ""
    return HomeEditionLibrary(listens = history, liked = likes?.first, album = album, likedCount = likes?.second)
}

internal fun ListenHistory.Listen.toHomeSong(): SongsModel? {
    val id = trackIdOrNull() ?: return null
    return SongsModel(
        id = "track:$id".hashCode() and 0x7fffffff,
        title = title, album = album, singer = artist, coverUri = cover,
        url = SongPlayer.buildSpotifyPlayQuery(id, title, artist),
        spotifyTrackId = id,
        durationMs = durationMs?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0,
    )
}

private data class HomeQueue(
    val page: ContextPageModel,
    val playable: List<SongsModel>,
    val warmRows: List<SongsModel>?,
)

private suspend fun collectionForHome(tap: PlayRequest, offline: Boolean, strict: Boolean): HomeQueue? {
    if (offline != Connection.offline || tap.generation != LibraryIndex.generation) return null
    val item = tap.item
    val fresh = if (!offline && item is HomeItem.Playlist && !item.isLikedTile)
        Api.recentPlaylistTracks(item.playUri, tap.generation) else null
    val warm = if (fresh != null && item is HomeItem.Playlist) warmHomePlaylist(
        item.playUri, tap.generation, ContextViewModel.playlistForHome(item.id, tap.generation), fresh,
    ) else null
    val page = when {
        offline -> OfflineCollections.offlinePage(item.playUri)
        warm != null -> warm
        else -> {
            val api = Graph.api
            val result = when {
                item.isLikedTile -> api.getLikedPage()
                item is HomeItem.Playlist -> api.getPlaylistPage(item.id)
                item is HomeItem.Album -> api.getAlbumPage(item.id)
                else -> return null
            }.firstOrNull { it is Response.Error || it is Response.Success && it.data.complete }
            (result as? Response.Success)?.data
        }
    } ?: return null
    if (page.uri != item.playUri || !offline && !page.complete) return null
    val playable = homeStartCandidates(page, offline) { OfflineStore.isPlayableDownload(it, strict) }
    return HomeQueue(page, playable, fresh.takeIf { warm != null })
}

/** The card's cover travels into the page the card opens. Playback, an empty cover
 * or reduced motion must never arm a later, unrelated visit. */
@Composable
internal fun HomeEdition.albumCover(item: HomeItem?): ImmersiveHomeAlbumCover? {
    if (reduced || item == null) return null
    return if (item is HomeItem.Album) rememberImmersiveHomeAlbumCover(item.id, item.imageUrl)
    else com.music.spotui.ui.immersive.motion.rememberImmersiveHomeCover(item.imageUrl)
}

internal class HomeEditionActions(
    val playing: State<String>,
    val pending: String?,
    private val navigate: (HomeItem, ImmersiveHomeAlbumCover?) -> Unit,
    val play: (HomeItem) -> Unit,
    val menu: (HomeItem.Album) -> Unit,
    val song: (SongsModel) -> Unit,
    val songMenu: (SongsModel) -> Unit,
    val history: () -> Unit,
    val resume: (FrontRowSession) -> Unit,
    val player: (FrontRowSession) -> Unit,
) {
    fun open(item: HomeItem, cover: ImmersiveHomeAlbumCover? = null) = navigate(item, cover)
}

private data class PlayRequest(val item: HomeItem, val generation: Long, val version: Long)

/** A single pending play per Home. Navigating away, a new tap, Pause, or changing accounts wins. */
@Composable
internal fun rememberHomeEditionActions(nav: NavController, playing: State<String>): HomeEditionActions {
    val context = LocalContext.current
    val vm: ContextViewModel = viewModel(key = "spotless:home:quick-play")
    val token by LibraryIndex.ready.collectAsState()
    var request by remember(token) { mutableStateOf<PlayRequest?>(null) }
    var albumMenu by remember(token) { mutableStateOf<HomeItem.Album?>(null) }
    var songMenu by remember(token) { mutableStateOf<SongsModel?>(null) }
    val offline = Connection.offline
    val strict = StrictLosslessPref.onlyOn
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { request = null }
    LaunchedEffect(request, offline, strict) {
        val tap = request ?: return@LaunchedEffect
        try {
            val queue = try {
                withTimeoutOrNull(15_000L) { withContext(Dispatchers.IO) { collectionForHome(tap, offline, strict) } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (tap !== request || tap.generation != LibraryIndex.generation ||
                tap.version != SongPlayer.playbackIntentVersion || offline != Connection.offline ||
                strict != StrictLosslessPref.onlyOn) return@LaunchedEffect
            // If the cache changed during the scan, do not start an edited or retired queue.
            if (queue == null || queue.playable.isEmpty() ||
                queue.warmRows != null && queue.warmRows !== Api.recentPlaylistTracks(tap.item.playUri, tap.generation)) {
                Feedback.error(context, if (offline) R.string.home_edition_offline else R.string.home_edition_unavailable)
                return@LaunchedEffect
            }
            // Use the same strict FLAC routing, download policy and *complete* queue as the album page.
            vm.play(queue.page, if (Graph.currentSongState.shuffle.value) queue.playable.random() else queue.playable.first())
        } finally {
            if (request === tap) request = null
        }
    }
    albumMenu?.let { album ->
        AlbumOptionsSheet(album.playUri, album.name) { albumMenu = null }
    }
    songMenu?.let { song ->
        ImmersiveSongOptionsSheet(song = song, navController = nav, context = context, onDismiss = { songMenu = null })
    }
    return HomeEditionActions(
        playing = playing,
        pending = request?.item?.playUri,
        navigate = { item, cover ->
            request = null
            if (cover != null && item is HomeItem.Album) {
                cover.navigate(nav, albumRoute(item.name, item.artists.ifBlank { item.subtitle }, item.id))
            } else if (cover != null) cover.open { onHomeItemClick(nav, item) }
            else onHomeItemClick(nav, item)
        },
        play = { item ->
            Haptics.click()
            when {
                request?.item?.playUri == item.playUri -> request = null
                item.playUri.isNotBlank() && SongPlayer.nowPlaying.value.contextUri == item.playUri &&
                    currentFrontRowSession() != null -> {
                    request = null
                    if (Graph.currentSongState.playingState.value) SongPlayer.pause() else SongPlayer.play()
                }
                else -> request = PlayRequest(item, LibraryIndex.generation, SongPlayer.playbackIntentVersion)
            }
        },
        menu = { request = null; albumMenu = it },
        song = { song ->
            request = null
            Haptics.click()
            if (!Connection.offline) {
                SongPlayer.playSong(song.url, context, songs = listOf(song), alone = true)
            } else {
                val store = OfflineStore
                val local = store.tracks[song.spotifyTrackId]
                if (local != null && store.isPlayableDownload(song.spotifyTrackId, StrictLosslessPref.onlyOn))
                    LocalPlayer.play(listOf(store.toLocalTrack(local)), 0)
                else Feedback.error(context, R.string.home_edition_offline)
            }
        },
        songMenu = { request = null; songMenu = it },
        history = { request = null; nav.navigate(Routes.History.route) },
        resume = { session ->
            request = null
            val current = currentFrontRowSession()
            if (current?.uri == session.uri) {
                if (current.playing) SongPlayer.pause() else SongPlayer.play(by = "Home Rewind")
            }
        },
        player = { session ->
            request = null
            if (currentFrontRowSession()?.uri == session.uri) PlayerSheet.show()
        },
    )
}
