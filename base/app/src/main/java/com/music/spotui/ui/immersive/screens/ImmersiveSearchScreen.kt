/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/screens/SearchScreen.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.rememberCoroutineScope
import com.music.spotui.ui.look.rememberFluidMotion
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import com.music.spotui.ui.immersive.components.ImmersiveSkeletonSweep
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.api.MediaCard
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.api.Features
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.AlbumsModel
import com.music.spotui.data.entity.ArtistsModel
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.entity.PodcastModel
import com.music.spotui.data.entity.SearchResults
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.RecentItem
import com.music.spotui.data.preferences.addRecentItem
import com.music.spotui.data.preferences.clearRecentItems
import com.music.spotui.data.preferences.getRecentItems
import com.music.spotui.data.preferences.removeRecentItem
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import com.music.spotui.ui.components.SwipeToQueue
import com.music.spotui.ui.components.launchVoiceSearch
import com.music.spotui.ui.components.uniqueKeys
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.ImmersiveMoreButton
import com.music.spotui.ui.immersive.components.ImmersiveRowDividerInset
import com.music.spotui.ui.immersive.components.ImmersiveSearchField
import com.music.spotui.ui.immersive.components.ImmersiveSongRow
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveLargeTitle
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.TabReselect
import kotlinx.coroutines.flow.collectLatest
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.navigation.categoryRoute
import com.music.spotui.ui.navigation.playlistRoute
import com.music.spotui.ui.navigation.profileRoute
import com.music.spotui.ui.navigation.showRoute
import com.music.spotui.ui.screens.SearchFilter
import com.music.spotui.ui.viewmodel.SearchViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Search in the Immersive look: the page's large title over a sticky search field and filter
 * pills; the category tiles and the recent searches while nothing is typed; with a query, the
 * top result then songs, artists, albums, playlists and podcasts as sections. The view model,
 * actions, recents, suggestions and sheets are those of the Classic Search screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImmersiveSearchScreen(navController: NavController) {
    val vm: SearchViewModel = viewModel()
    val fluid = rememberFluidMotion()
    val results by vm.results.collectAsState()
    val data = (results as? Response.Success)?.data ?: SearchResults()
    val context = LocalContext.current
    val text = vm.query
    val filter = vm.filter
    val search: (String) -> Unit = { vm.search(it, profilesOnly = vm.filter == SearchFilter.Profiles) }

    // Recents are the items opened from results, not the typed queries, and show only once the
    // field is focused.
    var searchFocused by remember { mutableStateOf(false) }
    var recents by remember { mutableStateOf(loadRecents(context)) }
    // The queries themselves (not the items opened from them): kept in the same store, shown
    // under "Recent searches" while the field is focused and empty.
    var queries by remember { mutableStateOf(loadRecentQueries(context)) }
    if (fluid) {
        // A root Undo card can outlive this route. Read its result even if Search has since
        // been re-created; the card itself holds no Activity, field or screen callback.
        androidx.compose.runtime.DisposableEffect(context) {
            val prefs = queryPrefs(context)
            val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == QUERY_KEY || key == null) queries = loadRecentQueries(context)
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
    }
    val recordQuery: (String) -> Unit = { typed ->
        if (typed.isNotBlank()) queries = addRecentQuery(context, typed)
    }
    var menuSong by remember { mutableStateOf<SongsModel?>(null) }
    menuSong?.let { sel ->
        ImmersiveSongOptionsSheet(song = sel, navController = navController, context = context, onDismiss = { menuSong = null })
    }
    // A tap on a result puts the keyboard away; the query and the list stay as they are.
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val dismissKeyboard = { keyboard?.hide(); focusManager.clearFocus() }
    val recordRecent: (RecentItem) -> Unit = { item ->
        dismissKeyboard()
        // The query that led to it is a search worth keeping, exactly as a submitted one is.
        recordQuery(text)
        addRecentItem(context, item)
        recents = loadRecents(context)
    }

    // Re-tapping the Search tab focuses the field and scrolls to the top; no query is re-run.
    val listState = rememberLazyListState()
    val fieldFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    // Never animate the live field or key a second copy of it by query. Keep IME, selection
    // and focus in one place and move only the hits after an explicit submit/filter change.
    fun returnToHits() {
        if (fluid && listState.firstVisibleItemIndex > 1) {
            scope.launch { listState.animateScrollToItem(1) }
        }
    }
    val reduced = com.music.spotui.ui.look.rememberReduceMotion()
    LaunchedEffect(reduced) {
        TabReselect.search.collectLatest {
            runCatching { fieldFocus.requestFocus() }
            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
            }
        }
    }

    val term = text.trim()
    val blocked = DataSaver.active
    val offline = DataSaver.offline
    val networkAllowed = !blocked && com.music.spotui.data.AppVisible.value
    val profilesOn = filter == SearchFilter.Profiles && term.isNotBlank() && networkAllowed
    val suggestionsOn = searchFocused && filter == SearchFilter.Top && term.length >= 2 && networkAllowed
    // A cache miss while offline did not actually search. Recheck the current term on
    // reconnect; SearchViewModel coalesces a request it already answered.
    var wasBlocked by remember { mutableStateOf(blocked) }
    LaunchedEffect(blocked, networkAllowed) {
        if (blocked) wasBlocked = true
        if (wasBlocked && networkAllowed) {
            wasBlocked = false
            if (term.isNotBlank() && filter != SearchFilter.Profiles) search(text)
        }
    }
    var profileRetry by remember { mutableStateOf(0) }
    val profileAnswer = key(term, profilesOn, profileRetry) {
        produceState<Response<List<MediaCard>>>(Response.Loading()) {
            if (!profilesOn) return@produceState
            delay(250)
            if (DataSaver.active) return@produceState
            value = try {
                Response.Success(MyspotiRuntime.api.search.users(term, limit = 30).items.distinctBy { it.uri })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Response.Error("")
            }
        }.value
    }
    val suggestionAnswer by produceState<Pair<String, List<String>>?>(null, term, suggestionsOn) {
        value = null
        if (!suggestionsOn) return@produceState
        delay(300)
        if (DataSaver.active) return@produceState
        try {
            value = term to MyspotiRuntime.api.search.suggestions(term, 6)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { /* generic results still work */ }
    }
    val profiles = (profileAnswer as? Response.Success)?.data.orEmpty()
    val profileTab = filter == SearchFilter.Profiles
    val answer: Response<*> = if (profileTab) profileAnswer else results
    val emptyReason = emptySearchReason(offline, blocked, answer is Response.Loading<*>, answer is Response.Error<*>)
    val suggestions = remember(suggestionsOn, term, suggestionAnswer) {
        if (suggestionsOn) searchCompletions(term, suggestionAnswer) else emptyList()
    }
    // Hold a static placeholder during the existing debounce rather than starting and
    // tearing down the animation at every keypress. Fast/cached results need no clock.
    val sweep = if (term.isNotBlank() && emptyReason == EmptySearchReason.LOADING) key(term, profileTab) {
        produceState(false) {
            delay(if (profileTab) 250L else 300L)
            value = true
        }.value
    } else false
    val tiles = rememberBrowseTiles()

    val title = stringResource(R.string.navigationbar_musicappitems_search_title)
    // The player's own state, read by each result row where it draws: a track change then redraws
    // that row, not the whole page and every section's keys with it.
    val currentSongId = remember { { vm.currentSongId.value } }
    val playingNow = remember { { Graph.currentSongState.playingState.value } }
    val playSong: (SongsModel) -> Unit = { song ->
        // A radio from the tapped track (queue = this song + recommendations), not the list.
        vm.startRadioFromSong(song)
        SongPlayer.playSong(song.url, context, songs = listOf(song), alone = true)
        vm.updateSongState(song.coverUri, song.title, song.singer, true, song.id, 0, song.album)
    }

    ImmersiveSkeletonSweep(active = sweep) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Immersive.Page)) {
            val browseCols = browseColumns(maxWidth.value, com.music.spotui.ui.components.windowSize().large)
            val tileRows = remember(tiles, browseCols) { tiles.chunked(browseCols) }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome),
                modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
            ) {
                immersiveLargeTitle(title)
                stickyHeader(key = "search:field") {
                    Column(Modifier.fillMaxWidth().background(Immersive.Page)
                        .then(if (fluid) Modifier.animateContentSize(tween(200)) else Modifier)
                        .padding(top = 4.dp, bottom = 6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter),
                        ) {
                            ImmersiveSearchField(
                                query = text,
                                onQueryChange = { search(it) },
                                onSubmit = {
                                    search(text)
                                    recordQuery(text)
                                    returnToHits()
                                },
                                focusRequester = fieldFocus,
                                placeholder = stringResource(R.string.search_header_field_hint),
                                modifier = Modifier
                                    .weight(1f)
                                    .onFocusChanged { searchFocused = it.hasFocus },
                            )
                            Spacer(Modifier.width(8.dp))
                            // Voice search: the Google app's own "Search with your voice" for music.
                            ImmersiveVoiceSearchButton(onClick = { launchVoiceSearch(context) })
                        }
                        if (text.isNotBlank()) {
                            ImmersiveChipRow {
                                val filters = SearchFilter.entries.filter { it != SearchFilter.Podcasts || Features.PODCASTS }
                                filters.forEach { f ->
                                    val on = f == filter
                                    ImmersiveChip(stringResource(f.label), selected = on) {
                                        vm.filter = if (on && f != SearchFilter.Top) SearchFilter.Top else f
                                        search(text)
                                        returnToHits()
                                    }
                                }
                            }
                        }
                    }
                }

                if (text.isBlank()) {
                    if (searchFocused && queries.isNotEmpty()) {
                        recentQueries(
                            queries = queries,
                            fluid = fluid,
                            onRun = { query -> search(query) },
                            onRemove = { query ->
                                if (!fluid) queries = removeRecentQuery(context, query)
                                else {
                                    val app = context.applicationContext
                                    val (remaining, undo) = removeQueryWithUndo(app, query)
                                    queries = remaining
                                    if (undo != null) showLocalUndo(app, R.string.fluid_query_removed, undo)
                                }
                            },
                            onClear = { queries = clearRecentQueries(context) },
                        )
                    }
                    if (searchFocused && recents.isNotEmpty()) {
                        recentSearches(
                            recents = recents,
                            onOpen = { item -> openRecent(item, navController, vm, context) },
                            onRemove = {
                                removeRecentItem(context, it)
                                recents = loadRecents(context)
                            },
                            onClear = {
                                clearRecentItems(context)
                                recents = emptyList()
                                // The account's own list too, so other devices forget them as well.
                                val runtime = MyspotiRuntime
                                runtime.scope.launch { runCatching { runtime.api.search.clearRecent() } }
                            },
                        )
                    }
                    // The tiles stay under the recents rather than being replaced by them: the page
                    // browses nothing else, and the reason a search is opened is usually to leave it.
                    item(key = "search:browse-header", contentType = "section-header") { SectionHeader(stringResource(R.string.browse_all)) }
                    items(tileRows, key = { row -> "browse:" + row.first().key }, contentType = { "browse" }) { row ->
                        BrowseTileRow(row = row, columns = browseCols) { tile ->
                            // A genre opens a catalogue (a page of curated playlists), not a keyword search.
                            if (tile.key == ImmersiveNewReleasesGenre) navController.navigate(Routes.NewReleases.route)
                            else navController.navigate(categoryRoute(tile.key, tile.title))
                        }
                    }
                } else {
                    if (suggestions.isNotEmpty()) item(key = "search:suggestions", contentType = "suggestions") {
                        key(term) {
                            ImmersiveChipRow {
                                suggestions.forEach { completion ->
                                    ImmersiveChip(completion, selected = false) {
                                        search(completion)
                                        recordQuery(completion)
                                        if (completion == term) dismissKeyboard()
                                    }
                                }
                            }
                        }
                    }
                    searchResults(
                        data = data,
                        fluid = fluid,
                        filter = filter,
                        profiles = profiles,
                        text = text,
                        emptyReason = emptyReason,
                        onRetry = { if (profileTab) profileRetry++ else vm.retry() },
                        onClearQuery = { search("") },
                        currentSongId = currentSongId,
                        playing = playingNow,
                        onSong = { song -> recordRecent(song.toRecentItem()); playSong(song) },
                        onSongMore = { menuSong = it },
                        onArtist = { artist ->
                            recordRecent(RecentItem(type = "artist", key = artist.id.ifBlank { artist.name }, name = artist.name, image = artist.coverUri))
                            navController.navigate(artistRoute(artist.name, artist.id))
                        },
                        onAlbum = { album ->
                            recordRecent(RecentItem(type = "album", key = album.spotifyId.ifBlank { album.name }, name = album.name, singer = album.artists, image = album.coverUri))
                            navController.navigate(albumRoute(album.name, album.artists, album.spotifyId))
                        },
                        onPlaylist = { playlist ->
                            recordRecent(RecentItem(type = "playlist", key = playlist.spotifyId, name = playlist.name, singer = playlist.subtitle, image = playlist.coverUri))
                            navController.navigate(playlistRoute(playlist.spotifyId, playlist.name))
                        },
                        onShow = { show ->
                            recordRecent(RecentItem(type = "show", key = show.id, name = show.name, singer = show.publisher, image = show.coverUri))
                            navController.navigate(showRoute(show.id, show.name))
                        },
                        onProfile = { card ->
                            dismissKeyboard()
                            navController.navigate(profileRoute(card.uri.substringAfterLast(':'), card.title))
                        },
                    )
                }
            }
            ImmersiveTopBar(title, listState)
        }
    }
}

