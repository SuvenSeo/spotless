/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.Connection
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.Features
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.HomeSubChips
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.preferences.ContentFilters
import com.music.spotui.data.preferences.HiddenSongs
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.RadioTabPref
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.ClearSystemBars
import com.music.spotui.ui.components.pressHint
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveSkeletonSweep
import com.music.spotui.ui.immersive.components.dimmedArt
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.immersiveFeedSkeleton
import com.music.spotui.ui.immersive.components.rememberAway
import com.music.spotui.ui.immersive.components.rememberNeedsConnection
import com.music.spotui.ui.immersive.components.saidAway
import com.music.spotui.ui.immersive.motion.CoverCorners
import com.music.spotui.ui.immersive.motion.rememberTravellingCover
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.rememberTabNavigation
import com.music.spotui.ui.immersive.sheets.ImmersiveGlassSheet
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.TabReselect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

// A purposefully light page without changing Immersive or Material palette globals.
// Native dialogs and all other routes still follow the user's selected Look.
private val Paper = Color.White
private val Ink = Color(0xFF282828)
private val SecondaryInk = Color(0xFF707070)
private val QuietInk = Color(0xFFADADAD)
private val HeroStone = Color(0xFFE6DCD8)
private val HeroShape = RoundedCornerShape(14.dp)
private val StudioGutter = 28.dp
private val TileShape = RoundedCornerShape(14.dp)
private val TileGap = 19.dp

internal data class StudioHomeFeed(
    val feature: HomeItem?,
    val albums: List<HomeItem.Album>,
    val other: List<HomeSection>,
)

/** Home is curated by the current profile. Never invent a release date, album, or destination. */
internal fun studioHomeFeed(sections: List<HomeSection>, music: Boolean): StudioHomeFeed {
    if (!music) return StudioHomeFeed(null, emptyList(), sections)
    val items = sections.flatMap { it.items }
    val playableFeature = items.filter {
        it.contextUri().isNotBlank() && it.imageUrl.isNotBlank() && it.name.isNotBlank() && !it.isLikedTile
    }
    val albumPicks = items.filterIsInstance<HomeItem.Album>()
        .filter { it.id.isNotBlank() && it.name.isNotBlank() }.distinctBy { it.id }
    // Keep three separate album tiles when the feed can support them; a lead playlist has
    // its own exact destination, otherwise an extra album can take the feature.
    val feature = playableFeature.firstOrNull { it is HomeItem.Playlist }
        ?: playableFeature.filterIsInstance<HomeItem.Album>().lastOrNull().takeIf { albumPicks.size > 3 }
        ?: playableFeature.firstOrNull { it is HomeItem.Album }
    val albums = albumPicks.filterNot { it.contextUri() == feature?.contextUri() }.ifEmpty { albumPicks }.let {
        if (it.size < 3 && albumPicks.size >= 3) albumPicks else it
    }.take(16)
    val promoted = (albums.map { it.contextUri() } + feature?.contextUri()).filterNotNull().toSet()
    val other = sections.mapNotNull { section ->
        section.copy(items = section.items.filterNot { it.contextUri() in promoted })
            .takeIf { it.items.isNotEmpty() }
    }
    return StudioHomeFeed(feature, albums, other)
}

internal fun studioSongRows(
    history: List<SongsModel>,
    likes: List<SongsModel>,
    visible: (SongsModel) -> Boolean,
): List<SongsModel> = (history.asSequence() + likes.asSequence())
    .filter { it.spotifyTrackId.isNotBlank() && it.title.isNotBlank() && it.url.isNotBlank() && !it.isEpisode }
    .filter(visible)
    .distinctBy { it.spotifyTrackId }
    .take(8)
    .toList()

