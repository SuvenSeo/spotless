/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/screens/HomeScreen.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.studioHomeActive
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import com.music.spotui.ui.immersive.components.immersiveHeroCardWidth
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.ImmersiveShelf
import com.music.spotui.ui.immersive.components.ImmersiveShelfRow
import com.music.spotui.ui.immersive.components.ImmersiveLargeAlbumCard
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.data.preferences.HideHomeBarPref
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeHeader
import com.music.spotui.data.preferences.HomeHeaderPref
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.entity.withLikedFirst
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import com.music.spotui.ui.components.arrivingRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Features
import com.music.spotui.data.api.ProfileCache
import com.music.spotui.data.api.Response
import com.music.spotui.data.api.Api
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.withoutDj
import com.music.spotui.data.home.HomeArrangement
import com.music.spotui.data.home.HomeArrangementPref
import com.music.spotui.data.home.HomeShelfRef
import com.music.spotui.data.preferences.getRecentItems
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.pressHint
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.ImmersiveShelfCard
import com.music.spotui.ui.immersive.components.ImmersiveSkeletonSweep
import com.music.spotui.ui.immersive.components.dimmedArt
import com.music.spotui.ui.immersive.components.saidAway
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.rememberAway
import com.music.spotui.ui.immersive.components.immersiveFeedSkeleton
import com.music.spotui.ui.immersive.motion.rememberImmersiveHomeAlbumCover
import com.music.spotui.ui.immersive.shell.ImmersiveFloatingHeader
import com.music.spotui.ui.immersive.shell.LocalImmersiveFrostPage
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.ImmersiveHeaderContentHeight
import com.music.spotui.ui.immersive.shell.rememberImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.immersive.shell.immersiveBrowsingChromeSurface
import com.music.spotui.ui.immersive.shell.immersiveAlbumShelfSurface
import com.music.spotui.ui.immersive.shell.immersiveCardSurface
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.layerBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.LayerBackdrop
import com.music.spotui.ui.immersive.shell.LocalBarControlSize
import com.music.spotui.ui.immersive.shell.barControlSquare
import com.music.spotui.ui.immersive.shell.barControlWidth
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import com.music.spotui.ui.immersive.shell.immersiveHeaderContentPadding
import com.music.spotui.ui.immersive.shell.rememberTopBarCollapse
import com.music.spotui.ui.navigation.ArrangeHomeRoute
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.TabReselect
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.navigation.playlistRoute
import com.music.spotui.ui.navigation.showRoute
import com.music.spotui.ui.screens.ContextViewModel
import com.music.spotui.ui.viewmodel.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * All Immersive Home layouts use the same feed, account, facets and playback state.
 */