private fun loadRecents(context: Context): List<RecentItem> =
    getRecentItems(context).filter { Features.PODCASTS || it.type != "show" }

/**
 * The queries typed, in the same shared-preferences file the opened items live in (its own key),
 * most recent first and never more than [MAX_QUERIES]. The typing itself does not record one: a
 * query is a search worth keeping once it is submitted or a result is opened from it.
 */
private const val QUERY_STORE = "RecentItems"
private const val QUERY_KEY = "queries"
private const val MAX_QUERIES = 10

private fun queryPrefs(context: Context) = context.getSharedPreferences(QUERY_STORE, Context.MODE_PRIVATE)

private fun loadRecentQueries(context: Context): List<String> {
    val raw = queryPrefs(context).getString(QUERY_KEY, null) ?: return emptyList()
    return runCatching { org.json.JSONArray(raw).let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) } } }
        .getOrDefault(emptyList())
}

private fun saveQueries(context: Context, queries: List<String>) {
    val array = org.json.JSONArray().also { a -> queries.forEach { a.put(it) } }
    queryPrefs(context).edit().putString(QUERY_KEY, array.toString()).apply()
}

/** Adds [query] to the front (one per text, whatever its case) and drops the oldest past ten. */
private fun addRecentQuery(context: Context, query: String): List<String> {
    val text = query.trim()
    if (text.isBlank()) return loadRecentQueries(context)
    val kept = loadRecentQueries(context).filterNot { it.equals(text, ignoreCase = true) }
    val all = (listOf(text) + kept).take(MAX_QUERIES)
    saveQueries(context, all)
    return all
}