@Composable
internal fun StudioHome(
    navController: NavController,
    home: Response<HomeFeedModel>,
    sections: List<HomeSection>,
    facet: String,
    selectFacet: (String) -> Unit,
    retry: () -> Unit,
    frontSession: FrontRowSession?,
) {
    ClearSystemBars(darkIcons = true)
    val tabs = rememberTabNavigation(navController)
    val token by LibraryIndex.ready.collectAsState()
    val owner = LibraryIndex.ownerKey
    val music = (HomeSubChips.parentOf(facet) ?: facet).let { it.isEmpty() || it == "music-chip" }
    val offline = Connection.offline
    val feed = remember(sections, music) { studioHomeFeed(sections, music) }
    // The normal Home cache and history remain the only sources. No speculative song or
    // cover fetching for off-screen rows, no guessed track IDs, no anonymous history.
    val library = if (music) rememberHomeEditionLibrary(HomeLayout.REWIND, frontSession) else null
    val likedRevision = if (music) SongPlayer.likedChanges.collectAsState().value else 0
    val likes = key(token, owner) {
        produceState(emptyList<SongsModel>(), music, likedRevision) {
            val expected = token ?: return@produceState
            if (!music || owner == null || LibraryIndex.session != expected) return@produceState
            val first = withContext(Dispatchers.IO) { Api.LikedCache.tracks?.take(40).orEmpty() }
            if (LibraryIndex.session == expected && LibraryIndex.ownerKey == owner) value = first
        }.value
    }
    // Recap records do not carry an explicit flag. Under the explicit filter, use only
    // authoritative track metadata already retained by the app; unknown is not clean.
    val hideExplicit = ContentFilters.hideExplicit
    val hideAi = ContentFilters.hideAiGuess
    val history = remember(library?.listens, likes, hideExplicit, token, owner) {
        val known = likes.associateBy { it.spotifyTrackId }
        editionPlays(library?.listens.orEmpty(), HomeLayout.REWIND).mapNotNull { listen ->
            val song = listen.toHomeSong() ?: return@mapNotNull null
            known[song.spotifyTrackId] ?: if (hideExplicit) null else song
        }
    }
    val songs = if (owner == null || token != LibraryIndex.session || !music) emptyList() else
        studioSongRows(history, likes) {
            (!hideExplicit || !it.explicit) && (!hideAi || LibraryIndex.track(it.spotifyTrackId)?.guessedAi != true) &&
                !HiddenSongs.isHidden(it.spotifyTrackId)
        }
    val state = key(token, owner, facet) { rememberLazyListState() }
    val reduce = rememberReduceMotion()
    androidx.compose.runtime.LaunchedEffect(state, reduce) {
        TabReselect.home.collectLatest {
            if (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0) {
                if (reduce) state.scrollToItem(0) else state.animateScrollToItem(0)
            }
        }
    }
    val playing = remember {
        derivedStateOf { if (Graph.currentSongState.playingState.value) SongPlayer.nowPlaying.value.contextUri else "" }
    }
    val actions = rememberHomeEditionActions(navController, playing)
    var menu by rememberSaveable { mutableStateOf(false) }
    var profile by rememberSaveable { mutableStateOf(false) }
    var albumList by rememberSaveable { mutableStateOf(false) }
    if (menu) StudioHomeMenu(
        facet = facet, selectFacet = { key ->
            menu = false
            if (key != facet) selectFacet(key)
        },
        onDismiss = { menu = false },
        onTab = { menu = false; tabs.onTabClick(it) },
        onPage = { route -> menu = false; navController.navigate(route) { launchSingleTop = true } },
        onProfile = { menu = false; profile = true },
    )
    if (profile) ImmersiveProfileSheet(
        onOpen = { route -> profile = false; navController.navigate(route) },
        onDismiss = { profile = false },
    )
    if (albumList && feed.albums.isNotEmpty()) StudioAlbumList(
        albums = feed.albums, dismiss = { albumList = false },
        open = { item -> albumList = false; actions.open(item) },
    )
    val session = frontSession?.takeIf {
        music && it.uri.startsWith("spotify:track:") && it.cover.isNotBlank() &&
            !HiddenSongs.isHidden(it.uri.substringAfterLast(':')) && !hideExplicit && !hideAi
    }
    val activeTrack = SongPlayer.nowPlaying.value.uri
    val extraTypeSpace = (LocalDensity.current.fontScale - 1f).coerceIn(0f, 1f) * 28f
    val miniRoom = if (activeTrack.isNotBlank()) (94f + extraTypeSpace).dp else 18.dp
    StudioHomeLayout(
        feed = feed, songs = songs, state = state,
        title = studioFacetTitle(facet),
        status = when {
            offline -> StudioHomeStatus.Offline
            home is Response.Loading -> StudioHomeStatus.Loading
            home is Response.Error -> StudioHomeStatus.Error
            else -> StudioHomeStatus.Ready
        },
        resume = session,
        showMusicRows = music,
        bottomRoom = miniRoom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
        onMenu = { menu = true }, onSearch = { tabs.onTabClick(Routes.Search) },
        onRetry = retry, onOpenAlbumList = { albumList = true },
        onHistory = actions.history, onDownloads = { navController.navigate(Routes.Downloads.route) },
        onResumeOpen = { session?.let { current ->
            if (currentFrontRowSession()?.uri == current.uri) PlayerSheet.show()
        } },
        onOpen = { actions.open(it) }, onSong = actions.song, onSongMenu = actions.songMenu, onAlbumMenu = actions.menu,
        footer = if (home is Response.Success && sections.isNotEmpty()) ({
            com.music.spotui.extensions.ExtensionBlocks(app.myspoti.extensions.Hook.HOME, app.myspoti.extensions.Surface.HOME, "{}")
        }) else null,
    )
}