@Composable
fun ImmersiveHomeScreen(navController: NavController) {
    val homeViewModel: HomeViewModel = viewModel()
    val home by homeViewModel.home.collectAsState()
    val facet = homeViewModel.facet.value
    val context = LocalContext.current
    LaunchedEffect(Unit) { ProfileCache.ensure(context) }
    // The inbox's unread count, for the bell in the header (see MessageStore.init).
    LaunchedEffect(Unit) { com.music.spotui.data.local.MessageStore.init(context) }
    val frontRow = frontRowForFacet(
        studioHomeActive() || Spotless13LookPref.homeLayout(HomeLayoutPref.current) != HomeLayout.PREVIOUS,
        facet,
    )
    var recentsRefresh by remember { mutableStateOf(0) }
    // An old feed is read again when Home shows again (see HomeViewModel.refreshIfStale).
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        homeViewModel.refreshIfStale()
        if (frontRow) recentsRefresh++
    }
    val account by com.music.spotui.data.index.LibraryIndex.ready.collectAsState()
    val candidate by remember(frontRow, account) {
        derivedStateOf(structuralEqualityPolicy()) {
            if (frontRow) currentFrontRowSession(includePending = true) else null
        }
    }
    var confirmed by remember(frontRow, account) { mutableStateOf<FrontRowSession?>(null) }
    val frontSession = if (candidate?.pending == true) displayedFrontSession(confirmed, candidate) else candidate
    androidx.compose.runtime.SideEffect {
        if (frontSession?.pending != true) confirmed = frontSession?.takeIf { account != null }
    }
    val recents by produceState(emptyList<HomeItem>(), context, frontRow, recentsRefresh) {
        // Do not read preferences or populate a collection when the feature is off.
        value = if (frontRow) withContext(Dispatchers.IO) { frontRowRecentItems(getRecentItems(context), Features.PODCASTS) }
            else emptyList()
    }
    ImmersiveHomeContent(navController, home, facet, frontSession, if (frontRow) recents else emptyList(),
        homeViewModel::selectFacet, homeViewModel::retry,
        refreshing = homeViewModel.refreshing.value,
        refresh = { homeViewModel.refresh(); if (frontRow) recentsRefresh++ })
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ImmersiveHomeContent(
    navController: NavController,
    home: Response<HomeFeedModel>,
    facet: String,
    frontSession: FrontRowSession?,
    frontRecents: List<HomeItem>,
    selectFacet: (String) -> Unit,
    retry: () -> Unit,
    editionLibrary: HomeEditionLibrary? = null,
    refreshing: Boolean = false,
    /** Reads Home again behind the feed shown; null where there is nothing to read (a preview). */
    refresh: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val feed = (home as? Response.Success)?.data
    // All Home renderers share the live feed, account, filters, retry and navigation.
    val hideDj = com.music.spotui.data.preferences.HideDjPref.hidden
    val arrangement = HomeArrangementPref.current
    // The person's own order first (see HomeArrangement), so every layout draws from the shelves they kept.
    val sections = remember(feed, hideDj, arrangement) {
        val visible = feed?.let { visibleSections(it) }.orEmpty()
        arrangement.arranged(if (hideDj) visible.withoutDj() else visible)
    }
    if (studioHomeActive()) {
        StudioHome(navController, home, sections, facet, selectFacet, retry, frontSession)
        return
    }
    val layout = Spotless13LookPref.homeLayout(HomeLayoutPref.current)
    val previous = layout == HomeLayout.PREVIOUS
    // The stock v13.0.1 Home used the fixed greeting header and no experimental
    // Front Row or Home Glass. Keep modern preferences saved for the modern layouts.
    val topBar = if (previous) HomeHeader.CURRENT else HomeHeaderPref.current
    // Home's artwork runs under glass controls when Transparency is Glass (Settings > Display).
    val homeGlass = !previous && com.music.spotui.data.preferences.TransparencyPref.current == com.music.spotui.data.preferences.Transparency.GLASS
    // Re-tapping the Home tab while on Home scrolls back to the top, as in the Classic screen.
    val listState = androidx.compose.runtime.key(layout) { rememberLazyListState() }
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val scrollScope = rememberCoroutineScope()
    val speedThreshold = with(LocalDensity.current) { 550.dp.toPx() }
    val hideBar = !previous && HideHomeBarPref.on && !reduce
    // LazyListState restores its viewport when returning from an album or another tab.
    // Restore the matching header with it, not a fresh visible bar over the scrolled feed.
    val barScroll = if (!hideBar) null else androidx.compose.runtime.key(layout, topBar) {
        val saver = remember(scrollScope, speedThreshold) {
            Saver<HomeBarScroll, Boolean>(
                save = { it.restoreHidden() },
                restore = { hidden -> HomeBarScroll(scrollScope, speedThreshold, initiallyHidden = hidden) },
            )
        }
        rememberSaveable(listState, speedThreshold, saver = saver) {
            HomeBarScroll(scrollScope, speedThreshold)
        }
    }
    DisposableEffect(barScroll) {
        onDispose { barScroll?.cancel() }
    }
    LaunchedEffect(listState, barScroll) {
        if (barScroll != null) snapshotFlow { listState.isScrollInProgress to listState.canScrollBackward }.collect { (moving, canGoBack) ->
            if (!moving) {
                // A restored LazyListState does not know canScrollBackward until first measure.
                if (!canGoBack && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0)
                    barScroll.showAtTop() else barScroll.finishDrag()
            }
        }
    }
    LaunchedEffect(listState, reduce, barScroll) {
        // A drag can cancel the list's scroll job. Give each tap its own child so
        // cancelling one return-to-top never kills the subscription for future taps.
        TabReselect.home.collectLatest {
            barScroll?.showAtTop()
            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                if (reduce) listState.scrollToItem(0) else listState.animateScrollToItem(0)
            }
        }
    }

    // Another filter is another page: it opens at its top, not wherever the last one was left.
    var shownFacet by rememberSaveable { mutableStateOf(facet) }
    LaunchedEffect(facet) {
        if (facet == shownFacet) return@LaunchedEffect
        shownFacet = facet
        barScroll?.showAtTop()
        listState.scrollToItem(0)
    }

    val title = if (previous) feed?.greeting?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.navigationbar_musicappitems_home_title)
    else stringResource(R.string.app_name)
    var showProfile by remember { mutableStateOf(false) }
    if (showProfile) {
        ImmersiveProfileSheet(
            onOpen = { route -> showProfile = false; navController.navigate(route) },
            onDismiss = { showProfile = false },
        )
    }

    // Share the current context, then let each card observe only its own Boolean.
    val playingContext = remember {
        derivedStateOf(structuralEqualityPolicy()) {
            if (Graph.currentSongState.playingState.value) SongPlayer.nowPlaying.value.contextUri else ""
        }
    }

    // Only the untitled section the web home starts with is a shortcut grid; a titled lead
    // section is a carousel like any other.
    val gridSection = sections.firstOrNull()?.takeIf { it.uri == HomeArrangement.SHORTCUT_BLOCK }
    val carousels = if (gridSection != null) sections.drop(1) else sections
    // Liked Songs leads the shortcuts when Spotify's grid does not carry it.
    val likedName = stringResource(R.string.collection_liked_songs_title)
    val facetParent = com.music.spotui.data.entity.HomeSubChips.parentOf(facet) ?: facet
    // Names are display copy, not fetch identity. A refreshed shortcut may have the same name
    // and a different target, or the same target with a new title.
    val renderedShortcuts = remember(gridSection, feed != null, likedName, facetParent, layout) {
        // A successful feed can start directly with a titled carousel. Keep Liked Songs
        // reachable there too, without inventing a ready feed while Home is loading.
        if (layout == HomeLayout.RECORD_DESK && layout.appliesTo(facetParent) && feed != null) {
            val tiles = gridSection?.items.orEmpty().distinctBy { it.contextUri().ifEmpty { it.name + it.imageUrl } }
            val liked = homeShortcuts(tiles, likedName, facetParent).first()
            listOf(liked) + tiles.filterNot { it.isLikedTile }.take(6)
        } else if (!previous && feed != null) homeShortcuts(gridSection?.items.orEmpty(), likedName, facetParent)
        else gridSection?.items?.withLikedFirst(likedName)
    }
    val edition = rememberHomeEdition(layout, facetParent, navController, renderedShortcuts.orEmpty(),
        carousels, frontSession, playingContext, editionLibrary)
    val lostFavourites = if (facetParent.isEmpty() || facetParent == "music-chip") rememberLostFavourites() else emptyList()
    val lostTitle = stringResource(R.string.history_lost_title)
    val stageCover = if (edition != null) edition.light.value
        else frontSession?.cover?.takeIf { homeGlass && it.isNotBlank() }
    val artReady = remember(stageCover, layout) { mutableStateOf(edition != null) }
    // The full-bleed Aperture already records the real printed cover in its pager.
    // Do not prepare a second, cache-only background that the layout will never use.
    val stageFrost = rememberFrontRowFrost(stageCover?.takeIf { artReady.value && edition?.plan?.fullBleed != true })
    val highlights = remember(carousels, previous, edition?.plan, arrangement) {
        when {
            edition != null -> HomeHighlights(emptyList(), emptyList(),
                if (layout == HomeLayout.PRISM) edition.plan.remaining.drop(1) else edition.plan.remaining)
            previous -> HomeHighlights(emptyList(), emptyList(), carousels)
            else -> homeHighlights(carousels, HighlightRule(
                front = arrangement.front, albums = arrangement.albums,
                placed = arrangement.placed(carousels.map { HomeShelfRef(it.uri, it.title) }),
                showFront = !arrangement.isHidden(FRONT_ROW_HERO_KEY), showAlbums = !arrangement.isHidden(HOME_ALBUMS_KEY),
            ))
        }
    }
    // The living mixes kept on Home (see LivingMixes): music, so not on the podcast and book filters.
    val mixes = if (facetParent.isEmpty() || facetParent == "music-chip") rememberHomeMixes() else emptyList()
    val shortcutTargets = remember(renderedShortcuts) { homePrefetchTargets(renderedShortcuts.orEmpty()) }
    val prefetchAllowed = if (previous) !DataSaver.active else !frontRowForFacet(true, facet) || !DataSaver.active
    LaunchedEffect(shortcutTargets, prefetchAllowed) {
        if (prefetchAllowed && shortcutTargets.isNotEmpty()) ContextViewModel.prefetchSoon(shortcutTargets)
    }

    val usableRows = remember(previous, frontSession != null, frontRecents.isNotEmpty(), renderedShortcuts, highlights, edition != null, mixes) {
        buildSet {
            if (edition != null) add(EDITION_KEY)
            if (!previous && (frontSession != null || highlights.front.isNotEmpty())) add(FRONT_ROW_HERO_KEY)
            if (!previous && frontRecents.isNotEmpty()) add(FRONT_ROW_RECENTS_KEY)
            if (!renderedShortcuts.isNullOrEmpty()) add("home:shortcuts")
            if (highlights.albums.isNotEmpty()) add("home:albums")
            highlights.remaining.forEach { section ->
                if (section.items.isNotEmpty()) add("home:section:${section.uri}")
            }
            mixes.forEach { add(it.mix.shelfKey) }
        }
    }
    // Once Home is arranged, a shelf seen for the first time gets a place at the foot and keeps it.
    LaunchedEffect(arrangement.active, highlights) {
        if (arrangement.active) HomeShelfBoard.shelves.collect { board ->
            HomeArrangementPref.set(context, HomeArrangementPref.current.learn(
                board.map { it.ref }, front = highlights.frontKey, albums = highlights.albumsKey))
        }
    }
    val shortcutsTitle = stringResource(R.string.spotless_home_shortcuts)
    val frontTitle = stringResource(R.string.spotless_home_front_row)
    val albumsTitle = stringResource(R.string.spotless_home_albums)
    val recentsTitle = stringResource(R.string.immersive_search_recently_opened)
    val untitledShelf = stringResource(R.string.home_arrange_untitled)
    ReportUsableImmersiveHome(context, listState, usableRows)

    // The header's own collapse, shared by its glass and the facets bar's so the two fade in together.
    val collapse = rememberTopBarCollapse(listState, 24.dp)
    val facetLabels = mapOf(
        "" to stringResource(R.string.filter_chip_all_label),
        "music-chip" to stringResource(R.string.recents_content_filter_music),
        "podcasts-chip" to stringResource(R.string.ad_category_title_podcasts),
        "audiobooks-chip" to stringResource(R.string.audiobooks_title),
    )
    val density = LocalDensity.current
    // Measured in Home's own window, after safe insets and large-type wrapping. Do not
    // key this on the scroll fraction: moving the glass must never remeasure the pager.
    var apertureHeader by remember(density, topBar, layout) { mutableStateOf<Dp?>(null) }
    var facetsHeight by remember(density, previous) { mutableStateOf(if (previous) homeFacetsHeight(false) else 54.dp) }
    var topBarHeight by remember(density, topBar) { mutableStateOf(estimatedHomeBarHeight(topBar)) }
    // What the cards' glass refracts (see HomeCardGlass): one recording for the whole page, drawn
    // in the place and the light of the page's own wash below, and never moving, so scrolling the
    // feed does not redraw a card's blur.
    val usesRecording = LocalImmersiveBackdrop.current != null || LocalImmersiveFrostPage.current != null
    val atmosphere = if (usesRecording) rememberImmersiveBackdrop() else null
    val accent = if (previous) Immersive.Accent else HomeAccent
    val wash = remember(accent, Immersive.Page) { homeWash(accent) }
    // A theme change re-records the wash rather than keeping old ink behind shelf glass.
    if (atmosphere != null) LaunchedEffect(wash, atmosphere) { atmosphere.moves++ }

    Box(Modifier.fillMaxSize().background(Immersive.Page)) {
        if (!homeGlass && edition == null) FrontRowAtmosphere(stageFrost, Modifier.fillMaxWidth().height(545.dp).align(Alignment.TopCenter))
        // The cards' recording, behind the feed: it draws the page's own wash, which the page
        // draws again below, so nothing extra shows; it is there to be sampled, and not blitted
        // back over the page that already draws it (one full-screen pass per frame, saved).
        if (atmosphere != null) Box(Modifier.fillMaxSize()
            .layerBackdrop(atmosphere, drawToScreen = false, staticSource = true)
            .drawBehind { drawHomeWash(wash) })
        // Keep artwork and feed in the same shared recording, with the pinned controls outside it.
        // When Home Glass is off the list still records itself just as before.
        val offline = com.music.spotui.data.Connection.offline
        val hasDownloads by remember { derivedStateOf { com.music.spotui.data.offline.OfflineStore.tracks.isNotEmpty() } }
        Box(Modifier.fillMaxSize().then(if (homeGlass) Modifier.immersiveHazeSource() else Modifier)) {
            if (edition != null) HomeEditionLight(edition, stageFrost, Modifier.fillMaxWidth().height(545.dp))
            else if (homeGlass) FrontRowAtmosphere(stageFrost, Modifier.fillMaxWidth().height(545.dp))
            val header = if (topBar == HomeHeader.CURRENT) immersiveHeaderContentPadding() + facetsHeight + HomeFacetsBarGap
                else immersiveHeaderContentPadding() - ImmersiveHeaderContentHeight + topBarHeight
            val bleed = edition?.plan?.fullBleed == true && !(offline && hasDownloads)
            val artworkTop = if (bleed) apertureHeader?.plus(8.dp) ?: header else 0.dp
            // One sweep for every placeholder the feed draws while it loads (see ImmersiveSkeletonSweep).
            HomeRefresh(refreshing, refresh, header) { ImmersiveSkeletonSweep(active = home is Response.Loading) {
                // The retro feed keeps its original fixed composition. Do not translate the entire
                // glass-recorded list at the same time that the first legacy row dissolves in.
                val feedArrival = if (previous) Modifier else com.music.spotui.ui.immersive.components.fluidFeedArrival(
                    loading = home is Response.Loading && !offline && frontSession == null && frontRecents.isEmpty(),
                    ready = edition == null && !feed?.sections.isNullOrEmpty(),
                )
                LazyColumn(
                    state = listState,
                    // The greeting is the floating header's own title and the facets have a bar of their
                    // own, so the feed starts clear of both.
                    contentPadding = PaddingValues(
                        top = if (bleed) 0.dp else header,
                        bottom = Immersive.BottomChrome,
                    ),
                    // The wash is drawn after immersiveHazeSource, i.e. inside the recorded page, so the
                    // bars' glass refracts the same light the cards' glass does.
                    modifier = Modifier.fillMaxSize().then(if (homeGlass) Modifier else Modifier.immersiveHazeSource())
                        .drawBehind { if (edition == null && stageFrost == null) drawHomeWash(wash) }
                        .immersiveChromeScroll().then(feedArrival)
                        .then(if (barScroll != null) Modifier.nestedScroll(barScroll) else Modifier)
                        .then(if (usableRows.isNotEmpty()) {
                            val tag = if (usableRows.any { it == "home:shortcuts" || it == "home:albums" || it.startsWith("home:section:") })
                                "sonnet_home_scroll" else "sonnet_home_usable"
                            Modifier.semantics { testTagsAsResourceId = true }.testTag(tag)
                        } else Modifier),
                ) { arrangedHome(arrangement) {
                    // Offline: what plays from the phone comes first, the feed (if any was kept) after it.
                    if (offline && hasDownloads) {
                        item(key = "home:downloads", contentType = "home:downloads") {
                            Box(arrivingRow()) {
                                HomeCardGlass(atmosphere) { OfflineDownloadsShelf(navController) }
                            }
                        }
                    }
                    if (edition != null) {
                        homeEditionRows(edition, navController, artworkTop)
                    } else if (!renderedShortcuts.isNullOrEmpty()) {
                        homeShelf("home:shortcuts", shortcutsTitle, previewCovers(renderedShortcuts)) {
                            if (!previous) HomeShortcutRail(navController, renderedShortcuts, playingContext)
                            else Box(arrivingRow().testTag("home-v13-shortcuts")) {
                                HomeCardGlass(atmosphere) { ShortcutGrid(navController, renderedShortcuts, playingContext) }
                            }
                        }
                    }
                    if (edition == null && !previous && (frontSession != null || highlights.front.isNotEmpty())) {
                        homeShelf(FRONT_ROW_HERO_KEY, frontTitle,
                            (listOfNotNull(frontSession?.cover) + previewCovers(highlights.front)).filter { it.isNotBlank() }.distinct().take(3)) {
                            val session = frontSession
                            val open = { if (session != null && currentFrontRowSession()?.uri == session.uri) PlayerSheet.show() }
                            val toggle = { if (session != null) toggleFrontRowSession(session) }
                            HomeFrontRow(
                                navController, highlights.front, session, open, toggle,
                                onSessionArtworkReady = { artReady.value = true },
                                playingContext = playingContext,
                            )
                        }
                    }
                    if (highlights.albums.isNotEmpty()) {
                        homeShelf(HOME_ALBUMS_KEY, albumsTitle, previewCovers(highlights.albums), contentType = "home:section") {
                            ShelfSection(
                                navController,
                                HomeSection(stringResource(R.string.spotless_home_albums), highlights.albums),
                                playingContext, compact = true,
                            )
                        }
                    }
                    if (!previous && frontRecents.isNotEmpty()) {
                        homeShelf(FRONT_ROW_RECENTS_KEY, recentsTitle, previewCovers(frontRecents)) {
                            FrontRowRecents(navController, frontRecents) { onHomeItemClick(navController, it) }
                        }
                    }
                    mixes.forEach { shown ->
                        homeShelf(shown.mix.shelfKey, shown.mix.name, shown.covers, contentType = "home:mix") {
                            Box(arrivingRow()) { LivingMixShelf(navController, shown) }
                        }
                    }
                    when {
                        feed != null && feed.sections.isNotEmpty() -> {
                            highlights.remaining.forEachIndexed { index, section ->
                                homeShelf(section.uri, section.title.ifBlank { untitledShelf }, previewCovers(section.items),
                                    itemKey = "home:section:${section.uri}", contentType = "home:section") {
                                    // A single lead-shelf dissolve is enough for the retro feed. Avoid
                                    // alpha layers on every shelf while the original glass is drawing.
                                    Box(if (!previous || index == 0) arrivingRow() else Modifier) {
                                        HomeCardGlass(atmosphere) {
                                            if (previous && index == 0 && section.items.none { it is HomeItem.Artist })
                                                HeroSection(navController, section, playingContext)
                                            else ShelfSection(navController, section, playingContext, previousLayout = previous)
                                        }
                                    }
                                }
                            }
                            // Songs once played a lot and long left, out of the phone's own record.
                            if (lostFavourites.isNotEmpty()) {
                                homeShelf("home:lost-favourites", lostTitle,
                                    lostFavourites.map { it.listen.cover }.filter { it.isNotBlank() }.distinct().take(3),
                                    contentType = "home:section") {
                                    LostFavouritesShelf(navController, lostFavourites)
                                }
                            }
                            // Sections from extensions (home.sections), after Spotify's own.
                            item(key = "home:extensions", contentType = "home:extensions") {
                                com.music.spotui.extensions.ExtensionBlocks(app.myspoti.extensions.Hook.HOME, app.myspoti.extensions.Surface.HOME, "{}")
                            }
                            item(key = "home:arrange", contentType = "home:arrange") {
                                com.music.spotui.ui.immersive.pages.ArrangeHomeEntry { navController.navigate(ArrangeHomeRoute.route) { launchSingleTop = true } }
                            }
                        }
                        offline -> item(key = "home:message", contentType = "home:message") {
                            ImmersiveMessageState(
                                message = stringResource(if (hasDownloads) R.string.immersive_offline_home else R.string.immersive_offline_home_empty),
                                actionLabel = if (hasDownloads) null else stringResource(R.string.local_files_title),
                                onAction = if (hasDownloads) null else ({ navController.navigate(Routes.LocalFiles.route) }),
                            )
                        }
                        home is Response.Loading -> immersiveFeedSkeleton(firstIsHero = true)
                        else -> item(key = "home:message", contentType = "home:message") {
                            ImmersiveMessageState(
                                message = stringResource(if (home is Response.Error) R.string.home_error else R.string.home_empty),
                                actionLabel = stringResource(if (home is Response.Error) R.string.home_retry else R.string.library_empty_find_music),
                                onAction = if (home is Response.Error) retry
                                    else ({ navController.navigate(Routes.Search.route) { launchSingleTop = true } }),
                            )
                        }
                    }
                } }
            } }
        }
        val measureHeader = if (edition?.plan?.fullBleed == true) Modifier.testTag("home_aperture_header")
            .onSizeChanged { apertureHeader = with(density) { it.height.toDp() } } else Modifier
        Box(Modifier.fillMaxWidth().then(barScroll?.headerModifier() ?: Modifier).then(measureHeader)) {
            if (topBar != HomeHeader.CURRENT) {
                AlternateHomeHeader(
                    style = topBar, title = title, previous = previous, facet = facet, labels = facetLabels,
                    podcasts = Features.PODCASTS, select = selectFacet, collapse = collapse,
                    reduced = reduce,
                    friends = { navController.navigate(Routes.Friends.route) },
                    inbox = { navController.navigate(Routes.Messages.route) },
                    profile = { showProfile = true },
                    onMeasured = { topBarHeight = with(density) { it.toDp() } },
                    liftAperture = edition?.plan?.fullBleed == true,
                )
            } else {
                // The greeting, the bell and the profile disc on floating glass; the feed scrolls under it.
                ImmersiveFloatingHeader(title, collapse = collapse, titleContent = when {
                    !previous -> ({ HomeBrandTitle(title, Modifier.weight(1f)) })
                    density.fontScale <= 1f -> null // Keep the original 13.0.1 title at normal scale.
                    else -> ({
                        // Size only this greeting to the width left by the three actions.
                        // Normal-size headings and every touch target keep their original geometry.
                        BasicText(
                            title, Modifier.weight(1f), style = Immersive.Title, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = TextAutoSize.StepBased(16.sp, 22.sp, .5.sp),
                        )
                    })
                }) {
                    // Friend activity, out of the tab bar: beside the profile, as Spotify has it.
                    com.music.spotui.ui.immersive.shell.ImmersiveBarAction(
                        androidx.compose.ui.graphics.vector.ImageVector.vectorResource(R.drawable.ic_friends_big),
                        contentDescription = stringResource(R.string.friends_title),
                        onClick = { navController.navigate(com.music.spotui.ui.navigation.Routes.Friends.route) },
                    )
                    val controlSize = LocalBarControlSize.current
                    // The inbox, left of the profile disc: the unread count rides on the bell, and nothing
                    // does when there is nothing to read.
                    val unread = com.music.spotui.data.local.MessageStore.unreadCount()
                    Box(
                        Modifier
                            .height(ImmersiveHeaderContentHeight)
                            .barControlWidth(controlSize)
                            .immersiveClickable(onClick = { navController.navigate(Routes.Messages.route) }),
                        contentAlignment = Alignment.Center,
                    ) {
                        com.music.spotui.ui.immersive.shell.ImmersiveBell(
                            unread,
                            contentDescription = if (unread > 0)
                                androidx.compose.ui.res.pluralStringResource(R.plurals.messages_bell_unread, unread, unread)
                            else stringResource(R.string.messages_bell),
                        )
                    }
                    // The tap area is the header's full height and reaches past the disc toward the
                    // title, so the small disc of the minimized bar is still easy to hit.
                    Box(
                        Modifier
                            .height(ImmersiveHeaderContentHeight)
                            .barControlWidth(controlSize, extra = 20.dp)
                            .immersiveClickable(onClick = { showProfile = true }),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Box(
                            Modifier.barControlSquare(controlSize).graphicsLayer { scaleX = controlSize.value / 44.dp; scaleY = scaleX },
                            contentAlignment = Alignment.Center,
                        ) {
                            ProfileDisc(onClick = null)
                        }
                    }
                }
                // The facets keep their own glass but move with the title as one surface.
                HomeFacetsBar(
                    facet = facet,
                    labels = facetLabels,
                    podcasts = Features.PODCASTS,
                    select = selectFacet,
                    visible = collapse,
                    homeGlass = homeGlass,
                    spotlight = !previous,
                    modifier = Modifier.align(Alignment.TopCenter),
                    onBarHeightChanged = if (previous && density.fontScale <= 1f) null
                    else ({ px -> facetsHeight = with(density) { px.toDp() } }),
                )
            }
        }
    }
}

