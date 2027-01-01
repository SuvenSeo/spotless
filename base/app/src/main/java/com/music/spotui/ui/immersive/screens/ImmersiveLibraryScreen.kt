/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/screens/LibraryScreen.kt and
 * app/src/main/java/com/music/bitchord/ui/screens/LibraryPhoneParts.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.ui.immersive.components.ImmersiveRefresh
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.music.spotui.ui.look.rememberFluidMotion
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.music.spotui.ui.components.reorderSpeed
import com.music.spotui.ui.components.scrollWhileHeld
import com.music.spotui.ui.look.rememberReduceMotion
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.music.spotui.di.rememberSpotlessHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.ProfileCache
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.AccountModel
import com.music.spotui.data.entity.ArtistsModel
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.local.LibraryOrder
import com.music.spotui.data.preferences.isLibraryGridView
import com.music.spotui.data.preferences.setLibraryGridView
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.ui.components.DownloadBadge
import com.music.spotui.ui.components.FastScrollbar
import com.music.spotui.ui.components.FindQuery
import com.music.spotui.ui.components.pressHint
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.motion.CoverCorners
import com.music.spotui.ui.immersive.motion.rememberTravellingCover
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.ImmersiveMoreButton
import com.music.spotui.ui.immersive.components.ImmersiveSearchField
import com.music.spotui.ui.immersive.components.ImmersiveSkeletonSweep
import com.music.spotui.ui.immersive.components.OnThisPhone
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.dimmedArt
import com.music.spotui.ui.immersive.components.saidAway
import com.music.spotui.ui.immersive.components.rememberAway
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.immersiveLibrarySkeleton
import com.music.spotui.ui.immersive.components.immersiveThumbnailBorder
import com.music.spotui.ui.immersive.shell.ImmersiveBarAction
import com.music.spotui.ui.immersive.shell.ImmersiveLargeTitle
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.immersive.shell.rememberTopBarCollapse
import com.music.spotui.ui.immersive.shell.scrollProjection
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.TabReselect
import kotlinx.coroutines.flow.collectLatest
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.navigation.folderRoute
import com.music.spotui.ui.navigation.localPlaylistRoute
import com.music.spotui.ui.navigation.showRoute
import com.music.spotui.ui.navigation.playlistRoute
import com.music.spotui.ui.screens.ContextViewModel
import com.music.spotui.ui.screens.LOCAL_PLAYLIST_PREFIX
import com.music.spotui.ui.screens.LibraryCreateSheet
import com.music.spotui.ui.screens.LibraryEntryCover
import com.music.spotui.ui.screens.LibraryItemSheet
import com.music.spotui.ui.viewmodel.LibraryViewModel
import com.music.spotui.data.local.LibraryChip
import com.music.spotui.data.local.LibraryChips
import androidx.compose.runtime.saveable.rememberSaveable

/** The chips under the title, in the Classic order; their logic is the shared [LibraryChips]. */
private val LibraryChipLabels = listOf(
    LibraryChip.PLAYLISTS to R.string.library_chip_playlists,
    LibraryChip.BY_ME to R.string.library_chip_by_me,
    LibraryChip.ARTISTS to R.string.library_chip_artists,
    LibraryChip.ALBUMS to R.string.library_chip_albums,
    LibraryChip.PODCASTS to R.string.library_chip_podcasts,
    LibraryChip.SONGS to R.string.library_chip_songs,
    LibraryChip.DOWNLOADED to R.string.collection_downloaded,
)

/**
 * Your Library in the Immersive look: the page's large title, the sort and list/grid controls,
 * kind pills and an optional search, then the saved playlists and albums (Liked Songs, Local
 * Files, Downloaded and the phone's own playlists pinned on top) and the followed artists. The
 * data, ordering, drag-to-reorder, sheets and re-tap-to-top are those of the Classic screen.
 */