private fun removeRecentQuery(context: Context, query: String): List<String> {
    val kept = loadRecentQueries(context).filterNot { it == query }
    saveQueries(context, kept)
    return kept
}

/** Only the typed history on this phone. Never undo an account-wide Clear, or resurrect
 * records after a new search, a separate Clear (null rather than "[]") or a profile switch. */
internal fun removeQueryWithUndo(context: Context, query: String): Pair<List<String>, LocalUndo?> {
    val prefs = queryPrefs(context)
    val before = loadRecentQueries(context)
    if (query !in before) return before to null
    val kept = removeRecentQuery(context, query)
    val after = prefs.getString(QUERY_KEY, null)
    return kept to LocalUndo(
        unchanged = { after != null && prefs.getString(QUERY_KEY, null) == after },
        restore = { saveQueries(context, before) },
    )
}

private fun clearRecentQueries(context: Context): List<String> {
    queryPrefs(context).edit().remove(QUERY_KEY).apply()
    return emptyList()
}

/** Maps a tapped search-result song to a persisted recent item. */
private fun SongsModel.toRecentItem() = RecentItem(
    type = "song",
    key = spotifyTrackId.ifBlank { url },
    name = title,
    singer = singer,
    image = coverUri,
    songId = id,
    songAlbum = album,
    songUrl = url,
    spotifyTrackId = spotifyTrackId,
    explicit = explicit,
    durationMs = durationMs,
)