/** Pull down to read Home again, the feed staying up meanwhile. The spinner clears the floating header. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HomeRefresh(refreshing: Boolean, refresh: (() -> Unit)?, top: Dp, content: @Composable () -> Unit) {
    if (refresh == null) { content(); return }
    val state = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = refresh,
        modifier = Modifier.fillMaxSize(),
        state = state,
        indicator = {
            androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = refreshing,
                containerColor = Immersive.Raised,
                color = Immersive.AccentInk,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = top),
            )
        },
    ) { content() }
}

private fun toggleFrontRowSession(session: FrontRowSession) {
    when (frontRowAction(session.uri, currentFrontRowSession())) {
        FrontRowAction.Resume -> SongPlayer.play(by = "Front Row")
        FrontRowAction.OpenPlayer -> PlayerSheet.show()
        FrontRowAction.None -> Unit
    }
}

/** How tall the facets bar is at the smallest text size, and how far it sits under the header. */
private fun homeFacetsHeight(homeGlass: Boolean) = if (homeGlass) 56.dp else 48.dp
private val HomeFacetsBarGap = 6.dp

/** The facets bar's corner: between a chip's (12 dp) and a sheet's (28 dp). */
private val HomeFacetsBarShape = RoundedCornerShape(22.dp)

/** The chips inside the bar clear its corners, and its own edge, by this much. */
private val HomeFacetsChipInset = 12.dp