@Composable
fun ImmersiveLibraryScreen(navController: NavController) {
    val vm: LibraryViewModel = viewModel()
    val entries by vm.entries.collectAsState()
    val account by vm.account.collectAsState()
    val followedArtists by vm.followedArtists.collectAsState()
    val showsLoad by vm.followedShows.collectAsState()
    val followedShows = (showsLoad as? Response.Success)?.data.orEmpty()
    val context = LocalContext.current
    LaunchedEffect(Unit) { ProfileCache.ensure(context) }

    // The first lists of the library load in the background, ready before a tap.
    LaunchedEffect((entries as? Response.Success)?.data?.take(8)?.map { it.spotifyId }) {
        val top = (entries as? Response.Success)?.data.orEmpty().take(8).mapNotNull { e ->
            when {
                e.isFolder || e.spotifyId.startsWith(LOCAL_PLAYLIST_PREFIX) -> null
                e.spotifyId in setOf(Api.HomeCache.LOCAL_FILES_ID, Api.HomeCache.DOWNLOADS_ID, Api.HomeCache.EPISODES_ID) -> null
                e.spotifyId == Api.HomeCache.LIKED_SONGS_ID -> "liked" to ""
                e.isPlaylist -> "playlist" to e.spotifyId
                else -> "album" to e.spotifyId
            }
        }
        if (top.isNotEmpty()) ContextViewModel.prefetchSoon(top)
    }

    // The colour wall's covers are read ahead, one at a time while the phone is idle (see WallColours).
    LaunchedEffect((entries as? Response.Success)?.data) {
        val covers = wallAlbums((entries as? Response.Success)?.data.orEmpty()).map { it.coverUri }
        if (covers.isNotEmpty()) {
            kotlinx.coroutines.delay(2_500)
            WallColours.prepare(context, covers, idle = true)
        }
    }

    var showAccount by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var itemMenu by remember { mutableStateOf<LibraryEntry?>(null) }
    // Rows or a grid of covers, persisted across runs.
    var gridView by remember { mutableStateOf(isLibraryGridView(context)) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    // A tap is a one-shot request. Restoring this screen or scrolling the header back
    // into composition must not unexpectedly reopen the keyboard.
    var focusSearch by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(LibraryChip.ALL) }
    // The shows are only read once the Podcasts chip is chosen.
    LaunchedEffect(kind) { if (kind == LibraryChip.PODCASTS) vm.loadFollowedShows() }

    if (showAccount) {
        ImmersiveAccountSheet(
            account = (account as? Response.Success)?.data ?: AccountModel(),
            navController = navController,
            onDismiss = { showAccount = false },
        )
    }
    if (creating) LibraryCreateSheet(navController, onDismiss = { creating = false }, onLibraryChanged = { vm.load() })
    if (sorting) ImmersiveLibrarySortSheet(onDismiss = { sorting = false })
    itemMenu?.let { LibraryItemSheet(it, onDismiss = { itemMenu = null }, onChanged = { vm.load() }) }

    val loading = entries is Response.Loading
    val (allEntries, pinned) = libraryEntries(entries)
    // The kind and search filters only run again when their inputs change, not on every recomposition.
    // Read through the name, which redraws the screen once the account is known.
    val myId = ProfileCache.name?.let { ProfileCache.id }
    val artistSort = LibraryOrder.sort
    // Read only for the chip that needs it: a download landing must not filter the library again.
    val onPhone = if (kind == LibraryChip.DOWNLOADED) OnThisPhone.lists else emptySet()
    val sortedArtists = remember(followedArtists, artistSort) { LibraryOrder.arrangeArtists(followedArtists, artistSort) }
    val (shownEntries, shownArtists) = remember(kind, allEntries, sortedArtists, followedShows, searchQuery, myId, onPhone) {
        val (byKind, artists) = LibraryChips.apply(
            kind, allEntries, sortedArtists, LIBRARY_SONG_IDS, myId, followedShows, setOf(Api.HomeCache.EPISODES_ID),
            onPhone = { OnThisPhone.holds(it) },
        )
        // The forgiving match of every "Find in" field: any word order, no accents ("beyonce" finds "Beyoncé").
        val find = FindQuery.compile(searchQuery)
        if (find.isEmpty) byKind to artists
        else byKind.filter { find.matches(it.name, it.subtitle, it.artists) } to artists.filter { find.matches(it.name) }
    }
    // Only the whole library, unfiltered, can be put in a new order.
    val reorderLevel = if (kind == LibraryChip.ALL && searchQuery.isBlank()) LibraryOrder.ROOT else null
    // The Podcasts chip waits for the shows, and says when none is followed or they could not be read (#136).
    val podcasts = kind == LibraryChip.PODCASTS
    val showsLoading = podcasts && showsLoad is Response.Loading
    val showsFailed = podcasts && showsLoad is Response.Error
    val chipEmpty = when {
        searchQuery.isNotBlank() && shownEntries.isEmpty() && shownArtists.isEmpty() ->
            stringResource(R.string.assisted_curation_search_empty_view_no_result_title, searchQuery.trim())
        podcasts && showsLoad is Response.Success && followedShows.isEmpty() && searchQuery.isBlank() ->
            stringResource(R.string.library_podcasts_empty)
        kind == LibraryChip.DOWNLOADED && shownEntries.isEmpty() && searchQuery.isBlank() ->
            stringResource(R.string.browse_library_nothing_downloaded)
        else -> null
    }
    // The library holds lists, not songs: a search that finds none can go on among the songs.
    val searchSongs: (() -> Unit)? = if (searchQuery.isBlank()) null else ({
        com.music.spotui.ui.immersive.pages.askLibrarySeed = searchQuery.trim()
        navController.navigate(com.music.spotui.ui.navigation.AskLibraryRoute.route) { launchSingleTop = true }
    })
    val chipError = if (showsFailed) stringResource(R.string.library_podcasts_error) else null
    val retry: () -> Unit = { if (showsFailed) vm.loadFollowedShows(); if (entries !is Response.Success) vm.load() }

    val title = stringResource(R.string.navigationbar_musicappitems_yourlibrary_title)
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val showingGrid = gridView && !loading && !showsLoading
    val header: @Composable () -> Unit = {
      Column {
        LibraryHeader(
            title = title,
            gridView = gridView,
            onToggleGrid = {
                gridView = !gridView
                setLibraryGridView(context, gridView)
            },
            onSort = { sorting = true },
            onWall = { navController.navigate(com.music.spotui.ui.navigation.ColourWallRoute.route) { launchSingleTop = true } },
            searchActive = searchActive,
            focusSearch = focusSearch,
            onFocusHandled = { focusSearch = false },
            query = searchQuery,
            onQuery = { searchQuery = it },
            kind = kind,
            onKind = {
                kind = LibraryChips.toggle(kind, it)
                // Another list: from its top, not wherever the last one was scrolled to.
                if (listState.firstVisibleItemIndex > 0) listState.requestScrollToItem(0)
                if (gridState.firstVisibleItemIndex > 0) gridState.requestScrollToItem(0)
            },
        )
        // Under the Albums and Podcasts chips: shuffle by album, the commute mix.
        if (searchQuery.isBlank()) com.music.spotui.ui.immersive.queue.LibraryWayRow(kind, navController)
      }
    }
    val avatar = (account as? Response.Success)?.data

    val refreshing by vm.refreshing.collectAsState()
    Box(Modifier.fillMaxSize().background(Immersive.Page)) {
      // Pull down to read the library again, as in the Classic look.
      ImmersiveRefresh(
        refreshing = refreshing,
        onRefresh = { vm.refresh() },
        top = immersiveTopContentPadding(),
      ) {
        if (showingGrid) {
            LibraryGrid(
                gridState = gridState,
                header = header,
                entries = shownEntries,
                artists = shownArtists,
                loadFailed = entries !is Response.Success || showsFailed,
                onRetry = retry,
                navController = navController,
                reorderLevel = reorderLevel,
                pinned = pinned,
                onMenu = { itemMenu = it },
                emptyText = chipEmpty,
                errorText = chipError,
                onSearchSongs = searchSongs,
            )
        } else {
            // The placeholders share one sweep while the library loads (see ImmersiveSkeletonSweep).
            ImmersiveSkeletonSweep(active = loading || showsLoading) {
                LibraryList(
                    listState = listState,
                    header = header,
                    loading = loading || showsLoading,
                    entries = shownEntries,
                    artists = shownArtists,
                    loadFailed = !loading && (entries !is Response.Success || showsFailed),
                    onRetry = retry,
                    navController = navController,
                    reorderLevel = reorderLevel,
                    pinned = pinned,
                    onMenu = { itemMenu = it },
                    emptyText = chipEmpty,
                    errorText = chipError,
                    onSearchSongs = searchSongs,
                )
            }
        }
      }
        val collapse = if (showingGrid) gridCollapse(gridState) else rememberTopBarCollapse(listState)
        ImmersiveTopBar(title, collapse) {
            ImmersiveBarAction(
                Icons.Rounded.Add,
                stringResource(R.string.create_playlist_content_description),
                onClick = { creating = true },
            )
            ImmersiveBarAction(
                Icons.Rounded.Search,
                stringResource(R.string.library_search_text_hint),
                onClick = {
                    // The field lives in item zero, not in the pinned toolbar. Bring an
                    // offscreen search back without discarding the query already typed.
                    val atTop = if (showingGrid) gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
                        else listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                    if (searchActive && atTop) {
                        searchActive = false
                        focusSearch = false
                        searchQuery = ""
                    } else {
                        if (showingGrid) gridState.requestScrollToItem(0) else listState.requestScrollToItem(0)
                        searchActive = true
                        focusSearch = true
                    }
                },
                tint = if (searchActive) Immersive.Accent else Immersive.Text,
            )
            // The whole 44 dp slot takes the tap, not only the 36 dp disc in it.
            Box(
                Modifier.size(44.dp).immersiveClickable(onClick = { showAccount = true }),
                contentAlignment = Alignment.Center,
            ) {
                AvatarDisc(
                    url = avatar?.imageUrl,
                    initial = avatar?.name?.trim()?.firstOrNull()?.uppercase() ?: "•",
                    contentDescription = stringResource(R.string.account_title),
                    onClick = null,
                )
            }
        }
    }

    // Re-tap on the Library tab: an animated scroll back to the top of the rows already loaded.
    val reduced = rememberReduceMotion()
    LaunchedEffect(showingGrid, reduced) {
        TabReselect.library.collectLatest {
            if (showingGrid) {
                if (gridState.firstVisibleItemIndex != 0 || gridState.firstVisibleItemScrollOffset != 0) {
                    if (reduced) gridState.scrollToItem(0) else gridState.animateScrollToItem(0)
                }
            } else if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
            }
        }
    }
}

