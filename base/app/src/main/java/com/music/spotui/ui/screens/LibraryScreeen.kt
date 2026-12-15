package com.music.spotui.ui.screens

import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppAccent

import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Checklist
import com.music.spotui.ui.components.SearchClearButton
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.components.pressHint
import com.music.spotui.ui.components.pressScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.LibraryEdits
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.AccountModel
import app.myspoti.engine.R
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.local.LibraryOrder
import com.music.spotui.data.preferences.isLibraryGridView
import com.music.spotui.data.preferences.setLibraryGridView
import com.music.spotui.ui.components.Snackbar
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.navigation.playlistRoute
import com.music.spotui.ui.navigation.folderRoute
import com.music.spotui.ui.navigation.localPlaylistRoute
import com.music.spotui.ui.navigation.showRoute
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppPalette
import com.music.spotui.ui.viewmodel.LibraryViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(navController: NavController) {

    val libraryViewModel: LibraryViewModel = viewModel()
    val entries by libraryViewModel.entries.collectAsStateWithLifecycle()
    // The first lists of the library load in the background, ready before a tap.
    androidx.compose.runtime.LaunchedEffect((entries as? Response.Success)?.data?.take(8)?.map { it.spotifyId }) {
        val top = (entries as? Response.Success)?.data.orEmpty().take(8).mapNotNull { e ->
            when {
                e.isFolder || LibraryEdits.isPending(e.spotifyId) || e.spotifyId.startsWith(LOCAL_PLAYLIST_PREFIX) -> null
                e.spotifyId in setOf(Api.HomeCache.LOCAL_FILES_ID, Api.HomeCache.DOWNLOADS_ID, Api.HomeCache.EPISODES_ID) -> null
                // A show has a page of its own, read when it is opened.
                e.spotifyId.startsWith(Api.HomeCache.SHOW_PREFIX) -> null
                e.spotifyId == Api.HomeCache.LIKED_SONGS_ID -> "liked" to ""
                e.isPlaylist -> "playlist" to e.spotifyId
                else -> "album" to e.spotifyId
            }
        }
        if (top.isNotEmpty()) ContextViewModel.prefetchSoon(top)
    }
    val account by libraryViewModel.account.collectAsStateWithLifecycle()
    var showAccount by remember { mutableStateOf(false) }
    val context = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { com.music.spotui.data.api.ProfileCache.ensure(context) }
    // Spotify-style layout toggle: rows or a 3-column grid, persisted across runs.
    var gridView by remember { mutableStateOf(isLibraryGridView(context)) }
    var searchActive by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var searchQuery by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // The filter chips under the title: Spotify's filters combine, so several can be on at once
    // (Albums and Podcasts show both), and none chosen shows everything. Kept while the screen is open.
    var chips by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(setOf<com.music.spotui.data.local.LibraryChip>()) }
    // Rows picked to change them together; null while the list is not picking. A row's ⋯ menu
    // ("Select"), the bar with the ticks, or a long press where rows are not moved starts it.
    var picked by remember { mutableStateOf<Set<LibraryEntry>?>(null) }
    // What the bar does next: add the picked rows' songs to a playlist, or take them out of the library.
    var addingToList by remember { mutableStateOf<List<String>?>(null) }
    var removingPick by remember { mutableStateOf<Set<LibraryEntry>?>(null) }
    androidx.activity.compose.BackHandler(enabled = picked != null) { picked = null }
    // Each picked row leaves at once (LibraryEdits) and is written as Spotify takes it; a refusal puts it back.
    fun removeFromLibrary(cards: Set<LibraryEntry>) {
        val api = app.myspoti.host.android.MyspotiRuntime.api
        for (e in cards) LibraryEdits.run(context, LibraryEdits.Remove(e.uri), write = {
            // A playlist leaves the rootlist and stays on the account; an album or a show
            // leaves what the account saved.
            if (e.isPlaylist) api.playlists.unfollow(e.uri) else api.library.remove(listOf(e.uri))
            com.music.spotui.data.api.LibraryFolders.changed()
        })
    }

    if (showAccount) {
        AccountSheet(
            account = (account as? Response.Success)?.data ?: AccountModel(),
            navController = navController,
            onDismiss = { showAccount = false },
        )
    }

    // The picked rows' songs into another playlist; closing the sheet ends the picking.
    addingToList?.let { sources ->
        com.music.spotui.ui.components.AddCollectionsToPlaylistSheet(sources) { addingToList = null; picked = null }
    }
    // Taking several rows out of the library is asked before it is done.
    removingPick?.let { cards ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removingPick = null },
            containerColor = tone(0xFF282828),
            title = { Text(stringResource(R.string.library_more_remove_title), color = AppText) },
            text = { Text(pluralStringResource(R.plurals.library_more_remove_text, cards.size, cards.size), color = AppMuted) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    removingPick = null
                    picked = null
                    removeFromLibrary(cards)
                }) { Text(stringResource(R.string.library_more_remove_confirm), color = AppAccent) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { removingPick = null }) { Text(stringResource(R.string.cancel), color = AppText) }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(AppBackground.toArgb()))
            .statusBarsPadding()
    ) {
        val picking = picked
        // Picking rows: the bar with the count stands in for the title, the search and the filters.
        if (picking != null) com.music.spotui.ui.components.LibrarySelectionBar(
            count = picking.size,
            onClose = { picked = null },
            // A show's episodes are no songs, so they are only taken out of the library here.
            canAddToPlaylist = picking.all { it.uri.startsWith("spotify:playlist:") || it.uri.startsWith("spotify:album:") },
            onAddToPlaylist = { addingToList = picking.map { it.uri } },
            onRemove = { removingPick = picking },
        ) else
        // Header: title + account avatar. Built by hand (rather than a fixed-height
        // TopAppBar) so the title isn't clipped under the status bar.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp, 12.dp, 16.dp, 8.dp)
        ) {
            Text(
                text = stringResource(R.string.navigationbar_musicappitems_yourlibrary_title),
                fontWeight = FontWeight.Bold,
                color = AppText,
                fontSize = 22.sp,
                // The title itself scrolls the list to its top in the official app
                // ("Appuyez pour faire défiler jusqu'en haut de la liste").
                modifier = Modifier
                    .weight(1f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { com.music.spotui.ui.navigation.TabReselect.emit(Routes.Library.route) },
            )
            var creating by remember { mutableStateOf(false) }
            if (creating) LibraryCreateSheet(navController, onDismiss = { creating = false }, onLibraryChanged = { libraryViewModel.load() })
            Icon(
                painter = painterResource(R.drawable.ic_add),
                contentDescription = stringResource(R.string.create_playlist_content_description),
                tint = AppText,
                modifier = Modifier.pressable(0.96f) { creating = true }.padding(end = 14.dp).size(22.dp),
            )
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = stringResource(R.string.library_search_text_hint),
                tint = if (searchActive) Color(AppPalette.toArgb()) else AppText,
                modifier = Modifier.pressable(0.96f) {
                        searchActive = !searchActive
                        if (!searchActive) searchQuery = ""
                    }
                    .padding(end = 14.dp)
                    .size(22.dp)
                    ,
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(tone(0xFF3A3A3A))
                    .clickable { showAccount = true },
                contentAlignment = Alignment.Center
            ) {
                val avatar = (account as? Response.Success)?.data?.imageUrl.orEmpty()
                if (avatar.isNotBlank()) {
                    AccountAvatar(avatar, 34.dp)
                } else {
                    Icon(Icons.Default.Person, contentDescription = stringResource(R.string.account_title), tint = AppText, modifier = Modifier.size(20.dp))
                }
            }
        }

        if (picking == null) LibraryChipRow(chips) { chips = if (it in chips) chips - it else chips + it }

        // Grid/list switch, like the icon at the top-right of Spotify's library.
        if (picking == null) Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp, 0.dp, 16.dp, 4.dp)
        ) {
            var sorting by remember { mutableStateOf(false) }
            if (sorting) LibrarySortSheet(onDismiss = { sorting = false })
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.pressable(0.96f) { sorting = true }.padding(vertical = 4.dp),
            ) {
                Icon(Icons.Default.SwapVert, contentDescription = null, tint = AppText, modifier = Modifier.size(18.dp))
                Text(stringResource(sortLabel(LibraryOrder.sort)), color = AppText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 6.dp))
            }
            Spacer(modifier = Modifier.weight(1f))
            // Picking rows starts here too: a grid tile has no ⋯ menu, and a long press moves it.
            if ((entries as? Response.Success)?.data.orEmpty().isNotEmpty()) Icon(
                Icons.Outlined.Checklist,
                contentDescription = stringResource(R.string.library_more_select),
                tint = AppText,
                modifier = Modifier.pressable(0.96f) { picked = emptySet() }.padding(end = 14.dp).size(18.dp),
            )
            Icon(
                painter = painterResource(if (gridView) R.drawable.ic_view_list else R.drawable.ic_view_grid),
                contentDescription = if (gridView) stringResource(R.string.list_view) else stringResource(R.string.grid_view),
                tint = AppText,
                modifier = Modifier.pressable(0.96f) {
                        gridView = !gridView
                        setLibraryGridView(context, gridView)
                    }
                    .size(18.dp)
                    
            )
        }

        AnimatedVisibility(visible = searchActive && picking == null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp, 0.dp, 16.dp, 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tone(0xFF252525))
                    .padding(horizontal = 12.dp),
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = Color(0xFF888888), modifier = Modifier.size(18.dp))
                val searchFocus = remember { FocusRequester() }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    textStyle = TextStyle(color = AppText, fontSize = 15.sp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(8.dp, 10.dp)
                        .focusRequester(searchFocus),
                    decorationBox = { inner ->
                        Box {
                            if (searchQuery.isEmpty()) Text(stringResource(R.string.navigationbar_musicappitems_search_title), color = Color(0xFF888888), fontSize = 15.sp)
                            inner()
                        }
                    },
                )
                if (searchQuery.isNotEmpty()) SearchClearButton(searchFocus, Color(0xFF888888)) { searchQuery = "" }
            }
        }

        val followedArtists by libraryViewModel.followedArtists.collectAsStateWithLifecycle()
        val showsLoad by libraryViewModel.followedShows.collectAsStateWithLifecycle()
        val followedShows = (showsLoad as? Response.Success)?.data.orEmpty()
        // The shows are only read once the Podcasts chip is chosen.
        androidx.compose.runtime.LaunchedEffect(com.music.spotui.data.local.LibraryChip.PODCASTS in chips) {
            if (com.music.spotui.data.local.LibraryChip.PODCASTS in chips) libraryViewModel.loadFollowedShows()
        }
        val refreshing by libraryViewModel.refreshing.collectAsStateWithLifecycle()
        when (entries) {
            is Response.Loading -> LibrarySkeleton(PaddingValues(0.dp))
            // Offline / error: the pinned folders (Local Files, Downloaded) stay reachable.
            else -> androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { libraryViewModel.refresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
                val localName = stringResource(R.string.local_files_title)
                val downloadsName = stringResource(R.string.collection_downloaded)
                val localSubtitle = stringResource(R.string.assisted_curation_search_playlist) + " • " + stringResource(R.string.local_playlist_subtitle)
                val hasDownloads = com.music.spotui.data.offline.OfflineStore.tracks.isNotEmpty() ||
                    com.music.spotui.data.offline.OfflineDownloader.requests.isNotEmpty()
                val likedName = stringResource(R.string.collection_liked_songs_title)
                // Liked Songs, Local Files and Downloaded stay on top; the rest follows the
                // chosen sort. "Récents" is not here: it lives on the profile panel, as in the
                // official app (it is the account's history, not a library folder).
                val radioOn = com.music.spotui.radio.RadioFeaturePref.on
                val radioName = stringResource(R.string.live_radio_title)
                val packageName = LocalContext.current.packageName
                val base = (entries as? Response.Success)?.data ?: emptyList()
                // The sort, the custom order and the phone's own playlists are read here, so the page
                // redraws when they change; the arrangement below only runs when one of them does.
                val sort = com.music.spotui.data.local.LibraryOrder.sort
                val orderVersion = com.music.spotui.data.local.LibraryOrder.version
                val saved = remember(orderVersion) { com.music.spotui.data.local.LibraryOrder.custom(com.music.spotui.data.local.LibraryOrder.ROOT) }
                val localLists = com.music.spotui.data.local.LocalPlaylists.list()
                val rootPinned = base.indexOfFirst { it.spotifyId == Api.HomeCache.LIKED_SONGS_ID } + 2 +
                    (if (hasDownloads) 1 else 0) + (if (radioOn) 1 else 0)
                // Pins past Spotify's own four, kept on this phone: read here so a new one redraws the page.
                val localPins = com.music.spotui.data.local.LocalPins.uris
                val allEntries = remember(base, localName, downloadsName, localSubtitle, likedName, radioName, packageName, hasDownloads, radioOn, sort, saved, localLists, localPins) {
                    base.map {
                        val named = if (it.spotifyId == Api.HomeCache.LIKED_SONGS_ID) it.copy(name = likedName, subtitle = "") else it
                        if (com.music.spotui.data.local.LocalPins.has(named.uri)) named.copy(pinned = true) else named
                    }.let { list ->
                        // "Local Files" pinned right under Liked Songs, as in the official app.
                        val local = com.music.spotui.data.entity.LibraryEntry(
                            spotifyId = Api.HomeCache.LOCAL_FILES_ID, name = localName, subtitle = "",
                            coverUri = "android.resource://$packageName/drawable/local_files_cover", isPlaylist = true,
                        )
                        // Live Radio, right under Local Files — behind the Settings > Playback toggle.
                        val radio = com.music.spotui.data.entity.LibraryEntry(
                            spotifyId = com.music.spotui.radio.RadioFeaturePref.LIBRARY_ENTRY_ID, name = radioName, subtitle = "",
                            coverUri = "android.resource://$packageName/drawable/live_radio_cover", isPlaylist = true,
                        )
                        // "Downloaded" right after it, once something was downloaded.
                        val downloads = com.music.spotui.data.entity.LibraryEntry(
                            spotifyId = Api.HomeCache.DOWNLOADS_ID, name = downloadsName, subtitle = "", coverUri = "", isPlaylist = true,
                        )
                        val at = list.indexOfFirst { it.spotifyId == Api.HomeCache.LIKED_SONGS_ID } + 1
                        // Then the phone's own playlists (files of this phone, not on Spotify).
                        val own = localLists.map { p ->
                            com.music.spotui.data.entity.LibraryEntry(
                                spotifyId = LOCAL_PLAYLIST_PREFIX + p.id, name = p.name,
                                subtitle = localSubtitle, coverUri = "", isPlaylist = true,
                            )
                        }
                        list.take(at) + local + (if (radioOn) listOf(radio) else emptyList()) +
                            (if (hasDownloads) listOf(downloads) else emptyList()) + own + list.drop(at)
                    }.let { list -> com.music.spotui.data.local.LibraryOrder.arrange(list, sort, saved, rootPinned) }
                }
                // Read through the name, which redraws the screen once the account is known.
                val myId = com.music.spotui.data.api.ProfileCache.name?.let { com.music.spotui.data.api.ProfileCache.id }
                // Each chosen chip keeps its rows by LibraryChips' own rule (the immersive library's
                // too); what is on screen is the rows of all of them together, none chosen: everything.
                // The chips' own pass (one per chosen chip) only runs when one of these changes.
                val (chipEntries, chipArtists) = remember(chips, allEntries, followedArtists, followedShows, myId) {
                    if (chips.isEmpty()) allEntries to followedArtists else {
                        val parts = chips.map { chosen ->
                            // A show is saved like an album but is not one: it has the Podcasts chip of its
                            // own, which LibraryChips reads the kind from (neither playlist nor folder).
                            val pool = if (chosen == com.music.spotui.data.local.LibraryChip.ALBUMS)
                                allEntries.filterNot { it.uri.startsWith("spotify:show:") } else allEntries
                            com.music.spotui.data.local.LibraryChips.apply(chosen, pool, followedArtists,
                                setOf(Api.HomeCache.LIKED_SONGS_ID, Api.HomeCache.LOCAL_FILES_ID, Api.HomeCache.DOWNLOADS_ID,
                                    com.music.spotui.radio.RadioFeaturePref.LIBRARY_ENTRY_ID),
                                myId, followedShows, setOf(Api.HomeCache.EPISODES_ID))
                        }
                        val keptRows = parts.flatMapTo(HashSet()) { part -> part.first.map { com.music.spotui.data.local.LibraryOrder.key(it) } }
                        val keptArtists = parts.flatMapTo(HashSet()) { part -> part.second.map { it.id } }
                        // The library's own order whichever chips kept a row, then the rows read apart from
                        // it (a show filed in a folder, "New episodes"); that one keeps the top of the
                        // shows, where it was read first.
                        val libraryKeys = allEntries.mapTo(HashSet()) { com.music.spotui.data.local.LibraryOrder.key(it) }
                        val fromLibrary = allEntries.filter { com.music.spotui.data.local.LibraryOrder.key(it) in keptRows }
                        val apart = parts.flatMap { it.first }.filter { com.music.spotui.data.local.LibraryOrder.key(it) !in libraryKeys }
                        val newEpisodes = apart.firstOrNull { it.spotifyId == Api.HomeCache.NEW_EPISODES_ID }
                        (listOfNotNull(newEpisodes) + fromLibrary + apart).distinctBy { com.music.spotui.data.local.LibraryOrder.key(it) } to
                            followedArtists.filter { it.id in keptArtists }
                    }
                }
                val filteredEntries = remember(searchQuery, chipEntries) {
                    if (searchQuery.isBlank()) chipEntries
                    else chipEntries.filter {
                        it.name.contains(searchQuery, ignoreCase = true) ||
                        it.subtitle.contains(searchQuery, ignoreCase = true)
                    }
                }
                // "Hide podcasts and audiobooks" (Settings): the shows leave the library list too.
                val visibleEntries = if (com.music.spotui.data.preferences.ContentFilters.hidePodcasts)
                    filteredEntries.filterNot { it.uri.startsWith("spotify:show:") || it.spotifyId == Api.HomeCache.EPISODES_ID }
                else filteredEntries
                val filteredArtists = remember(chipArtists, sort) {
                    com.music.spotui.data.local.LibraryOrder.arrangeArtists(chipArtists, sort)
                }.let { sorted ->
                    if (searchQuery.isBlank()) sorted else sorted.filter { it.name.contains(searchQuery, ignoreCase = true) }
                }
                // Moving rows only makes sense on the whole list.
                val movable = searchQuery.isBlank() && chips.isEmpty()
                // The Podcasts chip waits for the shows, and says when none is followed or they could not be read (#136).
                val podcasts = com.music.spotui.data.local.LibraryChip.PODCASTS in chips
                val chipNote = when {
                    !podcasts -> null
                    showsLoad is Response.Error -> stringResource(R.string.library_podcasts_error)
                    showsLoad is Response.Success && followedShows.none { it.spotifyId.startsWith(Api.HomeCache.SHOW_PREFIX) } &&
                        searchQuery.isBlank() -> stringResource(R.string.library_podcasts_empty)
                    else -> null
                }
                val chipRetry: (() -> Unit)? = if (podcasts && showsLoad is Response.Error) { { libraryViewModel.loadFollowedShows() } } else null
                // The picked rows, ticked on their own keys; a tap then ticks instead of opening.
                val ticked = picking?.mapTo(HashSet()) { LibraryOrder.key(it) }
                // A row joins or leaves the pick (the whole entries are kept: the bar acts on them).
                fun pick(entry: LibraryEntry) = picked?.let { s ->
                    picked = if (s.any { LibraryOrder.key(it) == LibraryOrder.key(entry) })
                        s.filterNot { LibraryOrder.key(it) == LibraryOrder.key(entry) }.toSet() else s + entry
                }
                if (podcasts && showsLoad is Response.Loading) LibrarySkeleton(PaddingValues(0.dp))
                else if (gridView) LibraryGridScreen(PaddingValues(0.dp), visibleEntries, filteredArtists, navController,
                    reorderLevel = if (movable) LibraryOrder.ROOT else null, pinned = rootPinned, note = chipNote, onRetry = chipRetry,
                    selection = ticked, onPick = ::pick, onSelectRow = { e -> if (picked == null) picked = setOf(e) })
                else SumUpLibraryScreen(PaddingValues(0.dp), visibleEntries, filteredArtists, navController,
                    reorderLevel = if (movable) LibraryOrder.ROOT else null, pinned = rootPinned,
                    onChanged = { libraryViewModel.load() }, note = chipNote, onRetry = chipRetry,
                    selection = ticked, onPick = ::pick, onSelectRow = { e -> if (picked == null) picked = setOf(e) })
                if (entries !is Response.Success) Box(modifier = Modifier.padding(20.dp, 100.dp)) { Snackbar(showMessage = stringResource(R.string.library_error)) }
            }
        }
    }
}