/** Replays a recent song or opens its album, artist, show or playlist, as the Classic screen does. */
private fun openRecent(item: RecentItem, navController: NavController, vm: SearchViewModel, context: Context) {
    when (item.type) {
        "song" -> {
            val songUrl = item.songUrl.ifBlank {
                SongPlayer.buildSpotifyPlayQuery(item.spotifyTrackId, item.name, item.singer)
            }.let { savedUrl ->
                if (item.spotifyTrackId.isNotBlank() && !savedUrl.startsWith("spotify:track:")) {
                    SongPlayer.buildSpotifyPlayQuery(item.spotifyTrackId, item.name, item.singer)
                } else {
                    savedUrl
                }
            }
            val song = SongsModel(
                item.songId, item.name, item.songAlbum, item.singer,
                item.image, songUrl, item.spotifyTrackId,
                explicit = item.explicit,
                durationMs = item.durationMs,
            )
            vm.startRadioFromSong(song)
            SongPlayer.playSong(song.url, context, songs = listOf(song), alone = true)
            vm.updateSongState(song.coverUri, song.title, song.singer, true, song.id, 0, song.album)
        }
        "artist" -> navController.navigate(artistRoute(item.name, item.key.takeIf { it != item.name }.orEmpty()))
        "album" -> navController.navigate(albumRoute(item.name, item.singer, item.key.takeIf { it != item.name }.orEmpty()))
        "show" -> navController.navigate(showRoute(item.key, item.name))
        "playlist" -> navController.navigate(playlistRoute(item.key, item.name))
    }
}