internal enum class StudioHomeStatus { Loading, Error, Offline, Ready }

/** Production and Robolectric both draw this same layout. The caller supplies current playback,
 * the existing navigation callbacks, and real or test-only data; the layout has no side effects. */
@Composable
internal fun StudioHomeLayout(
    feed: StudioHomeFeed,
    songs: List<SongsModel>,
    state: LazyListState,
    title: String,
    status: StudioHomeStatus,
    resume: FrontRowSession? = null,
    showMusicRows: Boolean = true,
    bottomRoom: Dp = 94.dp,
    onMenu: () -> Unit = {},
    onSearch: () -> Unit = {},
    onRetry: () -> Unit = {},
    onOpenAlbumList: () -> Unit = {},
    onHistory: () -> Unit = {},
    onDownloads: () -> Unit = {},
    onResumeOpen: () -> Unit = {},
    onOpen: (HomeItem) -> Unit = {},
    onSong: (SongsModel) -> Unit = {},
    onSongMenu: (SongsModel) -> Unit = {},
    onAlbumMenu: (HomeItem.Album) -> Unit = {},
    footer: (@Composable () -> Unit)? = null,
) {
    val showLoadSkeleton = status == StudioHomeStatus.Loading && feed.feature == null && resume == null &&
        feed.albums.isEmpty() && feed.other.isEmpty() && songs.isEmpty()
    val showEmpty = status == StudioHomeStatus.Ready && feed.feature == null && resume == null &&
        feed.albums.isEmpty() && feed.other.isEmpty() && songs.isEmpty()
    Column(Modifier.fillMaxSize().immersiveHazeSource().background(Paper)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            .union(WindowInsets(top = 24.dp)))) {
        StudioHomeHeader(title, onMenu, onSearch)
        ImmersiveSkeletonSweep(active = showLoadSkeleton) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize().testTag("studio-home-scroll"),
                contentPadding = PaddingValues(top = 5.dp, bottom = bottomRoom),
            ) {
                if (status == StudioHomeStatus.Offline) item("studio-offline") {
                    StudioHomeMessage(
                        text = stringResource(R.string.immersive_offline_home),
                        action = stringResource(R.string.shortcut_downloads), onAction = onDownloads,
                    )
                }
                val feature = feed.feature
                if (feature != null || resume != null) item("studio-feature") {
                    val art = feature?.imageUrl ?: resume?.cover.orEmpty()
                    val name = feature?.name ?: resume?.title.orEmpty()
                    val open = if (feature != null) { { onOpen(feature) } } else onResumeOpen
                    StudioHero(art, name, open, away = feature != null && rememberAway(feature))
                }
                if (feed.albums.isNotEmpty()) {
                    item("studio-album-shelf") {
                        Column(Modifier.padding(top = if (feature != null || resume != null) 18.dp else 4.dp)) {
                            StudioSectionHeader(stringResource(R.string.studio_home_albums), onOpenAlbumList)
                            StudioShelf(feed.albums, onOpen, onAlbumMenu)
                        }
                    }
                }
                if (showMusicRows && !showLoadSkeleton) {
                    item("studio-songs-heading") {
                        StudioSectionHeader(stringResource(R.string.studio_home_song_list), onHistory)
                    }
                    if (songs.isEmpty() && status == StudioHomeStatus.Ready && !showEmpty) item("studio-empty-songs") {
                        Text(stringResource(R.string.studio_home_no_songs), color = SecondaryInk,
                            style = Immersive.Caption.homeText(), modifier = Modifier.padding(StudioGutter, 10.dp))
                    }
                    items(songs, key = { "studio-track:${it.spotifyTrackId}" }, contentType = { "studio-track" }) { song ->
                        StudioTrackRow(song, { onSong(song) }, { onSongMenu(song) })
                    }
                }
                feed.other.forEachIndexed { i, section ->
                    item("studio-section:$i:${section.title}", contentType = "studio-section") {
                        Column(Modifier.padding(top = 10.dp)) {
                            StudioSectionHeader(section.title.ifBlank { stringResource(R.string.spotless_home_shortcuts) })
                            StudioShelf(section.items, onOpen, onAlbumMenu)
                        }
                    }
                }
                when {
                    showLoadSkeleton -> immersiveFeedSkeleton(firstIsHero = true)
                    status == StudioHomeStatus.Error -> item("studio-error") {
                        StudioHomeMessage(stringResource(R.string.home_error), stringResource(R.string.home_retry), onRetry)
                    }
                    showEmpty -> item("studio-empty") { StudioHomeMessage(stringResource(R.string.home_empty)) }
                }
                if (footer != null) item("studio-extensions") { footer() }
            }
        }
    }
}