/**
 * Playlists / By me / Artists / Albums / Podcasts / Songs: any of them can be on, and the rows
 * are those of every chip on at once (Spotify's filters combine); with none on, everything shows.
 */
@Composable
private fun LibraryChipRow(chosen: Set<com.music.spotui.data.local.LibraryChip>, onTap: (com.music.spotui.data.local.LibraryChip) -> Unit) {
    val chips = listOf(
        com.music.spotui.data.local.LibraryChip.PLAYLISTS to R.string.library_chip_playlists,
        com.music.spotui.data.local.LibraryChip.BY_ME to R.string.library_chip_by_me,
        com.music.spotui.data.local.LibraryChip.ARTISTS to R.string.library_chip_artists,
        com.music.spotui.data.local.LibraryChip.ALBUMS to R.string.library_chip_albums,
        com.music.spotui.data.local.LibraryChip.PODCASTS to R.string.library_chip_podcasts,
        com.music.spotui.data.local.LibraryChip.SONGS to R.string.library_chip_songs,
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(16.dp, 0.dp, 16.dp, 6.dp),
    ) {
        for ((chip, label) in chips) {
            val on = chip in chosen
            Text(
                stringResource(label),
                color = if (on) Color.Black else AppText,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) com.music.spotui.ui.theme.AppAccent else tone(0xFF2A2A2A))
                    .clickable { onTap(chip) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun AccountAvatar(url: String, size: androidx.compose.ui.unit.Dp) {
    GlideImage(
        transition = CrossFade,
        modifier = Modifier.size(size).clip(CircleShape),
        model = url,
        contentScale = ContentScale.Crop,
        contentDescription = ""
    )
}

@OptIn(ExperimentalGlideComposeApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SumUpLibraryScreen(
    padding: PaddingValues,
    entries: List<LibraryEntry>,
    followedArtists: List<com.music.spotui.data.entity.ArtistsModel>,
    navController: NavController,
    /** The library level whose order a long press then a drag changes; null: no moving. */
    reorderLevel: String? = null,
    /** Entries at the top that never move (Liked Songs, Local Files, Downloaded). */
    pinned: Int = 0,
    /** A pin, move or delete changed the library: load it again. */
    onChanged: () -> Unit = {},
    /** Said under the rows, in place of "Your Library is empty" (a chip with nothing of its own). */
    note: String? = null,
    /** With [note]: it tells a failure, and offers to try again. */
    onRetry: (() -> Unit)? = null,
    /** The keys of the rows ticked; null while the list is not picking, and a tap then opens the row. */
    selection: Set<String>? = null,
    /** A row ticked or unticked. */
    onPick: (LibraryEntry) -> Unit = {},
    /** Picking starts on this row (its menu's "Select", a long press where it cannot be moved). */
    onSelectRow: (LibraryEntry) -> Unit = {},
) {
    var itemMenu by remember { mutableStateOf<LibraryEntry?>(null) }
    // A row's ⋯ menu. "Select" is only offered while the list is not picking, and folders have
    // their own way out of the library ("Delete folder"), so they are left alone here.
    itemMenu?.let { e -> LibraryItemSheet(e, onDismiss = { itemMenu = null }, onChanged = onChanged,
        onSelect = if (selection == null && e.uri.isNotBlank() && !e.isFolder) ({ onSelectRow(e) }) else null) }
    if (entries.isEmpty() && followedArtists.isEmpty() && note == null) {
        Box(modifier = Modifier.padding(20.dp, 40.dp)) { Snackbar(showMessage = stringResource(R.string.library_empty)) }
        return
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // One key per followed artist, made once per load (see the rows' items).
    val artistKeys = remember(followedArtists) { com.music.spotui.ui.components.uniqueKeys(followedArtists.map { "artist:${it.id.ifBlank { it.name }}" }) }
    // Re-tap on the Library tab (or on the "Bibliothèque" title): animated scroll back to
    // the top of the rows already loaded, exactly like the official app.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.music.spotui.ui.navigation.TabReselect.library.collect {
            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                listState.animateScrollToItem(0)
            }
        }
    }
    val haptic = com.music.spotui.di.rememberSpotlessHapticFeedback()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // The rows as shown, moved live under the finger; saved when the finger lifts.
    // One state for the screen's life: the drag gestures hold on to it.
    var rows by remember { mutableStateOf(entries.distinctBy { LibraryOrder.key(it) }) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    val level by androidx.compose.runtime.rememberUpdatedState(reorderLevel)
    val fixed by androidx.compose.runtime.rememberUpdatedState(pinned)
    androidx.compose.runtime.LaunchedEffect(entries) {
        if (dragKey == null) rows = entries.distinctBy { LibraryOrder.key(it) }
    }

    // Moves the dragged row to the row its centre is over (pinned rows excluded).
    fun follow() {
        val key = dragKey ?: return
        val info = listState.layoutInfo.visibleItemsInfo
        val dragged = info.firstOrNull { it.key == key } ?: return
        val centre = dragged.offset + dragOffset + dragged.size / 2f
        val target = info.firstOrNull { it.key != key && it.key is String && centre.toInt() in it.offset until it.offset + it.size } ?: return
        val from = rows.indexOfFirst { LibraryOrder.key(it) == key }
        val to = rows.indexOfFirst { LibraryOrder.key(it) == target.key }
        if (from < fixed || to < fixed || from < 0 || to < 0) return
        // Keeps the list still when the first visible row is involved.
        if (listState.firstVisibleItemIndex == from || listState.firstVisibleItemIndex == to)
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        rows = rows.toMutableList().apply { add(to, removeAt(from)) }
        dragOffset += dragged.offset - target.offset
    }

    fun finish() {
        val at = level
        if (dragKey != null && at != null) LibraryOrder.saveCustom(at, rows.drop(fixed).map { LibraryOrder.key(it) })
        dragKey = null
        dragOffset = 0f
    }

    // Near the top or bottom edge, the list scrolls by itself while a row is dragged.
    androidx.compose.runtime.LaunchedEffect(dragKey) {
        if (dragKey == null) return@LaunchedEffect
        val edge = with(density) { 72.dp.toPx() }
        while (dragKey != null) {
            val info = listState.layoutInfo
            val dragged = info.visibleItemsInfo.firstOrNull { it.key == dragKey }
            if (dragged != null) {
                val top = dragged.offset + dragOffset
                val bottom = top + dragged.size
                val speed = when {
                    bottom > info.viewportEndOffset - edge -> 18f
                    top < info.viewportStartOffset + edge -> -18f
                    else -> 0f
                }
                if (speed != 0f) {
                    val moved = listState.scrollBy(speed)
                    dragOffset += moved
                    follow()
                }
            }
            androidx.compose.runtime.withFrameNanos { }
        }
    }

    Box(Modifier.fillMaxSize().padding(padding)) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 10.dp, bottom = com.music.spotui.ui.components.bottomBarsSpace()),
        modifier = Modifier
            .fillMaxSize()
            .background(com.music.spotui.ui.theme.AppBackground)
    ) {
        itemsIndexed(rows, key = { _, e -> LibraryOrder.key(e) }) { index, entry ->
            val key = LibraryOrder.key(entry)
            val dragged = dragKey == key
            val movable = reorderLevel != null && index >= pinned
            // The app's own rows (Liked Songs, Downloaded, Local Files, a phone playlist) are no
            // collection to take out of the library or add to a playlist: they are never picked.
            val selectable = entry.uri.isNotBlank() && !entry.isFolder && !LibraryEdits.isPending(entry.spotifyId)
            val press = remember { MutableInteractionSource() }
            Row(
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    // Same modifier chain while dragging: changing its shape would rebuild the
                    // gesture detector below and cancel the drag as soon as it starts.
                    .animateItem(fadeInSpec = null, fadeOutSpec = null,
                        placementSpec = if (dragged) null else androidx.compose.animation.core.spring(
                            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                            visibilityThreshold = androidx.compose.ui.unit.IntOffset.VisibilityThreshold))
                    .zIndex(if (dragged) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (dragged) dragOffset else 0f
                        if (dragged) { scaleX = 1.03f; scaleY = 1.03f }
                    }
                    .background(if (dragged) tone(0xFF2A2A2A) else Color.Transparent, RoundedCornerShape(8.dp))
                    .pressHint { prefetchLibraryEntry(entry) }
                    .pressScale(press, 0.96f)
                    .combinedClickable(
                        interactionSource = press,
                        indication = null,
                        role = androidx.compose.ui.semantics.Role.Button,
                        onClick = { if (selection == null) openLibraryEntry(entry, navController) else if (selectable) onPick(entry) },
                        // A long press picks the row where a drag cannot move it; where it can, moving keeps it.
                        onLongClick = if (selection == null && !movable && selectable) ({
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            onSelectRow(entry)
                        }) else null,
                    )
                    // Inside the clickable, so a long press that ends without moving opens nothing.
                    .then(if (!movable || selection != null) Modifier else Modifier.pointerInput(key) {
                        try { detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                dragKey = key
                                dragOffset = 0f
                            },
                            onDrag = { change, amount -> change.consume(); dragOffset += amount.y; follow() },
                            onDragEnd = { finish() },
                            onDragCancel = { finish() },
                        ) } finally { if (dragKey == key) finish() }
                    })
                    .fillMaxWidth()
                    .padding(if (selection != null) 12.dp else 20.dp, 6.dp)
            ) {
                if (selection != null) {
                    // A row with no tick of its own keeps the tick's room, so the covers line up.
                    if (selectable) com.music.spotui.ui.components.SelectionCheck(selection.contains(key))
                    else Spacer(Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                }
                LibraryEntryCover(entry, Modifier
                    .size(55.dp)
                    .clip(RoundedCornerShape(if (entry.isPlaylist) 6.dp else 4.dp)),
                )
                Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(text = entry.name, color = AppText, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (entry.pinned) Icon(Icons.Default.PushPin, null, tint = com.music.spotui.ui.theme.AppAccent,
                            modifier = Modifier.padding(end = 4.dp).size(12.dp))
                        Text(text = entry.subtitle, color = AppMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (selection == null && entry.uri.isNotBlank() && !LibraryEdits.isPending(entry.spotifyId)) Icon(Icons.Default.MoreVert, stringResource(R.string.content_description_context_menu),
                    tint = AppMuted, modifier = Modifier.size(36.dp).clip(CircleShape).clickable { itemMenu = entry }.padding(6.dp))
            }
        }
        // ── Artists the user follows on Spotify ──
        if (followedArtists.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.song_dna_search_chip_followed_artists),
                    color = AppText,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(20.dp, 16.dp, 20.dp, 4.dp),
                )
            }
            // Keyed by the artist: a refresh that adds or drops one moves the rows after it
            // instead of redrawing every row below (and keeps their press and image state).
            items(followedArtists.size, key = { artistKeys[it] }) { i ->
                val artist = followedArtists[i]
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.pressable(0.96f) { navController.navigate(artistRoute(artist.name, artist.id)) }
                        .fillMaxWidth()
                        .padding(20.dp, 6.dp)
                        
                ) {
                    GlideImage(
                        transition = CrossFade,
                        modifier = Modifier
                            .size(55.dp)
                            .clip(CircleShape),
                        model = artist.coverUri,
                        contentScale = ContentScale.Crop,
                        contentDescription = ""
                    )
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(text = artist.name, color = AppText, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(text = stringResource(R.string.artist_subtitle), color = AppMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        if (note != null) item(key = "library:note") { LibraryNote(note, onRetry) }
    }
    com.music.spotui.ui.components.FastScrollbar(listState, Modifier.align(Alignment.CenterEnd))
    }
}

/** An entry's artwork: Spotify's image, or the drawn cover of the app's own folders. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun LibraryEntryCover(entry: LibraryEntry, modifier: Modifier) {
    val drawn = when {
        entry.spotifyId == Api.HomeCache.DOWNLOADS_ID -> R.drawable.downloads_cover
        entry.spotifyId == Api.HomeCache.LOCAL_FILES_ID || entry.spotifyId.startsWith(LOCAL_PLAYLIST_PREFIX) -> R.drawable.local_files_cover
        entry.spotifyId == com.music.spotui.radio.RadioFeaturePref.LIBRARY_ENTRY_ID -> R.drawable.live_radio_cover
        entry.isFolder -> R.drawable.folder_cover
        else -> 0
    }
    // Vector drawables are drawn directly (Glide left them blank).
    if (drawn != 0) androidx.compose.foundation.Image(painterResource(drawn), contentDescription = null, modifier = modifier)
    else GlideImage(transition = CrossFade, model = entry.coverUri, contentScale = ContentScale.Crop, contentDescription = "", modifier = modifier)
}

/** Library ids of the phone's own playlists (see LocalPlaylists). */
const val LOCAL_PLAYLIST_PREFIX = "local-playlist:"

private fun prefetchLibraryEntry(entry: LibraryEntry) = when {
    LibraryEdits.isPending(entry.spotifyId) -> Unit
    entry.isFolder || entry.spotifyId.startsWith(LOCAL_PLAYLIST_PREFIX) || entry.spotifyId.startsWith(Api.HomeCache.SHOW_PREFIX) -> Unit
    entry.spotifyId == Api.HomeCache.LOCAL_FILES_ID || entry.spotifyId == Api.HomeCache.DOWNLOADS_ID || entry.spotifyId == Api.HomeCache.EPISODES_ID || entry.spotifyId == Api.HomeCache.NEW_EPISODES_ID -> Unit
    entry.spotifyId == com.music.spotui.radio.RadioFeaturePref.LIBRARY_ENTRY_ID -> Unit
    entry.spotifyId == Api.HomeCache.LIKED_SONGS_ID -> ContextViewModel.prefetch("liked", "")
    entry.isPlaylist -> ContextViewModel.prefetch("playlist", entry.spotifyId)
    else -> ContextViewModel.prefetch("album", entry.spotifyId)
}

private fun openLibraryEntry(entry: LibraryEntry, navController: NavController) {
    // A playlist or folder Spotify is still creating has no page yet.
    if (LibraryEdits.isPending(entry.spotifyId)) return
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

/**
 * Grid layout of the same library content: 3 columns of square covers with the
 * title/subtitle underneath, like Spotify's "Grid" library view. Followed
 * artists render as circles under their own full-width header.
 */
@OptIn(ExperimentalGlideComposeApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun LibraryGridScreen(
    padding: PaddingValues,
    entries: List<LibraryEntry>,
    followedArtists: List<com.music.spotui.data.entity.ArtistsModel>,
    navController: NavController,
    /** The library level whose order a long press then a drag changes; null: no moving. */
    reorderLevel: String? = null,
    /** Entries at the top that never move (Liked Songs, Local Files, Downloaded). */
    pinned: Int = 0,
    /** As in [SumUpLibraryScreen]. */
    note: String? = null,
    onRetry: (() -> Unit)? = null,
    /** As in [SumUpLibraryScreen]: the keys ticked, and how a tile joins or starts the pick. */
    selection: Set<String>? = null,
    onPick: (LibraryEntry) -> Unit = {},
    onSelectRow: (LibraryEntry) -> Unit = {},
) {
    if (entries.isEmpty() && followedArtists.isEmpty() && note == null) {
        Box(modifier = Modifier.padding(20.dp, 40.dp)) { Snackbar(showMessage = stringResource(R.string.library_empty)) }
        return
    }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    // One key per followed artist, made once per load (see the tiles' items).
    val artistKeys = remember(followedArtists) { com.music.spotui.ui.components.uniqueKeys(followedArtists.map { "artist:${it.id.ifBlank { it.name }}" }) }
    // Same re-tap shortcut as the list view: the grid animates back to its first tile.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.music.spotui.ui.navigation.TabReselect.library.collect {
            if (gridState.firstVisibleItemIndex != 0 || gridState.firstVisibleItemScrollOffset != 0) {
                gridState.animateScrollToItem(0)
            }
        }
    }
    val haptic = com.music.spotui.di.rememberSpotlessHapticFeedback()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Same as the list view, in two dimensions: the tile follows the finger and takes
    // the place of the tile its centre is over.
    var rows by remember { mutableStateOf(entries.distinctBy { LibraryOrder.key(it) }) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val level by androidx.compose.runtime.rememberUpdatedState(reorderLevel)
    val fixed by androidx.compose.runtime.rememberUpdatedState(pinned)
    androidx.compose.runtime.LaunchedEffect(entries) {
        if (dragKey == null) rows = entries.distinctBy { LibraryOrder.key(it) }
    }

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
        val from = rows.indexOfFirst { LibraryOrder.key(it) == key }
        val to = rows.indexOfFirst { LibraryOrder.key(it) == target.key }
        if (from < fixed || to < fixed || from < 0 || to < 0) return
        if (gridState.firstVisibleItemIndex == from || gridState.firstVisibleItemIndex == to)
            gridState.requestScrollToItem(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
        rows = rows.toMutableList().apply { add(to, removeAt(from)) }
        dragOffset += androidx.compose.ui.geometry.Offset(
            (dragged.offset.x - target.offset.x).toFloat(), (dragged.offset.y - target.offset.y).toFloat())
    }

    fun finish() {
        val at = level
        if (dragKey != null && at != null) LibraryOrder.saveCustom(at, rows.drop(fixed).map { LibraryOrder.key(it) })
        dragKey = null
        dragOffset = androidx.compose.ui.geometry.Offset.Zero
    }

    androidx.compose.runtime.LaunchedEffect(dragKey) {
        if (dragKey == null) return@LaunchedEffect
        val edge = with(density) { 72.dp.toPx() }
        while (dragKey != null) {
            val info = gridState.layoutInfo
            val dragged = info.visibleItemsInfo.firstOrNull { it.key == dragKey }
            if (dragged != null) {
                val top = dragged.offset.y + dragOffset.y
                val bottom = top + dragged.size.height
                val speed = when {
                    bottom > info.viewportEndOffset - edge -> 18f
                    top < info.viewportStartOffset + edge -> -18f
                    else -> 0f
                }
                if (speed != 0f) {
                    val moved = gridState.scrollBy(speed)
                    dragOffset += androidx.compose.ui.geometry.Offset(0f, moved)
                    follow()
                }
            }
            androidx.compose.runtime.withFrameNanos { }
        }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(com.music.spotui.ui.components.windowSize().columns(3, 170.dp)),
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .background(com.music.spotui.ui.theme.AppBackground),
        contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, com.music.spotui.ui.components.bottomBarsSpace()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        itemsIndexed(rows, key = { _, e -> LibraryOrder.key(e) }) { index, entry ->
            val key = LibraryOrder.key(entry)
            val dragged = dragKey == key
            val movable = reorderLevel != null && index >= pinned
            // As in the list: the app's own rows are never picked.
            val selectable = entry.uri.isNotBlank() && !entry.isFolder && !LibraryEdits.isPending(entry.spotifyId)
            val press = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    // Same modifier chain while dragging (see the list view).
                    .animateItem(fadeInSpec = null, fadeOutSpec = null,
                        placementSpec = if (dragged) null else androidx.compose.animation.core.spring(
                            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                            visibilityThreshold = androidx.compose.ui.unit.IntOffset.VisibilityThreshold))
                    .zIndex(if (dragged) 1f else 0f)
                    .graphicsLayer {
                        translationX = if (dragged) dragOffset.x else 0f
                        translationY = if (dragged) dragOffset.y else 0f
                        if (dragged) { scaleX = 1.06f; scaleY = 1.06f }
                    }
                    .pressHint { prefetchLibraryEntry(entry) }
                    .pressScale(press, 0.96f)
                    .combinedClickable(
                        interactionSource = press,
                        indication = null,
                        role = androidx.compose.ui.semantics.Role.Button,
                        onClick = { if (selection == null) openLibraryEntry(entry, navController) else if (selectable) onPick(entry) },
                        // A tile that can be moved keeps the long press for moving it.
                        onLongClick = if (selection == null && !movable && selectable) ({
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            onSelectRow(entry)
                        }) else null,
                    )
                    .then(if (!movable || selection != null) Modifier else Modifier.pointerInput(key) {
                        try { detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                dragKey = key
                                dragOffset = androidx.compose.ui.geometry.Offset.Zero
                            },
                            onDrag = { change, amount -> change.consume(); dragOffset += amount; follow() },
                            onDragEnd = { finish() },
                            onDragCancel = { finish() },
                        ) } finally { if (dragKey == key) finish() }
                    })
            ) {
                Box {
                    LibraryEntryCover(entry, Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(if (entry.isPlaylist) 6.dp else 4.dp)),
                    )
                    // The tick sits on the artwork, on a dark disc so its hollow ring shows over any cover.
                    if (selection != null && selectable) Box(
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f)).padding(4.dp),
                    ) { com.music.spotui.ui.components.SelectionCheck(selection.contains(key)) }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(text = entry.name, color = AppText, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text = entry.subtitle, color = AppMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (followedArtists.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringResource(R.string.song_dna_search_chip_followed_artists),
                    color = AppText,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            items(followedArtists.size, key = { artistKeys[it] }) { i ->
                val artist = followedArtists[i]
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.pressable(0.96f) { navController.navigate(artistRoute(artist.name, artist.id)) }
                ) {
                    GlideImage(
                        transition = CrossFade,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(CircleShape),
                        model = artist.coverUri,
                        contentScale = ContentScale.Crop,
                        contentDescription = ""
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(text = artist.name, color = AppText, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    Text(text = stringResource(R.string.artist_subtitle), color = AppMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                }
            }
        }
        if (note != null) item(key = "library:note", span = { GridItemSpan(maxLineSpan) }) { LibraryNote(note, onRetry) }
    }
}

/** A line under the library's rows: why a chip shows nothing, with "Try again" when it failed. */
@Composable
private fun LibraryNote(text: String, onRetry: (() -> Unit)?) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(20.dp, 24.dp),
    ) {
        Text(text = text, color = AppText, fontSize = 15.sp, textAlign = TextAlign.Center)
        if (onRetry != null) androidx.compose.material3.TextButton(onClick = onRetry) {
            Text(stringResource(R.string.home_retry), color = com.music.spotui.ui.theme.AppAccent)
        }
    }
}

@Composable
private fun LibrarySkeleton(padding: PaddingValues) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .background(com.music.spotui.ui.theme.AppBackground)
    ) {
        Spacer(modifier = Modifier.height(10.dp))
        repeat(8) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp, 6.dp)
            ) {
                Box(modifier = Modifier.size(55.dp).clip(RoundedCornerShape(4.dp)).background(tone(0xFF1E1E1E)))
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Box(modifier = Modifier.height(14.dp).width(160.dp).clip(RoundedCornerShape(3.dp)).background(tone(0xFF1E1E1E)))
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(modifier = Modifier.height(11.dp).width(90.dp).clip(RoundedCornerShape(3.dp)).background(tone(0xFF1E1E1E)))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountSheet(
    account: AccountModel,
    navController: NavController,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    com.music.spotui.ui.components.LookSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tone(0xFF1A1A1A),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 16.dp)
            ) {
                Box(
                    modifier = Modifier.size(56.dp).clip(CircleShape).background(tone(0xFF3A3A3A)),
                    contentAlignment = Alignment.Center
                ) {
                    if (account.imageUrl.isNotBlank()) AccountAvatar(account.imageUrl, 56.dp)
                    else Icon(Icons.Default.Person, contentDescription = null, tint = AppText, modifier = Modifier.size(30.dp))
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(account.name.ifBlank { stringResource(R.string.spotify_user) }, color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (account.email.isNotBlank()) Text(account.email, color = AppMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (account.plan.isNotBlank()) Text(stringResource(R.string.spotify_plan, account.plan), color = AppAccent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            HorizontalDivider(color = tone(0xFF2A2A2A))

            // Spotify's own account pages (plan, privacy, devices), signed in, in the app.
            val context = androidx.compose.ui.platform.LocalContext.current
            com.music.spotui.data.api.ProfileCache.id?.let { myId ->
                AccountRow(stringResource(R.string.view_profile)) {
                    onDismiss()
                    navController.navigate(com.music.spotui.ui.navigation.profileRoute(myId, account.name))
                }
            }
            AccountRow(stringResource(R.string.settings_title)) {
                onDismiss()
                navController.navigate(com.music.spotui.ui.navigation.Routes.Settings.route)
            }
            AccountRow(stringResource(R.string.account_page_title) + "  \u2197") {
                onDismiss()
                AccountBrowser.open(context, AccountBrowser.ACCOUNT_URL)
            }
            HorizontalDivider(color = tone(0xFF2A2A2A))
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AccountRow(label: String, tint: Color = AppText, onClick: () -> Unit) {
    Text(
        text = label,
        color = tint,
        fontSize = 15.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(20.dp, 16.dp)
    )
}

private fun sortLabel(sort: LibraryOrder.Sort) = when (sort) {
    LibraryOrder.Sort.CUSTOM -> R.string.your_library_sort_order_custom
    LibraryOrder.Sort.RECENTS -> R.string.library_sort_recents
    LibraryOrder.Sort.RECENTLY_ADDED -> R.string.library_sort_recently_added
    LibraryOrder.Sort.ALPHABETICAL -> R.string.your_library_sort_order_alphabetical
    LibraryOrder.Sort.CREATOR -> R.string.your_library_sort_order_creator
}

/** "Sort by": custom order (moved by hand), alphabetical or by creator. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibrarySortSheet(onDismiss: () -> Unit) {
    com.music.spotui.ui.components.LookSheet(onDismissRequest = onDismiss, containerColor = tone(0xFF282828)) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.filter_and_sort_sort_section_title), color = AppText, fontSize = 18.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            for (sort in LibraryOrder.Sort.entries) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable { LibraryOrder.choose(sort); onDismiss() }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                ) {
                    val selected = LibraryOrder.sort == sort
                    Text(stringResource(sortLabel(sort)), color = if (selected) com.music.spotui.ui.theme.AppAccent else AppText,
                        fontSize = 16.sp, modifier = Modifier.weight(1f))
                    if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = com.music.spotui.ui.theme.AppAccent, modifier = Modifier.size(20.dp))
                }
            }
            Text(stringResource(R.string.library_reorder_hint), color = AppMuted, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            Text(stringResource(R.string.library_reorder_reset), color = AppText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().clickable { LibraryOrder.reset(); onDismiss() }.padding(horizontal = 20.dp, vertical = 14.dp))
        }
    }
}