/** The library rows that hold songs rather than a playlist, for [LibraryChips.apply]. */
private val LIBRARY_SONG_IDS = setOf(
    Api.HomeCache.LIKED_SONGS_ID, Api.HomeCache.LOCAL_FILES_ID, Api.HomeCache.DOWNLOADS_ID,
    com.music.spotui.radio.RadioFeaturePref.LIBRARY_ENTRY_ID,
)

/** The collapse fraction (0..1) of a grid page, as [rememberTopBarCollapse] gives a list's. */
@Composable
internal fun gridCollapse(state: LazyGridState): () -> Float {
    val distancePx = with(LocalDensity.current) { 40.dp.toPx() }
    return remember(state, distancePx) {
        scrollProjection {
            if (state.firstVisibleItemIndex > 0) 1f
            else (state.firstVisibleItemScrollOffset / distancePx).coerceIn(0f, 1f)
        }
    }
}

/**
 * The library's entries with the app's own folders in: Liked Songs, Local Files and Downloaded
 * stay on top, then the phone's own playlists, the rest following the chosen sort. The second
 * value is how many entries at the top never move.
 */
@Composable
private fun libraryEntries(entries: Response<List<LibraryEntry>>): Pair<List<LibraryEntry>, Int> {
    val localName = stringResource(R.string.local_files_title)
    val downloadsName = stringResource(R.string.collection_downloaded)
    val localSubtitle = stringResource(R.string.assisted_curation_search_playlist) + " • " + stringResource(R.string.local_playlist_subtitle)
    val likedName = stringResource(R.string.collection_liked_songs_title)
    val radioName = stringResource(R.string.live_radio_title)
    val packageName = LocalContext.current.packageName
    val hasDownloads by remember {
        derivedStateOf {
            com.music.spotui.data.offline.OfflineStore.tracks.isNotEmpty() ||
                com.music.spotui.data.offline.OfflineDownloader.requests.isNotEmpty()
        }
    }
    val radioOn = com.music.spotui.radio.RadioFeaturePref.on
    val base = (entries as? Response.Success)?.data ?: emptyList()
    // The sort, the custom order and the phone's own playlists: read in composition (a snapshot
    // read, so the page redraws when they change), but the arrangement below only runs when one of
    // them moves — not on every recomposition of the page.
    val sort = LibraryOrder.sort
    val orderVersion = LibraryOrder.version
    val saved = remember(orderVersion) { LibraryOrder.custom(LibraryOrder.ROOT) }
    // The phone's own playlists, newest first, sorted when one is added or renamed rather than at
    // each recomposition of the page.
    val localLists by remember { derivedStateOf { com.music.spotui.data.local.LocalPlaylists.list() } }
    return remember(base, localName, downloadsName, localSubtitle, likedName, radioName, packageName, hasDownloads, radioOn, sort, saved, localLists) {
        val rootPinned = base.indexOfFirst { it.spotifyId == Api.HomeCache.LIKED_SONGS_ID } + 2 +
            (if (radioOn) 1 else 0) + (if (hasDownloads) 1 else 0)
        val all = base.map {
            if (it.spotifyId == Api.HomeCache.LIKED_SONGS_ID) it.copy(name = likedName, subtitle = "") else it
        }.let { list ->
            val local = LibraryEntry(
                spotifyId = Api.HomeCache.LOCAL_FILES_ID, name = localName, subtitle = "",
                coverUri = "android.resource://$packageName/drawable/local_files_cover", isPlaylist = true,
            )
            // Live Radio, right under Local Files — behind the Settings > Playback toggle.
            val radio = LibraryEntry(
                spotifyId = com.music.spotui.radio.RadioFeaturePref.LIBRARY_ENTRY_ID, name = radioName, subtitle = "",
                coverUri = "android.resource://$packageName/drawable/live_radio_cover", isPlaylist = true,
            )
            val downloads = LibraryEntry(
                spotifyId = Api.HomeCache.DOWNLOADS_ID, name = downloadsName, subtitle = "", coverUri = "", isPlaylist = true,
            )
            val at = list.indexOfFirst { it.spotifyId == Api.HomeCache.LIKED_SONGS_ID } + 1
            // The phone's own playlists: files of this phone, not on the account.
            val own = localLists.map { p ->
                LibraryEntry(
                    spotifyId = LOCAL_PLAYLIST_PREFIX + p.id, name = p.name,
                    subtitle = localSubtitle, coverUri = "", isPlaylist = true,
                )
            }
            list.take(at) + local + (if (radioOn) listOf(radio) else emptyList()) +
                (if (hasDownloads) listOf(downloads) else emptyList()) + own + list.drop(at)
        }
        LibraryOrder.arrange(all, sort, saved, rootPinned) to rootPinned
    }
}