/** The typed queries: a "Recent searches" heading with "Clear", a row per query, tap to run it again. */
private fun LazyListScope.recentQueries(
    queries: List<String>,
    fluid: Boolean,
    onRun: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    item(key = "queries:header") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.immersive_search_recent_searches),
                style = Immersive.Title,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.chat_content_picker_clear_recent_searches),
                style = Immersive.Subhead.copy(color = Immersive.AccentInk, fontWeight = FontWeight.Medium),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onClear)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
    items(queries, key = { "query:$it" }, contentType = { "query" }) { query ->
        Row(
            modifier = searchPlacement(fluid)
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = { onRun(query) })
                .padding(start = Immersive.Gutter, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = Immersive.TextSecondary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Text(
                text = query,
                style = Immersive.Body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.aligned_curation_first_save_default_row_remove_action_description),
                tint = Immersive.TextSecondary,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onRemove(query) }
                    .padding(7.dp),
            )
        }
    }
}

/** The recent searches: a heading with "Clear", then a row per item opened. */
private fun LazyListScope.recentSearches(
    recents: List<RecentItem>,
    onOpen: (RecentItem) -> Unit,
    onRemove: (RecentItem) -> Unit,
    onClear: () -> Unit,
) {
    item(key = "recent:header") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.immersive_search_recently_opened),
                style = Immersive.Title,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.chat_content_picker_clear_recent_searches),
                style = Immersive.Subhead.copy(color = Immersive.AccentInk, fontWeight = FontWeight.Medium),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onClear)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
    items(recents.size, key = { "recent:${recents[it].type}:${recents[it].key}" }, contentType = { "recent" }) { i ->
        val item = recents[i]
        val subtitle = when (item.type) {
            "song" -> stringResource(R.string.assisted_curation_search_song) + " • ${item.singer}"
            "artist" -> stringResource(R.string.artist_subtitle)
            "album" -> stringResource(R.string.album) + " • ${item.singer}"
            "show" -> stringResource(R.string.album_type_podcast) + (if (item.singer.isNotBlank()) " • ${item.singer}" else "")
            "playlist" -> stringResource(R.string.assisted_curation_search_playlist) + (if (item.singer.isNotBlank()) " • ${item.singer}" else "")
            else -> ""
        }
        ImmersiveListRow(
            title = item.name,
            subtitle = subtitle,
            imageUrl = item.image,
            round = item.type == "artist",
            onClick = { onOpen(item) },
            trailing = {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.aligned_curation_first_save_default_row_remove_action_description),
                    tint = Immersive.TextSecondary,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onRemove(item) }
                        .padding(6.dp),
                )
            },
        )
    }
}