/** How far a card's artwork sits inside its glass plate. */
private val HomeCardInset = 8.dp

/**
 * Home Glass shares the browsing chrome material with the mini-player and bottom tabs.
 * Without Home Glass, keep the existing plate that fades in with [visible] on scroll.
 */
@Composable
internal fun HomeFacetsBar(
    facet: String,
    labels: Map<String, String>,
    podcasts: Boolean,
    select: (String) -> Unit,
    visible: () -> Float,
    homeGlass: Boolean,
    modifier: Modifier = Modifier,
    onBarHeightChanged: ((Int) -> Unit)? = null,
    spotlight: Boolean = false,
) {
    Box(
        modifier
            .fillMaxWidth()
            .safeTopPadding()
            .padding(top = ImmersiveHeaderContentHeight + HomeFacetsBarGap)
            .padding(start = Immersive.Gutter, end = Immersive.Gutter)
            // A tap on the bar's glass must not reach a card under it.
            .holdsTouches(),
    ) {
        if (spotlight) {
            SpotlessHomeFacets(facet, labels, podcasts, select, homeGlass, visible,
                Modifier.onSizeChanged { onBarHeightChanged?.invoke(it.height) })
            return@Box
        }
        // The glass is a plate of its own so it can fade as a whole; the chips stay above it.
        if (!homeGlass) Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = visible() }
                .immersiveGlassSurface(HomeFacetsBarShape),
        )
        Box(
            Modifier.fillMaxWidth()
                .heightIn(min = homeFacetsHeight(homeGlass))
                .then(if (homeGlass) Modifier.immersiveBrowsingChromeSurface(CircleShape)
                    else Modifier.clip(HomeFacetsBarShape))
                .onSizeChanged { onBarHeightChanged?.invoke(it.height) },
        ) {
            ImmersiveHomeFacets(
                facet = facet,
                labels = labels,
                podcasts = podcasts,
                select = select,
                horizontalPadding = HomeFacetsChipInset,
                homeGlass = homeGlass,
            )
        }
    }
}