/** Title, sort and view controls, the optional search field and the kind pills: one list item. */
@Composable
private fun LibraryHeader(
    title: String,
    gridView: Boolean,
    onToggleGrid: () -> Unit,
    onSort: () -> Unit,
    onWall: () -> Unit,
    searchActive: Boolean,
    focusSearch: Boolean,
    onFocusHandled: () -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    kind: LibraryChip,
    onKind: (LibraryChip) -> Unit,
) {
    Column {
        // The title itself scrolls the list to its top.
        Box(
            Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                TabReselect.emit(Routes.Library.route)
            },
        ) { ImmersiveLargeTitle(title) }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = Immersive.Gutter, end = Immersive.Gutter - 15.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.immersiveClickable(onClick = onSort).heightIn(min = 48.dp).padding(end = 12.dp),
            ) {
                Icon(Icons.Rounded.SwapVert, contentDescription = null, tint = Immersive.Text, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(libraryOrderLabel(LibraryOrder.sort)),
                    style = Immersive.Subhead.copy(color = Immersive.Text, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.Rounded.Palette,
                contentDescription = stringResource(R.string.wall_title),
                tint = Immersive.Text,
                modifier = Modifier.size(48.dp).clip(CircleShape)
                    .immersiveClickable(onClick = onWall).padding(14.dp),
            )
            Icon(
                painter = painterResource(if (gridView) R.drawable.ic_view_list else R.drawable.ic_view_grid),
                contentDescription = stringResource(if (gridView) R.string.list_view else R.string.grid_view),
                tint = Immersive.Text,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onToggleGrid)
                    .padding(15.dp),
            )
        }
        val reduce = rememberReduceMotion()
        AnimatedVisibility(
            visible = searchActive,
            enter = if (reduce) EnterTransition.None else fadeIn() + expandVertically(),
            exit = if (reduce) ExitTransition.None else fadeOut() + shrinkVertically(),
        ) {
            val requester = remember { FocusRequester() }
            ImmersiveSearchField(
                focusRequester = requester,
                query = query,
                onQueryChange = onQuery,
                onSubmit = {},
                placeholder = stringResource(R.string.library_search_text_hint),
                modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(top = 4.dp, bottom = 4.dp),
            )
            // Only the mounted BasicTextField can accept focus. No delay or scroll race.
            LaunchedEffect(focusSearch) {
                if (focusSearch) {
                    requester.requestFocus()
                    onFocusHandled()
                }
            }
        }
        // Offline, what plays now is the first thing to ask for.
        val chips = if (com.music.spotui.data.Connection.offline) LibraryChipLabels.sortedByDescending { it.first == LibraryChip.DOWNLOADED }
            else LibraryChipLabels
        ImmersiveChipRow {
            chips.forEach { (k, label) ->
                ImmersiveChip(stringResource(label), selected = k == kind) { onKind(k) }
            }
        }
    }
}

/** Lays the content out [inset] wider on each side, for a full-width row inside a padded grid. */
internal fun Modifier.immersiveBleed(inset: Dp): Modifier = layout { measurable, constraints ->
    val px = inset.roundToPx()
    val width = constraints.maxWidth + 2 * px
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-px, 0) }
}

