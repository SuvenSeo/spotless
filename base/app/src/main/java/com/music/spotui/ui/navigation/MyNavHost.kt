package com.music.spotui.ui.navigation

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.immersive.motion.AlbumArtworkPage
import com.music.spotui.ui.immersive.motion.FluidPage
import com.music.spotui.ui.immersive.motion.LocalFluidNavigation
import com.music.spotui.ui.look.rememberFluidMotion
import com.music.spotui.ui.immersive.motion.ImmersiveAlbumCoverHost
import com.music.spotui.ui.immersive.motion.LocalAlbumArtworkPage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.music.spotui.ui.screens.AlbumByIdScreen
import com.music.spotui.ui.screens.ContextScreen
import com.music.spotui.ui.screens.ArtistReleasesScreen
import com.music.spotui.ui.screens.ArtistScreen
import com.music.spotui.ui.screens.CategoryScreen
import com.music.spotui.ui.screens.HomeScreen
import com.music.spotui.ui.screens.LibraryScreen
import com.music.spotui.ui.screens.ShowScreen
import com.music.spotui.ui.screens.QueueScreen
import com.music.spotui.ui.screens.SearchScreen
import com.music.spotui.ui.screens.TransferScreen
import com.music.spotui.ui.immersive.motion.ImmersiveMotion.Pages as IPages
import com.music.spotui.ui.immersive.motion.ImmersiveMotion.PageFade as IFade

@Composable
fun MyNavHost(
    navHostController: NavHostController,
    modifier: Modifier = Modifier,
) {

    // Keep the same host across preference changes; the current back stack is not rebuilt.
    val immersive = isImmersive()
    val reduceMotion = com.music.spotui.ui.look.rememberReduceMotion()
    com.music.spotui.ui.components.ArtistChooserHost()
    ImmersiveAlbumCoverHost(immersive && !reduceMotion, fluid = immersive && rememberFluidMotion(), nav = navHostController) {
        MyNavHostContent(navHostController, modifier, immersive, reduceMotion)
    }
}