/**
 * Keeps a tap on the facets bar from reaching the page under it: being hit at all is what does it,
 * nothing is consumed (the chips' own taps and their sideways scroll are unaffected).
 */
private fun Modifier.holdsTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent() }
}

/**
 * Gives the cards under it the backdrop their glass samples. Home's page is the recording the
 * floating bars refract, and a glass cannot sample the layer it is drawn into (it would draw the
 * page into itself, see PageBackdrop), so a card sampling that page draws a plain fill instead.
 * The [atmosphere] recorded behind the feed is samplable, one for the whole page, and takes the
 * place of the app's page only in the looks where the app's glass is on.
 */
@Composable
private fun HomeCardGlass(atmosphere: LayerBackdrop?, content: @Composable () -> Unit) {
    if (atmosphere == null) {
        content()
        return
    }
    val page = LocalImmersiveBackdrop.current
    val frost = LocalImmersiveFrostPage.current
    CompositionLocalProvider(
        LocalImmersiveBackdrop provides page?.let { atmosphere },
        LocalImmersiveFrostPage provides frost?.let { atmosphere },
        // The wash never moves: those cards keep their glass recording for a few pixels of scroll.
        com.music.spotui.ui.immersive.shell.LocalGlassStaticSource provides (page != null || frost != null),
    ) { content() }
}