@Composable
private fun StudioHomeHeader(title: String, openMenu: () -> Unit, search: () -> Unit) {
    val menuHint = stringResource(R.string.studio_home_navigation)
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = StudioGutter, end = 22.dp, top = 25.dp, bottom = 8.dp)
            .heightIn(min = 70.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                .testTag("studio-home-navigation")
                .semantics { contentDescription = "$title, $menuHint" }
                .immersiveClickable(onClick = openMenu, role = Role.Button),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                title, color = Ink, fontSize = 31.sp, lineHeight = 36.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = Immersive.Title.homeDisplay(), modifier = Modifier.semantics { heading() },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(start = 2.dp, top = 2.dp)) {
                Spacer(Modifier.size(17.dp, 6.dp).background(Ink, CircleShape))
                Spacer(Modifier.size(6.dp).background(QuietInk, CircleShape))
            }
        }
        Box(
            Modifier.size(48.dp).testTag("studio-home-search")
                .immersiveClickable(onClick = search, role = Role.Button),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(36.dp).background(Ink, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Search, stringResource(R.string.navigationbar_musicappitems_search_title),
                    tint = Color.White, modifier = Modifier.size(23.dp))
            }
        }
    }
}

@Composable
private fun StudioHero(art: String, title: String, click: () -> Unit, away: Boolean) {
    val travel = rememberTravellingCover(art, CoverCorners(11.dp))
    val context = LocalContext.current
    val allowPalette = !DataSaver.active && !Connection.offline
    val ground by key(art) {
        produceState(cachedEditorialArtwork(art, true)?.ground ?: HeroStone, allowPalette) {
            if (art.isNotBlank() && cachedEditorialArtwork(art, true) == null && allowPalette) {
                loadEditorialArtwork(context, art, light = true)?.let { value = it.ground }
            }
        }
    }
    // One artwork read, one cached palette, no full-screen blur/repaint trip. The artwork keeps
    // its original aspect and colors. The wide background is built from that art's palette.
    Box(
        Modifier.fillMaxWidth().padding(horizontal = StudioGutter).aspectRatio(2.39f)
            .shadow(8.dp, HeroShape, ambientColor = ground, spotColor = ground)
            .clip(HeroShape).testTag("studio-home-hero").saidAway(away)
            .immersiveClickable(onClick = travel?.opening(click) ?: click, role = Role.Button)
            .semantics { contentDescription = title }
            .drawWithCache {
                val atmosphere = Brush.horizontalGradient(listOf(lerp(HeroStone, ground, .35f),
                    lerp(Paper, ground, .39f), lerp(HeroStone, ground, .76f)))
                val ring = lerp(ground, Ink, .21f)
                onDrawBehind {
                    drawRect(atmosphere)
                    drawCircle(ring, radius = size.height * .37f,
                        center = Offset(size.width * .60f, size.height * .43f), alpha = .75f)
                    drawCircle(Paper, radius = size.height * .23f,
                        center = Offset(size.width * .72f, size.height * .62f), alpha = .38f)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        ImmersiveCover(art, Modifier.fillMaxHeight(.78f).aspectRatio(1f, matchHeightConstraintsFirst = true)
            .dimmedArt(away).then(travel?.artworkModifier() ?: Modifier).shadow(11.dp, RoundedCornerShape(11.dp)),
            shape = RoundedCornerShape(11.dp), border = false)
    }
}

@Composable
private fun StudioSectionHeader(title: String, seeAll: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = StudioGutter, end = 24.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = Ink, style = Immersive.Title.homeDisplay().copy(fontSize = 22.sp, lineHeight = 26.sp))
        if (seeAll != null) {
            val label = stringResource(R.string.studio_home_see_all_section, title)
            Row(Modifier.heightIn(min = 48.dp).padding(end = 4.dp).semantics { contentDescription = label }
                .immersiveClickable(onClick = seeAll, role = Role.Button).padding(start = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.immersive_shell_see_all), color = SecondaryInk,
                    style = Immersive.Caption.homeText().copy(fontSize = 13.sp))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = SecondaryInk, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
private fun StudioShelf(
    shelf: List<HomeItem>, open: (HomeItem) -> Unit, albumMenu: (HomeItem.Album) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compactType = LocalDensity.current.fontScale <= 1.25f
        val available = maxWidth - StudioGutter * 2
        val tile = if (compactType) ((available - TileGap * 2) / 3f).coerceAtMost(138.dp)
            else ((available - TileGap) / 2f).coerceAtMost(180.dp)
        val keys = remember(shelf) { homeItemKeys(shelf) }
        LazyRow(
            contentPadding = PaddingValues(start = StudioGutter, end = StudioGutter, top = 1.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(TileGap),
        ) {
            items(shelf.size, key = { keys[it] }, contentType = { shelf[it].cardKind() }) { i ->
                val item = shelf[i]
                val subtitle = (item as? HomeItem.Album)?.artists?.ifBlank { item.subtitle } ?: item.cardSubtitle()
                val longClick = if (item is HomeItem.Album) { { albumMenu(item) } } else null
                val away = rememberAway(item)
                val travel = rememberTravellingCover(item.imageUrl,
                    if (item is HomeItem.Artist) CoverCorners.Circle else CoverCorners(14.dp))
                val click = { open(item) }
                Column(
                    Modifier.width(tile)
                        .pressHint(remember(item) { { if (!DataSaver.active) prefetchHomeItem(item) } })
                        .saidAway(away)
                        .immersiveClickable(onClick = travel?.opening(click) ?: click, onLongClick = longClick, role = Role.Button),
                ) {
                    val shape = if (item is HomeItem.Artist) CircleShape else TileShape
                    ImmersiveCover(item.imageUrl,
                        Modifier.size(tile).dimmedArt(away).then(travel?.artworkModifier() ?: Modifier)
                            .shadow(5.dp, shape, ambientColor = Ink.copy(alpha = .32f)),
                        shape = shape, border = false)
                    Spacer(Modifier.height(9.dp))
                    StudioSongText(item.name, subtitle, compactType)
                }
            }
        }
    }
}

@Composable
private fun StudioSongText(title: String, subtitle: String, oneLine: Boolean) {
    Text(title, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp,
        style = Immersive.Body.homeText(), maxLines = if (oneLine) 1 else 2, overflow = TextOverflow.Ellipsis)
    if (subtitle.isNotBlank()) Text(subtitle, color = SecondaryInk, fontSize = 13.sp, lineHeight = 17.sp,
        style = Immersive.Body.homeText(), maxLines = if (oneLine) 1 else 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun StudioTrackRow(song: SongsModel, play: () -> Unit, menu: () -> Unit) {
    val away = rememberNeedsConnection(song)
    Row(
        Modifier.fillMaxWidth().padding(start = StudioGutter, end = 24.dp).heightIn(min = 69.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 58.dp).saidAway(away)
                .immersiveClickable(onClick = play, onLongClick = menu, enabled = song.playable, role = Role.Button)
                .padding(top = 4.dp, end = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ImmersiveCover(song.coverUri, Modifier.size(50.dp).dimmedArt(away).shadow(5.dp, TileShape),
                shape = TileShape, border = false)
            Column(Modifier.weight(1f)) {
                StudioSongText(song.title, song.singer, LocalDensity.current.fontScale <= 1.25f)
            }
        }
        Box(Modifier.size(48.dp).immersiveClickable(onClick = menu, role = Role.Button),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.collection_more_options, song.title),
                tint = SecondaryInk, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun StudioHomeMessage(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = StudioGutter, vertical = 14.dp)) {
        Text(text, color = SecondaryInk, style = Immersive.Body.homeText())
        if (action != null) Box(Modifier.heightIn(min = 48.dp).immersiveClickable(onClick = onAction),
            contentAlignment = Alignment.CenterStart) {
            Text(action, color = Ink, style = Immersive.BodyStrong.homeText())
        }
    }
}

@Composable
private fun studioFacets(): List<Pair<String, String>> = buildList {
    add("" to stringResource(R.string.filter_chip_all_label))
    add("music-chip" to stringResource(R.string.recents_content_filter_music))
    if (Features.PODCASTS && !ContentFilters.hidePodcasts) {
        add("podcasts-chip" to stringResource(R.string.ad_category_title_podcasts))
        add("audiobooks-chip" to stringResource(R.string.audiobooks_title))
    }
}

@Composable
private fun studioFacetTitle(facet: String): String {
    val parent = HomeSubChips.parentOf(facet) ?: facet
    val title = if (facet.isEmpty() || facet == "music-chip") null
        else HomeSubChips.byParent[parent]?.firstOrNull { it.first == facet }?.second
            ?: studioFacets().firstOrNull { it.first == parent }?.second
    return title ?: stringResource(R.string.recents_content_filter_music)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudioHomeMenu(
    facet: String, selectFacet: (String) -> Unit, onDismiss: () -> Unit,
    onTab: (Routes) -> Unit, onPage: (String) -> Unit, onProfile: () -> Unit,
) {
    val options = studioFacets()
    val children = HomeSubChips.byParent[HomeSubChips.parentOf(facet) ?: facet].orEmpty()
    ImmersiveGlassSheet(onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().testTag("studio-navigation-sheet"), contentPadding = PaddingValues(16.dp)) {
            item {
                Text(stringResource(R.string.studio_home_navigation), style = Immersive.Title,
                    modifier = Modifier.padding(12.dp).semantics { heading() })
            }
            val tabs = listOf(Routes.Home, Routes.Search, Routes.Library) +
                if (RadioTabPref.on) listOf(Routes.Radio) else emptyList()
            items(tabs, key = { it.route }) { route -> StudioMenuRow(stringResource(route.labelRes)) { onTab(route) } }
            item { StudioMenuRow(stringResource(R.string.settings_title)) { onPage(Routes.Settings.route) } }
            item { StudioMenuRow(stringResource(R.string.recently_played_user_profile), click = onProfile) }
            item { StudioMenuRow(stringResource(R.string.friends_tab)) { onPage(Routes.Friends.route) } }
            item { StudioMenuRow(stringResource(R.string.whats_new_title)) { onPage(Routes.Messages.route) } }
            item { StudioMenuRow(stringResource(R.string.shortcut_downloads)) { onPage(Routes.Downloads.route) } }
            item { StudioMenuRow(stringResource(R.string.collection_liked_songs_title)) { onPage(Routes.Liked.route) } }
            item { StudioMenuRow(stringResource(R.string.browse_new_releases)) { onPage(Routes.NewReleases.route) } }
            item {
                Text(stringResource(R.string.studio_home_browse), style = Immersive.Title,
                    modifier = Modifier.padding(12.dp).semantics { heading() })
            }
            items(options + children, key = { "studio-facet:${it.first}" }) { (key, label) ->
                StudioMenuRow(label, facet == key) { selectFacet(key) }
            }
        }
    }
}

@Composable
private fun StudioMenuRow(label: String, active: Boolean = false, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { if (active) selected = true }
        .immersiveClickable(onClick = click, role = Role.Button).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), style = if (active) Immersive.BodyStrong else Immersive.Body)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Immersive.TextSecondary, modifier = Modifier.size(18.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioAlbumList(albums: List<HomeItem.Album>, dismiss: () -> Unit, open: (HomeItem.Album) -> Unit) {
    ImmersiveGlassSheet(dismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().testTag("studio-album-sheet"), contentPadding = PaddingValues(16.dp)) {
            item {
                Text(stringResource(R.string.studio_home_albums), style = Immersive.Title,
                    modifier = Modifier.padding(12.dp).semantics { heading() })
            }
            items(albums, key = { it.id }) { album -> StudioMenuRow(album.name) { open(album) } }
        }
    }
}