@Composable
private fun MyNavHostContent(
    navHostController: NavHostController,
    modifier: Modifier,
    immersive: Boolean,
    reduceMotion: Boolean,
) {
    val context = LocalContext.current
    val startDestination = Routes.Home.route
    // The look (Settings > Display) is read through State objects: the graph builder and the
    // transitions keep the same lambdas, so a switch never rebuilds the graph (or the back stack).
    val immersiveState = androidx.compose.runtime.rememberUpdatedState(immersive)
    val reduceState = androidx.compose.runtime.rememberUpdatedState(reduceMotion)
    val fluidState = androidx.compose.runtime.rememberUpdatedState(LocalFluidNavigation.current)
    val direction = androidx.compose.runtime.rememberUpdatedState(
        if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) -1 else 1,
    )
    // Tabs slide with the spring (the Labs switch that held it back went in 13.6.0).
    val springTabsState = androidx.compose.runtime.rememberUpdatedState(true)

    NavHost(
        navController = navHostController,
        startDestination = startDestination,
        modifier = modifier,
        // Pages: a short shift with a fade-through, tabs fade in, the player and queue rise
        // from the bottom (see navEnter). The fades put a page in an offscreen layer for
        // their 0.1-0.2 s: the owner's call, a page change read as a hard block without them.
        // The Immersive look pushes pages like a navigation stack (ImmersiveMotion.Pages).
        enterTransition = { if (immersiveState.value) IPages.enter(reduceState.value, springTabsState.value, fluidState.value, direction.value)(this) else if (reduceState.value) EnterTransition.None else navEnter(initialState, targetState, direction.value) },
        exitTransition = { if (immersiveState.value) IPages.exit(reduceState.value, springTabsState.value, fluidState.value, direction.value)(this) else if (reduceState.value) ExitTransition.None else navExit(initialState, targetState, direction.value) },
        popEnterTransition = { if (immersiveState.value) IPages.popEnter(reduceState.value, springTabsState.value, fluidState.value, direction.value)(this) else if (reduceState.value) EnterTransition.None else navPopEnter(initialState, targetState, direction.value) },
        popExitTransition = { if (immersiveState.value) IPages.popExit(reduceState.value, springTabsState.value, fluidState.value, direction.value)(this) else if (reduceState.value) ExitTransition.None else navPopExit(initialState, targetState, direction.value) },
    ){
        page(Routes.Home.route, tabHost = navHostController){
            if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveHomeScreen(navHostController) else HomeScreen(navHostController)
        }
        page(Routes.Search.route, tabHost = navHostController){
            if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveSearchScreen(navHostController) else SearchScreen(navHostController)
        }
        page(Routes.Library.route, tabHost = navHostController) {
            if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveLibraryScreen(navHostController) else LibraryScreen(navHostController)
        }
        // Older links to the player route open the player sheet over the page instead.
        page(Routes.Player.route){
            LaunchedEffect(Unit) {
                navHostController.popBackStack(Routes.Player.route, inclusive = true)
                PlayerSheet.show()
            }
        }

        page(Routes.Queue.route){
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveQueueScreen(navHostController) else QueueScreen(navHostController)
        }

        page(Routes.LocalFiles.route){
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveLocalFilesScreen(navHostController) else com.music.spotui.ui.screens.LocalFilesScreen(navHostController)
        }

        // Live Radio (see com.music.spotui.radio): plays through LocalPlayer, as a Local Files song does.
        page(Routes.LiveRadio.route){
            if (isImmersive()) com.music.spotui.radio.ui.ImmersiveLiveRadioScreen(navHostController) else com.music.spotui.radio.ui.LiveRadioScreen(navHostController)
        }

        // The Radio tab's own page (Apple Music's Radio): your stations, a station from an artist
        // you played, and the directory's picks. The Immersive look only: it is that bar's tab.
        page(Routes.Radio.route, tabHost = navHostController){
            RadioPage(navHostController)
        }

        // The library's own tools: a question about your music, answered from the phone (see
        // data/ask), and the check-up that finds what a playlist has collected (data/library).
        page(com.music.spotui.ui.navigation.AskLibraryRoute.route) {
            com.music.spotui.ui.immersive.pages.ImmersiveAskLibraryScreen(navHostController)
        }
        page(com.music.spotui.ui.navigation.PlaylistDoctorRoute.route) {
            com.music.spotui.ui.immersive.pages.ImmersivePlaylistDoctorScreen(navHostController)
        }

        // The commute mix, shuffle by album, career walks and the taste tuner (see com.music.spotui.queue).
        queuePages(navHostController)
        // Home's own tools: its shelves, the living mixes, and the Library's colour wall.
        page(ArrangeHomeRoute.route) { com.music.spotui.ui.immersive.pages.ImmersiveArrangeHomeScreen(navHostController) }
        page(LivingMixesRoute.route) { com.music.spotui.ui.immersive.pages.ImmersiveLivingMixesScreen(navHostController) }
        page("${LivingMixRoute.route}/{id}", arguments = listOf(navArgument("id") { defaultValue = LivingMixRoute.NEW })) { entry ->
            com.music.spotui.ui.immersive.pages.ImmersiveLivingMixScreen(navHostController, entry.arguments?.getString("id") ?: LivingMixRoute.NEW)
        }
        page(ColourWallRoute.route) { com.music.spotui.ui.immersive.pages.ImmersiveColourWallScreen(navHostController) }
        page(TasteMatchRoute.route) { com.music.spotui.ui.immersive.pages.ImmersiveTasteMatchScreen(navHostController) }
        page(QuickActionsRoute.route) { com.music.spotui.ui.immersive.pages.ImmersiveQuickActionsScreen(navHostController) }
        page(LiveRunRoute.route) { com.music.spotui.ui.immersive.pages.ImmersiveLiveRunScreen(navHostController) }

        page(Routes.Downloads.route){
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveDownloadsScreen(navHostController) else com.music.spotui.ui.screens.DownloadsScreen(navHostController)
        }
        page(Routes.SmartDownloads.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveSmartDownloadsScreen(navHostController)
            else com.music.spotui.ui.screens.SmartDownloadsScreen(navHostController)
        }
        page(Routes.Party.route) {
            com.music.spotui.ui.party.PartyHostScreen(navHostController)
        }
        page(Routes.Handoff.route) {
            com.music.spotui.ui.screens.HandoffScreen(navHostController)
        }

        page(Routes.HiddenSongs.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveHiddenSongsScreen(navHostController) else com.music.spotui.ui.screens.HiddenSongsScreen(navHostController)
        }

        // The local player's equalizer, speed and silence skipping (Settings > Playback, the player's menu).
        page(Routes.Equalizer.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveEqualizerScreen(navHostController) else com.music.spotui.ui.screens.EqualizerScreen(navHostController)
        }

        page(Routes.NewReleases.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveNewReleasesScreen(navHostController) else com.music.spotui.ui.screens.NewReleasesScreen(navHostController)
        }

        page(Routes.Episodes.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveEpisodesScreen(navHostController) else com.music.spotui.ui.screens.EpisodesScreen(navHostController)
        }

        page(Routes.NewEpisodes.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveNewEpisodesScreen(navHostController) else com.music.spotui.ui.screens.NewEpisodesScreen(navHostController)
        }

        page(Routes.Recap.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveRecapScreen(navHostController) else com.music.spotui.ui.screens.RecapScreen(navHostController)
        }

        // Listening history: an hour of any day rebuilt as a queue, and the scrobbling settings.
        page(Routes.History.route) {
            com.music.spotui.ui.screens.HistoryScreen(navHostController)
        }

        // "Your history": the import, "Don't count this", receipts and the trip soundtrack (see HistoryRoutes).
        page(YourHistoryRoute.route) {
            com.music.spotui.ui.immersive.pages.ImmersiveHistoryHubScreen(navHostController)
        }
        page(TripSoundtrackRoute.route) {
            com.music.spotui.ui.immersive.pages.ImmersiveTripSoundtrackScreen(navHostController)
        }
        page(
            ReceiptRoute.PATTERN,
            arguments = listOf("name", "artist", "id", "cover").map { navArgument(it) { defaultValue = "" } },
        ) { entry ->
            fun arg(name: String) = entry.arguments?.getString(name).orEmpty()
            val kind = com.music.spotui.data.history.ReceiptKind.entries.firstOrNull { it.name == arg("kind") }
                ?: com.music.spotui.data.history.ReceiptKind.SONG
            val song = kind == com.music.spotui.data.history.ReceiptKind.SONG
            com.music.spotui.ui.immersive.pages.ImmersiveReceiptScreen(
                navHostController,
                com.music.spotui.data.history.ReceiptSubject(kind, arg("name"), arg("artist"), if (song) arg("id") else ""),
                cover = arg("cover"), albumId = if (song) "" else arg("id"),
            )
        }

        // "Your year, actually": the year's deck. A card is an image, so both looks open this one screen.
        page(Routes.YearDeck.route) {
            if (isImmersive()) com.music.spotui.ui.screens.ImmersiveYearDeckScreen(navHostController)
            else com.music.spotui.ui.screens.YearDeckScreen(navHostController)
        }

        // Recap 2.0: the month, the year and all time, the reel and the poster. Its own page, so a
        // card can be drawn and captured without the app's chrome around it.
        page(Routes.RecapDashboard.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveRecapDashboardScreen(navHostController)
            else com.music.spotui.ui.screens.RecapDashboardScreen(navHostController)
        }

        page(Routes.Friends.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveFriendsScreen(navHostController) else com.music.spotui.ui.screens.FriendActivityScreen(navHostController)
        }

        // Spotify's own list for the account (every device), not this phone's counter.
        page(Routes.Recent.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveRecentlyPlayedScreen(navHostController) else com.music.spotui.ui.screens.RecentlyPlayedScreen(navHostController)
        }

        // New releases and episodes of what the account follows (the bell on Home).
        page(Routes.WhatsNew.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveWhatsNewScreen(navHostController) else com.music.spotui.ui.screens.WhatsNewScreen(navHostController)
        }

        // The inbox (the bell on Home): the releases and episodes the app found, kept until read.
        page(Routes.Messages.route) {
            if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveMessagesScreen(navHostController) else com.music.spotui.ui.screens.MessagesScreen(navHostController)
        }

        page(Routes.Liked.route){
            if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveContextScreen(navHostController, type = "liked", id = "") else ContextScreen(navHostController, type = "liked", id = "")
        }

        // Settings: sound quality, downloads, data, display, language.
        page(Routes.Settings.route){
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveSettingsScreen(navHostController) else com.music.spotui.ui.screens.SettingsScreen(navHostController)
        }

        // Import and export (Settings, the Library's "+"): the review sits between the file and Spotify.
        page("${Routes.Transfer.route}/{tab}", arguments = listOf(navArgument("tab") { defaultValue = "import" })) { entry ->
            val tab = entry.arguments?.getString("tab").orEmpty().ifBlank { "import" }
            if (isImmersive()) com.music.spotui.ui.screens.ImmersiveTransferScreen(navHostController, tab)
            else TransferScreen(navHostController, tab)
        }

        // Show mode: the capture self-test and the pulse (Settings > Diagnostics).
        page(Routes.CaptureTest.route) {
            com.music.spotui.ui.screens.CaptureTestScreen(navHostController)
        }

        // Curated Android Marketplace uses the usual page scaffold and live app transport.
        if (app.myspoti.engine.BuildConfig.SPOTLESS_MARKETPLACE_ENABLED) page(Routes.Marketplace.route) {
            com.music.spotui.ui.screens.MarketplaceScreen(navHostController)
        }
        // Legacy plug-in management is a separate destination.
        // Store and Installed tabs; an installed extension's page; a repository extension before install.
        page(Routes.Extensions.route){
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveExtensionsScreen(navHostController) else com.music.spotui.ui.screens.ExtensionsScreen(navHostController)
        }
        page("${Routes.Extension.route}/{id}", arguments = listOf(navArgument("id") { defaultValue = "" })){ entry ->
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveExtensionScreen(navHostController, entry.arguments?.getString("id").orEmpty()) else com.music.spotui.ui.screens.ExtensionScreen(navHostController, entry.arguments?.getString("id").orEmpty())
        }
        page("${Routes.ExtensionEntry.route}/{id}", arguments = listOf(navArgument("id") { defaultValue = "" })){ entry ->
            if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveExtensionEntryScreen(navHostController, entry.arguments?.getString("id").orEmpty()) else com.music.spotui.ui.screens.ExtensionEntryScreen(navHostController, entry.arguments?.getString("id").orEmpty())
        }
        // An extension's own page (webview.page), sandboxed.
        page("extension-page/{id}", arguments = listOf(navArgument("id") { defaultValue = "" })){ entry ->
            com.music.spotui.ui.screens.ExtensionPageScreen(navHostController, entry.arguments?.getString("id").orEmpty())
        }






        page(
            "${Routes.Category.route}/{genre}?title={title}",
            arguments = listOf(navArgument("title") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val genre = navBackStackEntry.arguments?.getString("genre").orEmpty()
            val title = navBackStackEntry.arguments?.getString("title").orEmpty()
            if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveCategoryScreen(navHostController, genre = genre, title = title.ifBlank { genre }) else CategoryScreen(navHostController, genre = genre, title = title.ifBlank { genre })
        }

        page(
            "${Routes.Album.route}/{uString}?artist={artist}&id={albumId}",
            arguments = listOf(
                navArgument("artist") { defaultValue = "" },
                navArgument("albumId") { defaultValue = "" },
            ),
        ) { navBackStackEntry ->

            /* Extracting the id from the route */
            val uId = navBackStackEntry.arguments?.getString("uString")
            val artist = navBackStackEntry.arguments?.getString("artist").orEmpty()
            /* We check if it's not null */
            val albumId = navBackStackEntry.arguments?.getString("albumId").orEmpty()
            uId?.let { name ->
                if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveAlbumByIdScreen(navHostController, name = name, artist = artist, id = albumId) else AlbumByIdScreen(navHostController, name = name, artist = artist, id = albumId)
            }
        }

        page(
            "${Routes.Playlist.route}/{pId}?name={name}",
            arguments = listOf(navArgument("name") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val pId = navBackStackEntry.arguments?.getString("pId")
            val name = navBackStackEntry.arguments?.getString("name").orEmpty()
            pId?.let { if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveContextScreen(navHostController, type = "playlist", id = it) else ContextScreen(navHostController, type = "playlist", id = it) }
        }

        page(
            "${Routes.Profile.route}/{uId}?name={name}",
            arguments = listOf(navArgument("name") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val uId = navBackStackEntry.arguments?.getString("uId")
            val name = navBackStackEntry.arguments?.getString("name").orEmpty()
            uId?.let { if (isImmersive()) com.music.spotui.ui.immersive.people.ImmersiveProfileScreen(navHostController, userId = it, userName = name) else com.music.spotui.ui.screens.ProfileScreen(navHostController, userId = it, userName = name) }
        }

        page("$LIKED_BY_ARTIST_ROUTE/{key}") { navBackStackEntry ->
            navBackStackEntry.arguments?.getString("key")?.let { if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveContextScreen(navHostController, type = "liked-artist", id = it) else ContextScreen(navHostController, type = "liked-artist", id = it) }
        }

        page(
            "${com.music.spotui.ui.screens.FOLLOW_LIST_ROUTE}/{uId}/{mode}",
        ) { navBackStackEntry ->
            val uId = navBackStackEntry.arguments?.getString("uId")
            val mode = navBackStackEntry.arguments?.getString("mode")
            uId?.let { if (isImmersive()) com.music.spotui.ui.immersive.people.ImmersiveFollowListScreen(navHostController, userId = it, followers = mode == "followers") else com.music.spotui.ui.screens.FollowListScreen(navHostController, userId = it, followers = mode == "followers") }
        }

        page(
            "${Routes.Show.route}/{sId}?name={name}",
            arguments = listOf(navArgument("name") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val sId = navBackStackEntry.arguments?.getString("sId")
            val name = navBackStackEntry.arguments?.getString("name").orEmpty()
            sId?.let { if (isImmersive()) com.music.spotui.ui.immersive.podcast.ImmersiveShowScreen(navHostController, showId = it, showName = name) else ShowScreen(navHostController, showId = it, showName = name) }
        }

        page(
            "${Routes.Episode.route}/{eId}?name={name}",
            arguments = listOf(navArgument("name") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val eId = navBackStackEntry.arguments?.getString("eId")
            val name = navBackStackEntry.arguments?.getString("name").orEmpty()
            eId?.let { if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveEpisodeScreen(navHostController, episodeId = it, fallbackName = name) else com.music.spotui.ui.screens.EpisodeScreen(navHostController, episodeId = it, fallbackName = name) }
        }

        page(
            "${Routes.Folder.route}/{uri}?name={name}",
            arguments = listOf(navArgument("name") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val uri = navBackStackEntry.arguments?.getString("uri")
            val name = navBackStackEntry.arguments?.getString("name").orEmpty()
            uri?.let { if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveFolderScreen(navHostController, it, name) else com.music.spotui.ui.screens.FolderScreen(navHostController, it, name) }
        }

        page("${Routes.LocalPlaylist.route}/{id}") { navBackStackEntry ->
            navBackStackEntry.arguments?.getString("id")?.let { if (isImmersive()) com.music.spotui.ui.immersive.pages.ImmersiveLocalPlaylistScreen(navHostController, it) else com.music.spotui.ui.screens.LocalPlaylistScreen(navHostController, it) }
        }

        page(
            "${Routes.ArtistReleases.route}/{aString}?id={artistId}",
            arguments = listOf(navArgument("artistId") { defaultValue = "" }),
        ) { navBackStackEntry ->
            val aId = navBackStackEntry.arguments?.getString("aString")
            val artistId = navBackStackEntry.arguments?.getString("artistId").orEmpty()
            aId?.let { if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveArtistReleasesScreen(navHostController, it, artistId) else ArtistReleasesScreen(navHostController, it, artistId) }
        }

        page(
            "${Routes.Artist.route}/{aString}?id={artistId}",
            arguments = listOf(navArgument("artistId") { defaultValue = "" }),
        ) { navBackStackEntry ->

            /* Extracting the id from the route */
            val aId = navBackStackEntry.arguments?.getString("aString")
            val artistId = navBackStackEntry.arguments?.getString("artistId").orEmpty()
            /* We check if it's not null */
            aId?.let { aid->
                if (isImmersive()) com.music.spotui.ui.immersive.screens.ImmersiveArtistScreen(navHostController, aid, artistId) else ArtistScreen(navHostController, aid, artistId)
            }
        }
    }
}

private val tabRoutes = setOf(Routes.Home.route, Routes.Search.route, Routes.Library.route)
// Full-height sheets over the current page (the official player / queue).
private val sheetRoutes = setOf(Routes.Player.route, Routes.Queue.route)

private fun isTabSwitch(from: NavBackStackEntry, to: NavBackStackEntry) =
    from.destination.route in tabRoutes && to.destination.route in tabRoutes
private fun NavBackStackEntry.isSheet() = destination.route in sheetRoutes

// Material 3 emphasized curves: quick start, long soft landing (and the reverse to leave).
internal val Decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
internal val Accelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
private const val PAGE_MS = 300
private const val TAB_MS = 150
internal const val SHEET_IN_MS = 340
internal const val SHEET_OUT_MS = 240

// Pages: Material's shared axis with a fade-through. The page leaving fades out over the first
// 90 ms while it moves a step aside; the page coming in moves the same short step and fades in
// over the rest. Two opaque pages sliding across the whole screen (as before) read as a heavy
// block with a hard edge running over the content; a short shift and a fade at the hand-over
// read as the official apps' quick page change. Tabs: the new one fades in, nothing moves.
private const val SHIFT = 0.08f
private const val FADE_OUT_MS = 90
private val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

private fun pageIn(fromRight: Boolean, direction: Int): EnterTransition =
    slideInHorizontally(tween(PAGE_MS, easing = Standard)) { (it * SHIFT).toInt() * direction * if (fromRight) 1 else -1 } +
        fadeIn(tween(PAGE_MS - FADE_OUT_MS, delayMillis = FADE_OUT_MS, easing = Decelerate))

private fun pageOut(toLeft: Boolean, direction: Int): ExitTransition =
    slideOutHorizontally(tween(PAGE_MS, easing = Standard)) { (it * SHIFT).toInt() * direction * if (toLeft) -1 else 1 } +
        fadeOut(tween(FADE_OUT_MS, easing = Accelerate))

// The bar's pill slides with the finger; the page behind it moves the same short step, so a tab
// change reads as one gesture rather than a page dissolving under a sliding control.
private val TAB_ORDER = listOf(Routes.Home.route, Routes.Search.route, Routes.Library.route)

/** How far a tab page starts aside, as a fraction of its width, before it slides to its place. */
private const val TAB_ENTRY = 0.28f

/** The tab the last page composed was: what the next one reads to know which way to come in. */
private object TabEntry { @Volatile var last: Int = -1 }
private const val TAB_MOVE_MS = 300
private const val TAB_STEP = 0.20f

/** +1 when the new tab sits after the old one in the bar, -1 the other way, 0 for the same tab. */
private fun tabStep(from: NavBackStackEntry, to: NavBackStackEntry): Int {
    val a = TAB_ORDER.indexOf(from.destination.route)
    val b = TAB_ORDER.indexOf(to.destination.route)
    return if (a < 0 || b < 0 || a == b) 0 else if (b > a) 1 else -1
}

private fun tabIn(step: Int): EnterTransition =
    slideInHorizontally(tween(TAB_MOVE_MS, easing = Standard)) { (it * TAB_STEP * step).toInt() }

private fun tabOut(step: Int): ExitTransition =
    slideOutHorizontally(tween(TAB_MOVE_MS, easing = Standard)) { (-it * TAB_STEP * step).toInt() }

private fun navEnter(from: NavBackStackEntry, to: NavBackStackEntry, direction: Int): EnterTransition = when {
    // A tab: the page slides itself in ([page]), so the host hands over at once.
    isTabSwitch(from, to) -> EnterTransition.None
    to.isSheet() -> slideInVertically(tween(SHEET_IN_MS, easing = Decelerate)) { it }
    else -> pageIn(fromRight = true, direction)
}

private fun navExit(from: NavBackStackEntry, to: NavBackStackEntry, direction: Int): ExitTransition = when {
    isTabSwitch(from, to) -> ExitTransition.None
    // The page stays still under the rising sheet until it covers it.
    to.isSheet() -> fadeOut(tween(durationMillis = 1, delayMillis = SHEET_IN_MS))
    else -> pageOut(toLeft = true, direction)
}

private fun navPopEnter(from: NavBackStackEntry, to: NavBackStackEntry, direction: Int): EnterTransition = when {
    isTabSwitch(from, to) -> EnterTransition.None
    from.isSheet() -> EnterTransition.None
    else -> pageIn(fromRight = false, direction)
}

private fun navPopExit(from: NavBackStackEntry, to: NavBackStackEntry, direction: Int): ExitTransition = when {
    isTabSwitch(from, to) -> ExitTransition.None
    from.isSheet() -> slideOutVertically(tween(SHEET_OUT_MS, easing = Accelerate)) { it }
    else -> pageOut(toLeft = false, direction)
}

/** A destination on an opaque background, so sliding pages never show through each other. */
internal fun NavGraphBuilder.page(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    tabHost: NavHostController? = null,
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) = composable(route, arguments = arguments) { entry ->
    val scope = this
    val settled = androidx.compose.runtime.remember {
        androidx.compose.runtime.derivedStateOf {
            scope.transition.currentState == scope.transition.targetState
        }
    }
    // Which tab this page is, and which one was on screen when it was composed: a tab page slides
    // in over the one it replaces. The nav host's own tab transition read as a fade whatever it was
    // given (the pages are opaque and full-screen), so the motion is the page's, driven here.
    val immersive = isImmersive()
    val reduced = com.music.spotui.ui.look.rememberReduceMotion()
    val springTabPage = immersive && tabHost != null
    val tabIndex = TAB_ORDER.indexOf(route)
    val slide = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    val legacySlide = !reduced && !springTabPage
    val layoutSign = if (androidx.compose.ui.platform.LocalLayoutDirection.current ==
        androidx.compose.ui.unit.LayoutDirection.Rtl) -1 else 1
    if (tabIndex >= 0) {
        val fromTab = TabEntry.last
        androidx.compose.runtime.LaunchedEffect(legacySlide) {
            TabEntry.last = tabIndex
            if (legacySlide && fromTab >= 0 && fromTab != tabIndex) {
                slide.snapTo(if (tabIndex > fromTab) TAB_ENTRY else -TAB_ENTRY)
                slide.animateTo(0f, tween(TAB_MOVE_MS, easing = Standard))
            } else {
                slide.snapTo(0f)
            }
        }
    }
    // An interrupted tab switch can leave three or more entries visible. An older
    // outgoing tab must keep fading to zero, not switch to the 71%-opaque detail
    // backdrop just because another tab arrived. Pair each with its own successor.
    val switchingTabs = if (!springTabPage || tabHost == null) false else {
        val visible by tabHost.visibleEntries.collectAsState()
        val index = visible.indexOfFirst { it.id == entry.id }
        val peer = when {
            index < 0 -> null
            index < visible.lastIndex -> visible[index + 1]
            else -> visible.getOrNull(index - 1)
        }
        peer != null && IPages.springTabStep(route, peer.destination.route) != 0
    }
    val fluid = immersive && !reduced && LocalFluidNavigation.current
    val tab = IPages.isSpringTab(route)
    // Only read progress while drawing. This child transition is seekable by NavHost, unlike
    // a launched animation; moving the finger back cannot leave a stale scale or alpha.
    val away = if (!fluid) null else scope.transition.animateFloat(
        transitionSpec = {
            tween(if (switchingTabs) FluidPage.TAB_FADE_MS else FluidPage.DURATION_MS, easing = IPages.fluidCurve)
        },
        label = "fluidPageDistance",
    ) { if (it == androidx.compose.animation.EnterExitState.Visible) 0f else 1f }
    val fade = if (!immersive || reduced || switchingTabs || fluid) null else scope.transition.animateFloat(
        transitionSpec = {
            val ms = if (targetState == androidx.compose.animation.EnterExitState.Visible) IFade.enterMs else IFade.exitMs
            tween(ms)
        },
        label = "pageFade",
    ) { if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
    val sourceAlpha = androidx.compose.runtime.remember(fade, away, tab, switchingTabs) {
        { if (away != null) FluidPage.alpha(away.value, tab, switchingTabs) else fade?.value ?: 1f }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalPageSettled provides settled,
        LocalAlbumArtworkPage provides androidx.compose.runtime.remember(scope, entry.id) {
            AlbumArtworkPage(scope, entry.id, entry.destination.route)
        },
        com.music.spotui.ui.immersive.shell.backdrop.backdrops.LocalBackdropSourceAlpha provides sourceAlpha,
    ) {
        // Large windows: detail pages (album, playlist, artist, settings…) keep a readable width,
        // centred, instead of rows 2000 px wide; the tab pages and grids use the whole width
        // (more columns). The inner box is always there, so a resize never rebuilds the page.
        val capped = com.music.spotui.ui.components.windowSize().large &&
            entry.destination.route?.substringBefore('/')?.substringBefore('?') !in FullWidthRoutes
        // Immersive look: every page (Classic fallbacks too) sits on its black page colour.
        Box(Modifier.fillMaxSize()
            .graphicsLayer {
                // A fraction of this page's own width: the whole page moves, edges and all.
                translationX = if (legacySlide) slide.value * size.width * layoutSign else 0f
                this.alpha = sourceAlpha()
                if (away != null && !tab && away.value > 0f) {
                    val fraction = away.value
                    val radius = FluidPage.corner(fraction).dp
                    scaleX = FluidPage.scale(fraction)
                    scaleY = scaleX
                    clip = true
                    shape = RoundedCornerShape(radius)
                    shadowElevation = radius.toPx() * .35f
                }
            }
            .background(if (immersive) com.music.spotui.ui.immersive.Immersive.Page else AppBackground)) {
            Box(
                Modifier.fillMaxHeight().then(
                    if (capped) Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally)
                        .widthIn(max = com.music.spotui.ui.components.WindowSize.MaxPageWidth)
                    else Modifier.fillMaxWidth()
                )
            ) { scope.content(entry) }
        }
    }
}

/** Pages that use a large window's whole width (grids, the tabs' own pages, the player). */
private val FullWidthRoutes = setOf(
    Routes.Home.route, Routes.Search.route, Routes.Library.route, Routes.Player.route, Routes.Queue.route,
    Routes.Category.route, Routes.NewReleases.route,
)

/**
 * false while this page is sliding in or out. Heavy views (video players, surfaces)
 * wait for it: built in the first frame, they stalled it and the motion jumped.
 */
val LocalPageSettled = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<Boolean>> {
    androidx.compose.runtime.mutableStateOf(true)
}

/** The Immersive look is on (Settings > Display, or the onboarding's look step). */
@Composable
internal fun isImmersive(): Boolean =
    com.music.spotui.ui.look.LocalLook.current == com.music.spotui.data.preferences.Look.IMMERSIVE