/** How much of the page's height the wash covers, fading out to nothing at its end. */
private const val HOME_WASH_SPAN = 0.62f

/**
 * The light the Home cards' glass refracts: the accent spilling from the top of the page, fading
 * out before the first shelf. Over the page's flat black a card's blur and lens would have nothing
 * to bend, and glass would read as a plain raised card; this gives it something to catch, and the
 * page a tint of its own.
 *
 * Opaque on purpose: the page draws this once more inside its own recording (so the bars refract
 * the same light), and two stacked translucent washes would add up to twice the tint.
 */
private fun homeWash(accent: Color): Brush {
    val base = Immersive.Page
    // The stops run over the whole page, and only its first HOME_WASH_SPAN is drawn: the tint has
    // to be gone by then, or it ends in a hard line across the page (plain to see in light).
    return Brush.verticalGradient(
        0f to base,
        0.36f * HOME_WASH_SPAN to lerp(base, accent, 0.16f),
        0.70f * HOME_WASH_SPAN to lerp(base, accent, 0.05f),
        HOME_WASH_SPAN to base,
    )
}

private fun DrawScope.drawHomeWash(wash: Brush) {
    drawRect(brush = wash, size = Size(size.width, size.height * HOME_WASH_SPAN))
}

private fun visibleSections(feed: HomeFeedModel): List<HomeSection> =
    if (Features.PODCASTS) feed.sections
    else feed.sections.map { s -> s.copy(items = s.items.filterNot { it is HomeItem.Show }) }.filter { it.items.isNotEmpty() }

private fun HomeItem.prefetchTarget(): Pair<String, String>? = when (this) {
    is HomeItem.Album -> id.takeIf { it.isNotBlank() }?.let { "album" to it }
    is HomeItem.Playlist -> if (id == Api.HomeCache.LIKED_SONGS_ID) "liked" to ""
        else id.takeIf { it.isNotBlank() }?.let { "playlist" to it }
    else -> null
}

/** Keep the visible priority while avoiding duplicate requests for the same kind and ID. */
internal fun homePrefetchTargets(items: List<HomeItem>): List<Pair<String, String>> =
    items.mapNotNull { it.prefetchTarget() }.distinct()

/** Albums and playlists start loading under the finger. */
internal fun prefetchHomeItem(item: HomeItem) {
    item.prefetchTarget()?.let { (type, id) -> ContextViewModel.prefetch(type, id) }
}

internal fun onHomeItemClick(navController: NavController, item: HomeItem) {
    when (item) {
        is HomeItem.Album -> navController.navigate(albumRoute(item.name, item.artists.ifBlank { item.subtitle }, item.id))
        is HomeItem.Artist -> navController.navigate(artistRoute(item.name, item.id))
        is HomeItem.Show ->
            if (item.isEpisode) SongPlayer.playSong("episode:${item.id}")
            else navController.navigate(showRoute(item.id, item.name))
        // The real playlist content by its id (daily mixes, etc).
        is HomeItem.Playlist ->
            if (item.id == Api.HomeCache.LIKED_SONGS_ID) navController.navigate(Routes.Liked.route)
            else if (item.id.isNotBlank()) navController.navigate(playlistRoute(item.id, item.name))
            else navController.navigate(albumRoute(item.name))
    }
}

/** The uri of the thing this card opens, to tell whether it is what is playing. */
internal fun HomeItem.contextUri(): String = when (this) {
    is HomeItem.Album -> if (id.isNotBlank()) "spotify:album:$id" else ""
    is HomeItem.Playlist -> if (id.isNotBlank()) "spotify:playlist:$id" else ""
    is HomeItem.Artist -> if (id.isNotBlank()) "spotify:artist:$id" else ""
    is HomeItem.Show -> if (id.isNotBlank() && !isEpisode) "spotify:show:$id" else ""
}