/** Albums, playlists and folders start loading under the finger. */
private fun prefetchLibraryEntry(entry: LibraryEntry) = when {
    entry.isFolder || entry.spotifyId.startsWith(LOCAL_PLAYLIST_PREFIX) || entry.spotifyId.startsWith(Api.HomeCache.SHOW_PREFIX) -> Unit
    entry.spotifyId == Api.HomeCache.LOCAL_FILES_ID || entry.spotifyId == Api.HomeCache.DOWNLOADS_ID || entry.spotifyId == Api.HomeCache.EPISODES_ID || entry.spotifyId == Api.HomeCache.NEW_EPISODES_ID -> Unit
    entry.spotifyId == com.music.spotui.radio.RadioFeaturePref.LIBRARY_ENTRY_ID -> Unit
    entry.spotifyId == Api.HomeCache.LIKED_SONGS_ID -> ContextViewModel.prefetch("liked", "")
    entry.isPlaylist -> ContextViewModel.prefetch("playlist", entry.spotifyId)
    else -> ContextViewModel.prefetch("album", entry.spotifyId)
}

/** Opens a library row's page; the wide windows' sidebar opens its rows the same way. */
internal fun openLibraryEntry(entry: LibraryEntry, navController: NavController) {
    if (entry.isFolder) navController.navigate(folderRoute(entry.folderUri, entry.name))
    else if (entry.spotifyId.startsWith(LOCAL_PLAYLIST_PREFIX)) navController.navigate(localPlaylistRoute(entry.spotifyId.removePrefix(LOCAL_PLAYLIST_PREFIX)))
    else if (entry.spotifyId.startsWith(Api.HomeCache.SHOW_PREFIX)) navController.navigate(showRoute(entry.spotifyId.removePrefix(Api.HomeCache.SHOW_PREFIX), entry.name))
    else if (entry.spotifyId == Api.HomeCache.DOWNLOADS_ID) navController.navigate(Routes.Downloads.route)
    else if (entry.spotifyId == Api.HomeCache.LOCAL_FILES_ID) navController.navigate(Routes.LocalFiles.route)
    else if (entry.spotifyId == com.music.spotui.radio.RadioFeaturePref.LIBRARY_ENTRY_ID) navController.navigate(Routes.LiveRadio.route)
    else if (entry.spotifyId == Api.HomeCache.LIKED_SONGS_ID) navController.navigate(Routes.Liked.route)
    else if (entry.spotifyId == Api.HomeCache.EPISODES_ID) navController.navigate(Routes.Episodes.route)
    else if (entry.spotifyId == Api.HomeCache.NEW_EPISODES_ID) navController.navigate(Routes.NewEpisodes.route)
    else if (entry.isPlaylist) navController.navigate(playlistRoute(entry.spotifyId, entry.name))
    else navController.navigate(albumRoute(entry.name, entry.artists, entry.spotifyId))
}