/** The mic button beside the search field: opens the device's voice search for music. */
@Composable
private fun ImmersiveVoiceSearchButton(onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(Immersive.Raised, CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Icon(
            Icons.Outlined.Mic,
            contentDescription = stringResource(R.string.voice_search),
            tint = Immersive.Text,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** A hairline between rows of a section, starting clear of the cover. */
@Composable
private fun RowDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = ImmersiveRowDividerInset)
            .height(0.5.dp)
            .background(Immersive.Separator),
    )
}

// Compose moves existing keyed hits instead of crossfading two interactive lists.
// No per-row coroutine, replay on normal scroll, or delay before an action works.
private val HitEnter = tween<Float>(180)
private val HitExit = tween<Float>(100)
private val HitMove = tween<androidx.compose.ui.unit.IntOffset>(230)

private fun LazyItemScope.searchPlacement(fluid: Boolean): Modifier =
    if (!fluid) Modifier else Modifier.animateItem(
        fadeInSpec = HitEnter, placementSpec = HitMove, fadeOutSpec = HitExit,
    )

/**
 * The results for the typed query: with Top, the top result then a section per kind; with one
 * kind picked, that kind's rows alone. Loading, nothing found and a failure each say what they
 * are (never an empty page).
 */
private fun LazyListScope.searchResults(
    data: SearchResults,
    fluid: Boolean,
    filter: SearchFilter,
    profiles: List<MediaCard>,
    text: String,
    emptyReason: EmptySearchReason,
    onRetry: () -> Unit,
    onClearQuery: () -> Unit,
    currentSongId: () -> Int,
    playing: () -> Boolean,
    onSong: (SongsModel) -> Unit,
    onSongMore: (SongsModel) -> Unit,
    onArtist: (ArtistsModel) -> Unit,
    onAlbum: (AlbumsModel) -> Unit,
    onPlaylist: (LibraryEntry) -> Unit,
    onShow: (PodcastModel) -> Unit,
    onProfile: (MediaCard) -> Unit,
) {
    val top = filter == SearchFilter.Top
    val songs = if (top || filter == SearchFilter.Songs) data.songs else emptyList()
    val artists = if (top || filter == SearchFilter.Artists) data.artists else emptyList()
    val albums = if (top || filter == SearchFilter.Albums) data.albums else emptyList()
    val playlists = if (top || filter == SearchFilter.Playlists) data.playlists else emptyList()
    val podcasts = Features.PODCASTS && (top || filter == SearchFilter.Podcasts)
    val shows = if (podcasts) data.shows else emptyList()
    val episodes = if (podcasts) data.episodes else emptyList()
    val sectioned = top

    if (profiles.isEmpty() &&
        songs.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty() && shows.isEmpty() && episodes.isEmpty()
    ) {
        when (emptyReason) {
            EmptySearchReason.OFFLINE, EmptySearchReason.SAVER -> item(key = "search:blocked", contentType = "message") {
                ImmersiveMessageState(
                    message = stringResource(if (emptyReason == EmptySearchReason.OFFLINE)
                        R.string.offline_mode_summary else R.string.data_saver_blocked),
                    actionLabel = stringResource(R.string.immersive_shell_search_clear),
                    onAction = onClearQuery,
                )
            }
            EmptySearchReason.LOADING -> immersiveSongListSkeleton(keyPrefix = "skeleton:search")
            EmptySearchReason.FAILED -> item(key = "search:failed", contentType = "message") {
                ImmersiveMessageState(
                    message = stringResource(R.string.search_failed),
                    actionLabel = stringResource(R.string.home_retry),
                    onAction = onRetry,
                )
            }
            EmptySearchReason.EMPTY -> item(key = "search:empty", contentType = "message") {
                ImmersiveMessageState(
                    message = stringResource(R.string.immersive_search_nothing_matched, text.trim()),
                    actionLabel = stringResource(R.string.immersive_shell_search_clear),
                    onAction = onClearQuery,
                )
            }
        }
        return
    }

    if (filter == SearchFilter.Profiles) {
        items(profiles.size, key = { "profile:${profiles[it].uri}" }, contentType = { "profile" }) { i ->
            val card = profiles[i]
            ImmersiveListRow(
                modifier = searchPlacement(fluid),
                title = card.title,
                subtitle = stringResource(R.string.recently_played_user_profile),
                imageUrl = card.images.firstOrNull()?.url,
                round = true,
                onClick = { onProfile(card) },
            )
        }
        return
    }

    // The All response carries its best song as a promoted card.
    if (top && songs.isNotEmpty()) {
        val topKey = if (fluid) "search:top-result:${songs.first().id}" else "search:top-result"
        item(key = topKey, contentType = "top-result") {
            TopResultCard(
                modifier = searchPlacement(fluid),
                song = songs.first(),
                onPlay = { onSong(songs.first()) },
                onMore = { onSongMore(songs.first()) },
            )
        }
    }
    fun title(res: Int): @Composable () -> String = { stringResource(res) }
    section("songs", sectioned, fluid, title(R.string.assisted_curation_search_filter_songs), songs.size) { range ->
        val keys = uniqueKeys(songs.map { "song:${it.id}" })
        items(keys.size, key = { keys[range.first + it] }, contentType = { "song" }) { n ->
            val song = songs[range.first + n]
            SongResultRow(song, currentSongId, playing, modifier = searchPlacement(fluid), onClick = { onSong(song) }, onMore = { onSongMore(song) })
            if (n < range.count() - 1) RowDivider(searchPlacement(fluid))
        }
    }
    section("artists", sectioned, fluid, title(R.string.assisted_curation_search_filter_artists), artists.size) { range ->
        val keys = uniqueKeys(artists.map { "artist:${it.id.ifBlank { it.name }}" })
        items(keys.size, key = { keys[range.first + it] }, contentType = { "artist" }) { n ->
            val artist = artists[range.first + n]
            ImmersiveListRow(
                modifier = searchPlacement(fluid),
                title = artist.name,
                subtitle = stringResource(R.string.artist_subtitle),
                imageUrl = artist.coverUri,
                round = true,
                onClick = { onArtist(artist) },
            )
            if (n < range.count() - 1) RowDivider(searchPlacement(fluid))
        }
    }
    section("albums", sectioned, fluid, title(R.string.assisted_curation_search_filter_albums), albums.size) { range ->
        val keys = uniqueKeys(albums.map { "album:${it.spotifyId.ifBlank { it.name }}" })
        items(keys.size, key = { keys[range.first + it] }, contentType = { "album" }) { n ->
            val album = albums[range.first + n]
            ImmersiveListRow(
                modifier = searchPlacement(fluid),
                title = album.name,
                subtitle = stringResource(R.string.album) + " • ${album.artists}",
                imageUrl = album.coverUri,
                round = false,
                onClick = { onAlbum(album) },
            )
            if (n < range.count() - 1) RowDivider(searchPlacement(fluid))
        }
    }
    section("playlists", sectioned, fluid, title(R.string.assisted_curation_search_filter_playlists), playlists.size) { range ->
        val keys = uniqueKeys(playlists.map { "playlist:${it.spotifyId.ifBlank { it.name }}" })
        items(keys.size, key = { keys[range.first + it] }, contentType = { "playlist" }) { n ->
            val playlist = playlists[range.first + n]
            ImmersiveListRow(
                modifier = searchPlacement(fluid),
                title = playlist.name,
                subtitle = stringResource(R.string.assisted_curation_search_playlist) +
                    (if (playlist.subtitle.isNotBlank()) " • ${playlist.subtitle}" else ""),
                imageUrl = playlist.coverUri,
                round = false,
                onClick = { onPlaylist(playlist) },
            )
            if (n < range.count() - 1) RowDivider(searchPlacement(fluid))
        }
    }
    // Podcasts: shows (open their page) then individual episodes (play).
    section("shows", sectioned, fluid, title(R.string.assisted_curation_search_filter_podcasts), shows.size) { range ->
        val keys = uniqueKeys(shows.map { "show:${it.id.ifBlank { it.name }}" })
        items(keys.size, key = { keys[range.first + it] }, contentType = { "show" }) { n ->
            val show = shows[range.first + n]
            ImmersiveListRow(
                modifier = searchPlacement(fluid),
                title = show.name,
                subtitle = stringResource(R.string.album_type_podcast) + (if (show.publisher.isNotBlank()) " • ${show.publisher}" else ""),
                imageUrl = show.coverUri,
                round = false,
                onClick = { onShow(show) },
            )
            if (n < range.count() - 1) RowDivider(searchPlacement(fluid))
        }
    }
    section("episodes", sectioned, fluid, title(R.string.assisted_curation_search_filter_episodes), episodes.size) { range ->
        val keys = uniqueKeys(episodes.map { "episode:${it.id}" })
        items(keys.size, key = { keys[range.first + it] }, contentType = { "episode" }) { n ->
            val ep = episodes[range.first + n]
            SongResultRow(ep, currentSongId, playing, modifier = searchPlacement(fluid), onClick = { onSong(ep) }, onMore = { onSongMore(ep) })
            if (n < range.count() - 1) RowDivider(searchPlacement(fluid))
        }
    }
    // What extensions add for this search (search.provide), under Spotify's results.
    if (filter != SearchFilter.Profiles && text.isNotBlank()) item(key = "search:extensions", contentType = "extensions") {
        com.music.spotui.extensions.ExtensionBlocks(
            app.myspoti.extensions.Hook.SEARCH, app.myspoti.extensions.Surface.SEARCH,
            kotlinx.serialization.json.buildJsonObject { put("query", kotlinx.serialization.json.JsonPrimitive(text.trim())) }.toString(),
            delayMs = 400,
        )
    }
}