/** The kind of card a home item draws, for a shelf's content types. */
internal fun HomeItem.cardKind(): String = when (this) {
    is HomeItem.Album -> "album"
    is HomeItem.Playlist -> "playlist"
    is HomeItem.Artist -> "artist"
    is HomeItem.Show -> if (isEpisode) "episode" else "show"
}

/** Invalidates this card only when it becomes active or stops being active. */
@Composable
internal fun rememberHomeCardPlaying(uri: String, playingContext: State<String>): State<Boolean> =
    remember(uri, playingContext) {
        derivedStateOf(structuralEqualityPolicy()) { uri.isNotEmpty() && playingContext.value == uri }
    }

/**
 * Keys for the cards of a shelf: the uri they open, or their kind and name for those with none
 * (an episode). A repeat within one shelf gets a suffix, as a lazy list refuses two equal keys.
 */
internal fun homeItemKeys(items: List<HomeItem>): List<String> {
    val seen = HashMap<String, Int>()
    return items.map { item ->
        val base = item.contextUri().ifEmpty { "${item::class.simpleName}:${item.name}:${item.imageUrl}" }
        val count = seen.merge(base, 1, Int::plus) ?: 1
        if (count == 1) base else "$base#$count"
    }
}

@Composable
internal fun HomeItem.cardSubtitle(): String = when (this) {
    is HomeItem.Album -> subtitle
    is HomeItem.Playlist -> subtitle
    is HomeItem.Artist -> stringResource(R.string.artist_subtitle)
    is HomeItem.Show -> subtitle
}

@Composable
private fun HeroSection(navController: NavController, section: HomeSection, playingContext: State<String>) {
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionHeader(section.title)
        BoxWithConstraints {
            // Measured: the card has a ceiling as well as a fraction, and the skeleton agrees.
            val cardWidth = immersiveHeroCardWidth(maxWidth)
            val keys = remember(section.items) { homeItemKeys(section.items) }
            ImmersiveShelfRow {
                // Big album and artist cards share this row: one content type per kind lets the row
                // reuse their slots instead of building a whole card again at each change of kind.
                items(section.items.size, key = { keys[it] }, contentType = { section.items[it].cardKind() }) { i ->
                    val item = section.items[i]
                    // One lambda per card, so the press hint's pointer input is not restarted by a recomposition.
                    val hint = remember(item) { { prefetchHomeItem(item) } }
                    val album = item as? HomeItem.Album
                    val continuity = rememberImmersiveHomeAlbumCover(album?.id, item.imageUrl)
                    ImmersiveLargeAlbumCard(
                        title = item.name,
                        subtitle = item.cardSubtitle(),
                        imageUrl = item.imageUrl,
                        onClick = {
                            if (album != null && continuity != null) continuity.navigate(navController,
                                albumRoute(album.name, album.artists.ifBlank { album.subtitle }, album.id))
                            else onHomeItemClick(navController, item)
                        },
                        artworkModifier = continuity?.artworkModifier() ?: Modifier,
                        // The one card set apart on the page: a plain plate, its artwork inset.
                        modifier = Modifier.width(cardWidth).pressHint(hint)
                            .immersiveCardSurface(Immersive.Card)
                            .padding(HomeCardInset),
                        playing = rememberHomeCardPlaying(item.contextUri(), playingContext).value,
                    )
                }
            }
        }
    }
}

/** A titled row of square cards (round for artists). */
@Composable
internal fun ShelfSection(
    navController: NavController, section: HomeSection, playingContext: State<String>,
    compact: Boolean = false, previousLayout: Boolean = false,
) {
    val keys = remember(section.items) { homeItemKeys(section.items) }
    val cards: LazyListScope.() -> Unit = {
        items(section.items.size, key = { keys[it] }, contentType = { section.items[it].cardKind() }) { i ->
            val item = section.items[i]
            val hint = remember(item) { { prefetchHomeItem(item) } }
            val album = item as? HomeItem.Album
            val continuity = rememberImmersiveHomeAlbumCover(album?.id, item.imageUrl)
            val away = rememberAway(item)
            val card = Modifier.width(if (compact) 112.dp else com.music.spotui.ui.immersive.components.ImmersiveShelfCardWidth).pressHint(hint)
            // Artwork and words straight on the page: glass is for what floats over it, and a plate
            // per card competed with the bars. The 13.0.1 layout keeps its own plates.
            val plate = if (!previousLayout) card else if (item is HomeItem.Album) card.immersiveAlbumShelfSurface(Immersive.Card)
                else card.immersiveCardSurface(Immersive.Card)
            ImmersiveShelfCard(
                title = item.name,
                subtitle = item.cardSubtitle(),
                imageUrl = item.imageUrl,
                onClick = {
                    if (album != null && continuity != null) continuity.navigate(navController,
                        albumRoute(album.name, album.artists.ifBlank { album.subtitle }, album.id))
                    else onHomeItemClick(navController, item)
                },
                artworkModifier = (continuity?.artworkModifier() ?: Modifier).dimmedArt(away),
                // Album shelves can opt into a lighter plate; keep the inset and gesture target.
                modifier = (if (!previousLayout) plate else plate.padding(HomeCardInset)).saidAway(away),
                textFont = if (previousLayout) null else HomeTextFont,
                titleFont = if (previousLayout) null else HomeDisplayFont,
                round = item is HomeItem.Artist,
                playing = rememberHomeCardPlaying(item.contextUri(), playingContext).value,
                badge = if (item is HomeItem.Show && !item.isEpisode) ({
                    com.music.spotui.ui.components.NewEpisodeDot(item.id, Immersive.Accent, Modifier.align(Alignment.TopEnd).padding(8.dp))
                }) else null,
            )
        }
    }
    if (previousLayout) ImmersiveShelf(title = section.title, content = cards)
    else HomeShelf(title = section.title, gap = if (compact) 10.dp else 14.dp, content = cards)
}