/** The rows layout. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryList(
    listState: LazyListState,
    header: @Composable () -> Unit,
    loading: Boolean,
    entries: List<LibraryEntry>,
    artists: List<ArtistsModel>,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    navController: NavController,
    reorderLevel: String?,
    pinned: Int,
    onMenu: (LibraryEntry) -> Unit,
    emptyText: String? = null,
    errorText: String? = null,
    /** Goes on looking among the songs when a search found no list. */
    onSearchSongs: (() -> Unit)? = null,
) {
    val haptic = rememberSpotlessHapticFeedback()
    val density = LocalDensity.current
    // The rows as shown, moved live under the finger; saved when the finger lifts. One state
    // for the screen's life: the drag gestures hold on to it.
    val reduce = rememberReduceMotion()
    val fluid = rememberFluidMotion()
    val moves = rememberLibraryMoves(entries, reorderLevel, pinned)
    val dragMotion = rememberLibraryDragMotion(fluid, reorderLevel)
    val rows by moves.rows
    var dragKey by remember(moves) { mutableStateOf<String?>(null) }
    var dragOffset by remember(moves) { mutableStateOf(0f) }

    // Moves the dragged row to the row its centre is over (pinned rows excluded).
    fun follow() {
        val key = dragKey ?: return
        val info = listState.layoutInfo.visibleItemsInfo
        val dragged = info.firstOrNull { it.key == key } ?: return
        val centre = dragged.offset + dragOffset + dragged.size / 2f
        val target = info.firstOrNull { it.key != key && it.key is String && centre.toInt() in it.offset until it.offset + it.size } ?: return
        // The sole item before movable entries is the header. Refuse a stale layout
        // between two measures rather than moving a different row.
        val from = dragged.index - 1
        val to = target.index - 1
        if (rows.getOrNull(from)?.let(LibraryOrder::key) != key ||
            rows.getOrNull(to)?.let(LibraryOrder::key) != target.key) return
        if (!moves.canMove(from, to)) return
        // Keeps the list still when the first visible row is involved.
        if (listState.firstVisibleItemIndex == dragged.index || listState.firstVisibleItemIndex == target.index) {
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
        moves.move(from, to)
        dragOffset += dragged.offset - target.offset
    }

    fun finish(completed: Boolean = false) {
        dragKey?.let { key ->
            dragMotion?.release(key, Offset(0f, dragOffset))
            moves.finish(completed)
        }
        dragKey = null
        dragOffset = 0f
    }

    // Near the top or bottom edge, the list scrolls by itself while a row is dragged.
    LaunchedEffect(dragKey, moves, density) {
        val held = dragKey ?: return@LaunchedEffect
        scrollWhileHeld(
            active = { dragKey == held },
            speed = speed@ {
                val info = listState.layoutInfo
                val dragged = info.visibleItemsInfo.firstOrNull { it.key == held } ?: return@speed 0f
                reorderSpeed(density.density, dragged.offset + dragOffset, dragged.size,
                    info.viewportStartOffset, info.viewportEndOffset, listState.canScrollBackward, listState.canScrollForward)
            },
        ) { step ->
            val moved = listState.scrollBy(step)
            if (moved != 0f && held == dragKey) {
                dragOffset += moved
                follow()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
        ) {
            item(key = "library:header") { header() }
            if (loading) {
                immersiveLibrarySkeleton()
                return@LazyColumn
            }
            if (entries.isEmpty() && artists.isEmpty() && !loadFailed && emptyText == null) {
                item(key = "library:empty") {
                    ImmersiveMessageState(
                        stringResource(R.string.library_empty),
                        actionLabel = stringResource(R.string.library_empty_find_music),
                        onAction = { navController.navigate(com.music.spotui.ui.navigation.Routes.Search.route) { launchSingleTop = true } },
                    )
                }
            }
            itemsIndexed(rows, key = { _, e -> LibraryOrder.key(e) }, contentType = { _, _ -> "entry" }) { index, entry ->
                val key = LibraryOrder.key(entry)
                val dragged = dragKey == key
                val movable = reorderLevel != null && index >= pinned
                val travel = rememberTravellingCover(entry.coverUri, CoverCorners(6.dp))
                LibraryEntryRow(
                    entry = entry,
                    coverModifier = travel?.artworkModifier() ?: Modifier,
                    onMenu = { onMenu(entry) },
                    modifier = Modifier
                        // Same modifier chain while dragging: changing its shape would rebuild the
                        // gesture detector below and cancel the drag as soon as it starts.
                        .animateItem(
                            fadeInSpec = if (fluid) tween(180) else null, fadeOutSpec = if (fluid) tween(120) else null,
                            placementSpec = if (dragged || reduce) null else spring(
                                stiffness = Spring.StiffnessMediumLow,
                                visibilityThreshold = IntOffset.VisibilityThreshold,
                            ),
                        )
                        .zIndex(if (dragged) 1f else 0f)
                        .graphicsLayer {
                            if (dragMotion != null) {
                                dragMotion.apply(this, key, if (dragged) Offset(0f, dragOffset) else null, .03f)
                            } else {
                                translationY = if (dragged) dragOffset else 0f
                                if (dragged && !reduce) { scaleX = 1.03f; scaleY = 1.03f }
                            }
                        }
                        .background(if (dragged) Immersive.Raised else androidx.compose.ui.graphics.Color.Transparent, Immersive.CoverMedium)
                        .libraryMoveActions(moves, index, key, dragKey != null)
                        .pressHint { prefetchLibraryEntry(entry) }
                        .immersiveClickable(
                            onClick = { openLibraryEntry(entry, navController) }.let { travel?.opening(it) ?: it },
                            // A row that can be dragged opens its menu when the hold ends (below).
                            onLongClick = if (!movable && entry.uri.isNotBlank()) ({ onMenu(entry) }) else null,
                            pressedScale = 0.98f,
                        )
                        // Inside the clickable, so a long press that ends without moving opens nothing.
                        .then(
                            if (!movable) Modifier else Modifier.pointerInput(key, moves) {
                                try {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            dragMotion?.hold(key)
                                            dragKey = key
                                            dragOffset = 0f
                                        },
                                        onDrag = { change, amount -> change.consume(); dragOffset += amount.y; follow() },
                                        onDragEnd = {
                                            // Held and let go where it was: the item's menu, as anywhere else.
                                            val still = dragOffset == 0f
                                            finish(completed = true)
                                            if (still && entry.uri.isNotBlank()) onMenu(entry)
                                        },
                                        onDragCancel = { finish() },
                                    )
                                } finally {
                                    if (dragKey == key) finish()
                                }
                            },
                        ),
                )
            }
            // Artists followed on the account.
            if (artists.isNotEmpty()) {
                item(key = "library:artists-header") { SectionHeader(stringResource(R.string.song_dna_search_chip_followed_artists)) }
                itemsIndexed(artists, key = { _, a -> "artist:${a.id.ifBlank { a.name }}" }, contentType = { _, _ -> "artist" }) { _, artist ->
                    val travel = rememberTravellingCover(artist.coverUri, CoverCorners.Circle)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .immersiveClickable(onClick = { navController.navigate(artistRoute(artist.name, artist.id)) }.let { travel?.opening(it) ?: it }, pressedScale = 0.98f)
                            .padding(horizontal = Immersive.Gutter, vertical = 4.dp),
                    ) {
                        ImmersiveCover(artist.coverUri, Modifier.size(52.dp).then(travel?.artworkModifier() ?: Modifier), CircleShape)
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(
                                text = artist.name,
                                style = Immersive.Body.copy(fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(text = stringResource(R.string.artist_subtitle), style = Immersive.Subhead)
                        }
                    }
                }
            }
            // A chip with nothing of its own (no show followed) says so under the rows it keeps.
            if (emptyText != null && !loadFailed) item(key = "library:chip-empty") {
                ImmersiveMessageState(
                    emptyText,
                    actionLabel = if (onSearchSongs != null) stringResource(R.string.browse_library_search_songs) else null,
                    onAction = onSearchSongs,
                )
            }
            if (loadFailed) {
                item(key = "library:error") {
                    ImmersiveMessageState(
                        message = errorText ?: stringResource(R.string.library_error),
                        actionLabel = stringResource(R.string.home_retry),
                        onAction = onRetry,
                    )
                }
            }
        }
        FastScrollbar(listState, Modifier.align(Alignment.CenterEnd))
    }
}