/** A section's heading (when the page is sectioned) and its rows; nothing when it has none. */
private fun LazyListScope.section(
    id: String,
    titled: Boolean,
    fluid: Boolean,
    title: @Composable () -> String,
    count: Int,
    rows: LazyListScope.(IntRange) -> Unit,
) {
    if (count == 0) return
    if (titled) item(key = "section:$id", contentType = "section-header") { SectionHeader(title(), modifier = searchPlacement(fluid)) }
    rows(0 until count)
}

/** A song hit: the shared song row, swipe-to-queue as in the Classic list. */
@Composable
private fun SongResultRow(
    song: SongsModel,
    currentSongId: () -> Int,
    playing: () -> Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    // Each row follows the player for itself: a track change or a pause redraws the two rows whose
    // answer flipped, not every result on the page.
    val current by remember(song.id) { derivedStateOf { song.id == currentSongId() } }
    val playingNow by remember(song.id) { derivedStateOf { song.id == currentSongId() && playing() } }
    SwipeToQueue(song, modifier = modifier) {
        ImmersiveSongRow(
            song = song,
            playing = playingNow,
            current = current,
            onClick = onClick,
            onMore = onMore,
            modifier = Modifier.background(Immersive.Page),
            showAlbum = true,
        )
    }
}

/** The best song for the query, promoted: a big cover, the title, and Play / more. */
@Composable
private fun TopResultCard(song: SongsModel, onPlay: () -> Unit, onMore: () -> Unit, modifier: Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Immersive.Gutter)
            .padding(top = 18.dp, bottom = 8.dp),
    ) {
        Text(text = stringResource(R.string.immersive_screens_top_result), style = Immersive.Title)
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.immersiveClickable(onClick = onPlay, onLongClick = onMore),
        ) {
            ImmersiveCover(song.coverUri, Modifier.size(72.dp), Immersive.CoverMedium)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(text = song.title, style = Immersive.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(text = song.singer, style = Immersive.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ImmersiveMoreButton(onClick = onMore, tint = Immersive.Text, iconSize = 24.dp)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ImmersiveButton(
                text = stringResource(R.string.immersive_shell_play),
                onClick = onPlay,
                icon = Icons.Rounded.PlayArrow,
            )
        }
    }
}

internal enum class EmptySearchReason { OFFLINE, SAVER, LOADING, FAILED, EMPTY }

/** Only a completed, unblocked lookup can say that nothing matched. */
internal fun emptySearchReason(offline: Boolean, blocked: Boolean, loading: Boolean, failed: Boolean) = when {
    offline -> EmptySearchReason.OFFLINE
    blocked -> EmptySearchReason.SAVER
    loading -> EmptySearchReason.LOADING
    failed -> EmptySearchReason.FAILED
    else -> EmptySearchReason.EMPTY
}