/** The two-column shortcuts the web home starts with: a small cover and a name on a raised tile. */
@Composable
private fun ShortcutGrid(navController: NavController, items: List<HomeItem>, playingContext: State<String>, compact: Boolean = false) {
    val gap = if (compact) 7.dp else 10.dp
    Column(
        modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(bottom = if (compact) 16.dp else 22.dp),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        // Large windows: more tiles per row (two on phones).
        val window = com.music.spotui.ui.components.windowSize()
        val density = LocalDensity.current
        val half = (window.widthDp.dp - Immersive.Gutter * 2 - gap) / 2
        // Keep at least four em of text for short words. At large text sizes reclaim
        // only the artwork inset first; use a full row if even that would split a word.
        val textRoom = with(density) { 15.sp.toDp() * 4 }
        val narrow = !window.large && !compact && density.fontScale > 1f && half < 72.dp + textRoom
        val cols = if (narrow && half < 56.dp + textRoom) 1 else window.columns(2, 280.dp)
        items.chunked(cols).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap), modifier = Modifier.fillMaxWidth()) {
                rowItems.forEach { item ->
                    ShortcutTile(item, navController, playingContext, Modifier.weight(1f), compact, narrow && cols == 2)
                }
                repeat(cols - rowItems.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** A tile restart scope of its own: a change must not invalidate the whole shortcut grid. */
@Composable
private fun ShortcutTile(
    item: HomeItem, navController: NavController, playingContext: State<String>,
    modifier: Modifier, compact: Boolean, narrow: Boolean,
) {
    val playing = rememberHomeCardPlaying(item.contextUri(), playingContext).value
    val away = rememberAway(item)
    val hint = remember(item, compact) { { if (!compact || !DataSaver.active) prefetchHomeItem(item) } }
    val album = item as? HomeItem.Album
    val continuity = rememberImmersiveHomeAlbumCover(album?.id, item.imageUrl)
    // Keep the old sizing, gesture and glass order when the edition is off.
    val target = modifier.heightIn(min = if (compact) 48.dp else 56.dp).pressHint(hint)
    val plate = if (compact) target.clip(Immersive.CoverMedium).background(Immersive.Raised.copy(alpha = 0.78f))
        else target.immersiveCardSurface(Immersive.CoverMedium)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = plate.saidAway(away).immersiveClickable(onClick = {
                if (album != null && continuity != null) continuity.navigate(navController,
                    albumRoute(album.name, album.artists.ifBlank { album.subtitle }, album.id))
                else onHomeItemClick(navController, item)
            }),
    ) {
        ImmersiveCover(
            url = item.imageUrl,
            // Inset, so the plate's rim runs all the way round it instead of
            // vanishing under the cover at the tile's own edge.
            modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp).size(if (compact) 38.dp else if (narrow) 40.dp else 48.dp)
                .dimmedArt(away).then(continuity?.artworkModifier() ?: Modifier),
            shape = Immersive.CoverSmall,
            border = false,
        )
        Text(
            text = item.name,
            style = Immersive.Subhead.copy(
                color = if (playing) Immersive.AccentInk else Immersive.Text,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 17.sp,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = if (narrow) 6.dp else 10.dp).weight(1f),
        )
    }
}


private val reportedHomeActivities = java.util.Collections.newSetFromMap(
    java.util.WeakHashMap<android.app.Activity, Boolean>(),
)

@Composable
private fun ReportUsableImmersiveHome(
    context: android.content.Context, listState: LazyListState, usableRows: Set<String>,
) {
    val activity = remember(context) {
        var unwrapped = context
        while (unwrapped is android.content.ContextWrapper && unwrapped !is android.app.Activity) {
            val base = unwrapped.baseContext ?: break
            if (base === unwrapped) break
            unwrapped = base
        }
        unwrapped as? android.app.Activity
    }
    LaunchedEffect(activity, listState, usableRows) {
        if (usableRows.isEmpty() || activity != null && activity in reportedHomeActivities) return@LaunchedEffect
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.any {
                val key = it.key as? String ?: return@any false
                it.size > 0 && (key in usableRows || EDITION_KEY in usableRows && key.startsWith("$EDITION_KEY:"))
            }
        }.first { it }
        // Placement has happened; wait for a frame before reporting the usable Home content.
        withFrameNanos { }
        if (activity == null || reportedHomeActivities.add(activity)) {
            app.myspoti.MyspotiApplication.markHomeUsable()
            activity?.reportFullyDrawn()
        }
    }
}

/**
 * Offline, the first row of Home: every downloaded song in one tile (the Downloads page), then
 * each album and playlist downloaded as a whole, newest first.
 */
@Composable
private fun OfflineDownloadsShelf(navController: NavController) {
    val store = com.music.spotui.data.offline.OfflineStore
    val tracks = store.tracks
    val lists by remember {
        derivedStateOf {
            com.music.spotui.data.offline.OfflineCollections.collections.values.mapNotNull { c ->
                val mine = c.trackIds.mapNotNull { tracks[it] }
                if (mine.isEmpty()) null else c to mine
            }.sortedByDescending { (_, mine) -> mine.maxOf { it.addedAt } }
        }
    }
    val newest by remember { derivedStateOf { tracks.values.maxByOrNull { it.addedAt } } }
    fun cover(t: com.music.spotui.data.offline.OfflineTrack?): String? = t?.let {
        store.coverFile(it)?.let { f -> android.net.Uri.fromFile(f).toString() } ?: it.coverUrl
    }
    val card = Modifier.width(com.music.spotui.ui.immersive.components.ImmersiveShelfCardWidth)
    HomeShelf(title = stringResource(R.string.immersive_offline_shelf)) {
        item(key = "downloads") {
            ImmersiveShelfCard(
                title = stringResource(R.string.immersive_offline_all_downloads),
                subtitle = pluralStringResource(R.plurals.immersive_offline_songs, tracks.size, tracks.size),
                imageUrl = cover(newest),
                textFont = HomeTextFont,
                titleFont = HomeDisplayFont,
                onClick = { navController.navigate(Routes.Downloads.route) },
                modifier = card,
            )
        }
        items(lists.size, key = { lists[it].first.uri }) { i ->
            val (c, mine) = lists[i]
            ImmersiveShelfCard(
                title = c.name,
                subtitle = pluralStringResource(R.plurals.immersive_offline_songs, mine.size, mine.size),
                imageUrl = cover(mine.first()),
                textFont = HomeTextFont,
                titleFont = HomeDisplayFont,
                onClick = {
                    val id = c.uri.substringAfterLast(":")
                    navController.navigate(when (c.type) {
                        "album" -> albumRoute(c.name, mine.first().artist, id)
                        "liked" -> Routes.Liked.route
                        else -> playlistRoute(id, c.name)
                    })
                },
                modifier = card,
            )
        }
    }
}