/** One row of the library: a cover, the name, the creator or kind, a pin mark and the menu. */
@Composable
private fun LibraryEntryRow(entry: LibraryEntry, onMenu: () -> Unit, modifier: Modifier = Modifier, coverModifier: Modifier = Modifier) {
    val away = rememberAway(entry)
    val downloaded by remember(entry) { derivedStateOf { OnThisPhone.isDownloaded(entry) } }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .saidAway(away)
            .fillMaxWidth()
            .padding(horizontal = Immersive.Gutter, vertical = 4.dp),
    ) {
        val shape = Immersive.CoverSmall
        LibraryEntryCover(
            entry,
            Modifier.size(52.dp).dimmedArt(away).then(coverModifier).clip(shape).background(Immersive.Raised).immersiveThumbnailBorder(shape),
        )
        Column(modifier = Modifier.padding(start = 14.dp).weight(1f)) {
            Text(
                text = entry.name,
                style = Immersive.Body.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (entry.pinned) {
                    Icon(
                        Icons.Rounded.PushPin, contentDescription = null, tint = Immersive.Accent,
                        modifier = Modifier.padding(end = 4.dp).size(12.dp),
                    )
                }
                if (downloaded) DownloadBadge(OfflineStatus.Done, size = 14.dp, modifier = Modifier.padding(end = 6.dp))
                Text(
                    text = if (away) stringResource(R.string.immersive_offline_needs_connection) else entry.subtitle,
                    style = Immersive.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (entry.uri.isNotBlank()) ImmersiveMoreButton(onClick = onMenu)
    }
}

/** The grid layout: square covers with the name and creator underneath, artists as circles. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryGrid(
    gridState: LazyGridState,
    header: @Composable () -> Unit,
    entries: List<LibraryEntry>,
    artists: List<ArtistsModel>,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    navController: NavController,
    reorderLevel: String?,
    pinned: Int,
    onMenu: (LibraryEntry) -> Unit,
    emptyText: String? = null,
    errorText: String? = null,
    /** Goes on looking among the songs when a search found no list. */
    onSearchSongs: (() -> Unit)? = null,
) {
    val haptic = rememberSpotlessHapticFeedback()
    val density = LocalDensity.current
    // Same as the list view, in two dimensions: the tile follows the finger and takes the place
    // of the tile its centre is over.
    val reduce = rememberReduceMotion()
    val fluid = rememberFluidMotion()
    val moves = rememberLibraryMoves(entries, reorderLevel, pinned)
    val dragMotion = rememberLibraryDragMotion(fluid, reorderLevel)
    val rows by moves.rows
    var dragKey by remember(moves) { mutableStateOf<String?>(null) }
    var dragOffset by remember(moves) { mutableStateOf(Offset.Zero) }

    fun follow() {
        val key = dragKey ?: return
        val info = gridState.layoutInfo.visibleItemsInfo
        val dragged = info.firstOrNull { it.key == key } ?: return
        val cx = dragged.offset.x + dragOffset.x + dragged.size.width / 2f
        val cy = dragged.offset.y + dragOffset.y + dragged.size.height / 2f
        val target = info.firstOrNull {
            it.key != key && it.key is String &&
                cx >= it.offset.x && cx < it.offset.x + it.size.width && cy >= it.offset.y && cy < it.offset.y + it.size.height
        } ?: return
        // The sole item before movable entries is the header. Refuse a stale layout
        // between two measures rather than moving a different row.
        val from = dragged.index - 1
        val to = target.index - 1
        if (rows.getOrNull(from)?.let(LibraryOrder::key) != key ||
            rows.getOrNull(to)?.let(LibraryOrder::key) != target.key) return
        if (!moves.canMove(from, to)) return
        if (gridState.firstVisibleItemIndex == dragged.index || gridState.firstVisibleItemIndex == target.index) {
            gridState.requestScrollToItem(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
        }
        moves.move(from, to)
        dragOffset += Offset((dragged.offset.x - target.offset.x).toFloat(), (dragged.offset.y - target.offset.y).toFloat())
    }

    fun finish(completed: Boolean = false) {
        dragKey?.let { key ->
            dragMotion?.release(key, dragOffset)
            moves.finish(completed)
        }
        dragKey = null
        dragOffset = Offset.Zero
    }

    LaunchedEffect(dragKey, moves, density) {
        val held = dragKey ?: return@LaunchedEffect
        scrollWhileHeld(
            active = { dragKey == held },
            speed = speed@ {
                val info = gridState.layoutInfo
                val dragged = info.visibleItemsInfo.firstOrNull { it.key == held } ?: return@speed 0f
                reorderSpeed(density.density, dragged.offset.y + dragOffset.y, dragged.size.height,
                    info.viewportStartOffset, info.viewportEndOffset, gridState.canScrollBackward, gridState.canScrollForward)
            },
        ) { step ->
            val moved = gridState.scrollBy(step)
            if (moved != 0f && held == dragKey) {
                dragOffset += Offset(0f, moved)
                follow()
            }
        }
    }

    val window = com.music.spotui.ui.components.windowSize()
    LazyVerticalGrid(
        state = gridState,
        // The rail and side player can take 440dp out of a tablet. Adaptive measures the
        // remaining pane, not the entire window. Keep the familiar three on regular phones.
        columns = when {
            density.fontScale >= 1.3f -> GridCells.Adaptive(144.dp)
            // The 13 layout has no side panes: the original grid uses the full window.
            window.large && com.music.spotui.data.preferences.Spotless13LookPref.on ->
                GridCells.Fixed(window.columns(3, 170.dp))
            window.large -> GridCells.Adaptive(140.dp)
            else -> GridCells.Fixed(3)
        },
        modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
        contentPadding = PaddingValues(
            start = Immersive.Gutter, end = Immersive.Gutter,
            top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(key = "library:header", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.immersiveBleed(Immersive.Gutter)) { header() }
        }
        if (entries.isEmpty() && artists.isEmpty() && !loadFailed && emptyText == null) {
            item(key = "library:empty", span = { GridItemSpan(maxLineSpan) }) {
                ImmersiveMessageState(
                    stringResource(R.string.library_empty),
                    actionLabel = stringResource(R.string.library_empty_find_music),
                    onAction = { navController.navigate(com.music.spotui.ui.navigation.Routes.Search.route) { launchSingleTop = true } },
                )
            }
        }
        itemsIndexed(rows, key = { _, e -> LibraryOrder.key(e) }, contentType = { _, _ -> "tile" }) { index, entry ->
            val key = LibraryOrder.key(entry)
            val dragged = dragKey == key
            val movable = reorderLevel != null && index >= pinned
            val shape = Immersive.CoverMedium
            val travel = rememberTravellingCover(entry.coverUri, CoverCorners(10.dp))
            val away = rememberAway(entry)
            Column(
                modifier = Modifier
                    // Same modifier chain while dragging (see the list view).
                    .animateItem(
                        fadeInSpec = if (fluid) tween(180) else null, fadeOutSpec = if (fluid) tween(120) else null,
                        placementSpec = if (dragged || reduce) null else spring(
                            stiffness = Spring.StiffnessMediumLow,
                            visibilityThreshold = IntOffset.VisibilityThreshold,
                        ),
                    )
                    .zIndex(if (dragged) 1f else 0f)
                    .graphicsLayer {
                        if (dragMotion != null) {
                            dragMotion.apply(this, key, if (dragged) dragOffset else null, .06f)
                        } else {
                            translationX = if (dragged) dragOffset.x else 0f
                            translationY = if (dragged) dragOffset.y else 0f
                            if (dragged && !reduce) { scaleX = 1.06f; scaleY = 1.06f }
                        }
                    }
                    .libraryMoveActions(moves, index, key, dragKey != null)
                    .pressHint { prefetchLibraryEntry(entry) }
                    .immersiveClickable(
                        onClick = { openLibraryEntry(entry, navController) }.let { travel?.opening(it) ?: it },
                        onLongClick = if (!movable && entry.uri.isNotBlank()) ({ onMenu(entry) }) else null,
                    )
                    .saidAway(away)
                    .then(
                        if (!movable) Modifier else Modifier.pointerInput(key, moves) {
                            try {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        dragMotion?.hold(key)
                                        dragKey = key
                                        dragOffset = Offset.Zero
                                    },
                                    onDrag = { change, amount -> change.consume(); dragOffset += amount; follow() },
                                    onDragEnd = {
                                        val still = dragOffset == Offset.Zero
                                        finish(completed = true)
                                        if (still && entry.uri.isNotBlank()) onMenu(entry)
                                    },
                                    onDragCancel = { finish() },
                                )
                            } finally {
                                if (dragKey == key) finish()
                            }
                        },
                    ),
            ) {
                LibraryEntryCover(
                    entry,
                    Modifier.fillMaxWidth().aspectRatio(1f).dimmedArt(away).then(travel?.artworkModifier() ?: Modifier)
                        .clip(shape).background(Immersive.Raised).immersiveThumbnailBorder(shape),
                )
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = entry.name,
                            style = Immersive.Subhead.copy(color = Immersive.Text, fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (entry.subtitle.isNotBlank()) {
                            Text(text = entry.subtitle, style = Immersive.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (entry.uri.isNotBlank()) {
                        // A grid tile has no page gutter to hang the list button into.
                        ImmersiveMoreButton(onClick = { onMenu(entry) }, modifier = Modifier.padding(end = 14.dp))
                    }
                }
            }
        }
        if (artists.isNotEmpty()) {
            item(key = "library:artists-header", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.immersiveBleed(Immersive.Gutter)) { SectionHeader(stringResource(R.string.song_dna_search_chip_followed_artists)) }
            }
            itemsIndexed(artists, key = { _, a -> "artist:${a.id.ifBlank { a.name }}" }, contentType = { _, _ -> "artist" }) { _, artist ->
                val travel = rememberTravellingCover(artist.coverUri, CoverCorners.Circle)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.immersiveClickable(onClick = { navController.navigate(artistRoute(artist.name, artist.id)) }.let { travel?.opening(it) ?: it }),
                ) {
                    ImmersiveCover(artist.coverUri, Modifier.fillMaxWidth().aspectRatio(1f).then(travel?.artworkModifier() ?: Modifier), CircleShape)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = artist.name,
                        style = Immersive.Subhead.copy(color = Immersive.Text, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                    Text(text = stringResource(R.string.artist_subtitle), style = Immersive.Caption, textAlign = TextAlign.Center)
                }
            }
        }
        if (emptyText != null && !loadFailed) {
            item(key = "library:chip-empty", span = { GridItemSpan(maxLineSpan) }) {
                ImmersiveMessageState(
                    emptyText,
                    actionLabel = if (onSearchSongs != null) stringResource(R.string.browse_library_search_songs) else null,
                    onAction = onSearchSongs,
                )
            }
        }
        if (loadFailed) {
            item(key = "library:error", span = { GridItemSpan(maxLineSpan) }) {
                ImmersiveMessageState(
                    message = errorText ?: stringResource(R.string.library_error),
                    actionLabel = stringResource(R.string.home_retry),
                    onAction = onRetry,
                )
            }
        }
    }
}
