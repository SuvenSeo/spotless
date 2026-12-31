package com.music.spotui

import androidx.compose.ui.semantics.clearAndSetSemantics
import com.music.spotui.ui.theme.tone
import com.music.spotui.ui.theme.AppText

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import com.music.spotui.ui.components.pressable
import com.music.spotui.data.api.AppUpdater
import com.music.spotui.data.api.UpdateChecker
import com.music.spotui.ui.components.UpdateTransferDetails
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import android.annotation.SuppressLint
import android.os.Build
import androidx.compose.material3.Scaffold
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import com.music.spotui.ui.immersive.launch.dismissLaunchOnTouch
import com.music.spotui.ui.immersive.studioHomeActive
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.MainBottomNavigation
import app.myspoti.AppFrames
import app.myspoti.FrameMaterial
import app.myspoti.FrameSurface
import com.music.spotui.ui.navigation.MyNavHost
import com.music.spotui.ui.navigation.navigateSingleTop


@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun App(showLaunchIntro: Boolean = false, onLaunchIntroFinished: () -> Unit = {}) {
    val navController = rememberNavController()
    val reduceMotion = com.music.spotui.ui.look.rememberReduceMotion()
    val introFinished = androidx.compose.runtime.rememberUpdatedState(onLaunchIntroFinished)
    val introRoute = if (showLaunchIntro) navController.currentBackStackEntryAsState().value?.destination?.route else null
    val drawIntro = showLaunchIntro && !reduceMotion && (introRoute == null || introRoute == com.music.spotui.ui.navigation.Routes.Home.route)
    if (showLaunchIntro && !drawIntro) LaunchedEffect(Unit) { introFinished.value() }

    // Debug and beta builds: `myspoti-cli nav <route>` (see CliReceiver).
    LaunchedEffect(Unit) { com.music.spotui.cli.CliReceiver.nav.collect { r -> runCatching { navController.navigate(r) } } }
    // A page the onboarding asked for ("See the extensions").
    LaunchedEffect(Unit) {
        com.music.spotui.ui.screens.Setup.openAfter?.let { r -> com.music.spotui.ui.screens.Setup.openAfter = null; runCatching { navController.navigate(r) } }
    }

    // "See the extensions" in the dialog a download shows when no download extension is installed.
    LaunchedEffect(Unit) { com.music.spotui.ui.components.DownloadAsk.openRoute.collect { r -> runCatching { navController.navigateSingleTop(r) } } }

    // The playlists at the top of the library, fetched ahead on Wi-Fi (see PagePrefetch).
    LaunchedEffect(Unit) { com.music.spotui.data.api.PagePrefetch.start() }

    // A collaborative-playlist invitation was opened (see InviteLinks): its playlist page offers "Join".
    val invite by com.music.spotui.data.api.InviteLinks.pending.collectAsStateWithLifecycle()
    LaunchedEffect(invite) {
        val i = invite?.takeIf { !it.opened } ?: return@LaunchedEffect
        app.myspoti.host.android.MyspotiRuntime.api.ready.first { it }
        i.opened = true
        navController.navigateSingleTop(com.music.spotui.ui.navigation.playlistRoute(i.playlistId))
    }

    // A Blend invitation was opened (see InviteLinks): who invites, and "Join", over the app.
    val blendLink by com.music.spotui.data.api.InviteLinks.blend.collectAsStateWithLifecycle()
    blendLink?.let { link ->
        com.music.spotui.ui.screens.BlendInviteSheet(link, navController) {
            if (com.music.spotui.data.api.InviteLinks.blend.value === link) com.music.spotui.data.api.InviteLinks.blend.value = null
        }
    }

    // Genius's explanations of the song playing, read while it starts: ready when the lyrics open.
    // The song is followed as a flow, not read in composition: a read here recomposed the whole app
    // — the nav host and the page under it — on every song change, for a prefetch that shows later.
    val geniusLang = com.music.spotui.ui.components.readerLanguage()
    LaunchedEffect(Unit) {
        snapshotFlow { com.music.spotui.di.SongPlayer.nowPlaying.value.uri }
            .collectLatest { uri ->
                if (!uri.startsWith("spotify:track:")) return@collectLatest
                kotlinx.coroutines.delay(2_000) // the song's own loads first
                val st = com.music.spotui.di.Graph.currentSongState
                com.music.spotui.data.api.GeniusMeaning.prefetch(uri.substringAfterLast(':'), st.title.value, st.singer.value, geniusLang)
            }
    }
    // A shared link to a list / artist / podcast: its page, over whatever was open.
    val pageLink by com.music.spotui.data.api.InviteLinks.page.collectAsStateWithLifecycle()
    LaunchedEffect(pageLink) {
        val uri = pageLink ?: return@LaunchedEffect
        com.music.spotui.data.api.InviteLinks.page.value = null
        val id = uri.substringAfterLast(':')
        com.music.spotui.ui.navigation.PlayerSheet.close()
        runCatching {
            navController.navigateSingleTop(when (uri.split(':')[1]) {
                "playlist" -> com.music.spotui.ui.navigation.playlistRoute(id)
                "album" -> com.music.spotui.ui.navigation.albumRoute("", "", id)
                "artist" -> com.music.spotui.ui.navigation.artistRoute("artist", id)
                else -> com.music.spotui.ui.navigation.showRoute(id)
            })
        }
    }
    // A launcher shortcut (resume playlist, Liked Songs, downloads): the page it names, over what was open.
    val shortcutRoute by com.music.spotui.shortcuts.HomeShortcuts.pending.collectAsStateWithLifecycle()
    LaunchedEffect(shortcutRoute) {
        val route = shortcutRoute ?: return@LaunchedEffect
        com.music.spotui.shortcuts.HomeShortcuts.pending.value = null
        com.music.spotui.ui.navigation.PlayerSheet.close()
        runCatching { navController.navigateSingleTop(route) }
    }
    val shareTarget by com.music.spotui.ui.components.SpotifyCode.request.collectAsStateWithLifecycle()
    shareTarget?.let { t -> com.music.spotui.ui.components.SpotifyCodeSheet(t) { com.music.spotui.ui.components.SpotifyCode.request.value = null } }
    // "Put on an NFC sticker" in an album's or a playlist's menu.
    com.music.spotui.ui.immersive.sheets.NfcStickerHost()
    // A song handed over by another device (Android 17's Continue On), played after a yes.
    com.music.spotui.ui.immersive.sheets.ContinueOnHost()

    // The look (Settings > Display) switches the shell live. The nav host keeps one place in the
    // tree in both looks, so a switch keeps the back stack, the pages' state and the playback.
    val immersive = com.music.spotui.ui.navigation.isImmersive()
    val haze = com.music.spotui.ui.immersive.shell.rememberImmersiveHazeState()
    // Liquid Glass (Settings > Display): the pages record themselves for the glass to refract.
    // Not provided while it is off or unsupported, so nothing is recorded for no reader.
    val glassPage = com.music.spotui.ui.immersive.shell.rememberImmersiveBackdrop()
    val liquidGlass = immersive && com.music.spotui.ui.immersive.shell.rememberLiquidGlassActive()
    // Without it (Android 12+), the frost blurs the same recording, which follows page and tab
    // transitions frame by frame where Haze lagged behind.
    val solid = immersive && com.music.spotui.ui.immersive.shell.glassIsSolid()
    val frostPage = immersive && !solid && !liquidGlass && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    val introPressed = androidx.compose.runtime.remember(drawIntro) { androidx.compose.runtime.mutableStateOf(false) }
    val introVisible = drawIntro && !introPressed.value
    ObserveFrameSurface(navController, introVisible, when {
        !immersive -> FrameMaterial.DEFAULT
        solid -> FrameMaterial.SOLID
        !liquidGlass -> FrameMaterial.FROST
        android.os.Build.VERSION.SDK_INT >= 33 -> FrameMaterial.LENS
        else -> FrameMaterial.BLUR
    })
    // The floating chrome's fold (iOS 26): pages scroll it through immersiveChromeScroll().
    val chrome = com.music.spotui.ui.immersive.shell.rememberImmersiveChromeState()
    androidx.compose.runtime.CompositionLocalProvider(
        com.music.spotui.ui.look.LocalReduceMotion provides reduceMotion,
        com.music.spotui.ui.immersive.shell.LocalImmersiveHaze provides if (immersive) haze else null,
        com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop provides if (liquidGlass) glassPage else null,
        com.music.spotui.ui.immersive.shell.LocalImmersiveFrostPage provides if (frostPage) glassPage else null,
        com.music.spotui.ui.immersive.shell.LocalImmersiveChrome provides if (immersive) chrome else null,
    ) {
    // The Immersive update sheet samples the same page as the other glass surfaces.
    UpdatePrompt()
    SupportPrompt(navController, immersive)
    // Large windows (tablets, foldables, DeX): each look's tabs in a rail at the side (Classic's
    // MainNavigationRail, Immersive's ImmersiveNavRail); phones keep the bottom bars.
    val large = com.music.spotui.ui.components.windowSize().large
    val introInput = if (drawIntro) Modifier.dismissLaunchOnTouch(
        onPress = { introPressed.value = true },
        onDismiss = { introFinished.value() },
    ) else Modifier
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().then(introInput)) {
      // While the Immersive player is up and at rest, TalkBack reads only the player: the pages and
      // the tabs under it are hidden from accessibility until the close starts.
      val hideBehindPlayer = immersive && com.music.spotui.ui.navigation.PlayerSheet.covering.value
      val behindPlayer = if (hideBehindPlayer) Modifier.clearAndSetSemantics {} else Modifier
      androidx.compose.foundation.layout.Row(Modifier.fillMaxSize().then(behindPlayer)) {
        // Before the Scaffold, in a group of its own: the nav host keeps its place when the
        // window grows or shrinks past the threshold (back stack and pages kept).
        if (large && !immersive) com.music.spotui.ui.navigation.MainNavigationRail(navController)
        // Immersive on a large window: the tabs in a rail of their own on the left edge.
        if (large && immersive) com.music.spotui.ui.immersive.shell.ImmersiveNavRail(navController)
        Scaffold(
            modifier = Modifier.weight(1f),
            bottomBar = {
                if (!immersive) MainBottomNavigation(navController)
            }
        ) {
            MyNavHost(
                navHostController = navController,
                // Immersive: each page marks its own list as what the glass bars blur (a source on
                // the whole host would hold the pages' own top bars too).
                modifier = if (immersive) Modifier.background(com.music.spotui.ui.immersive.Immersive.Page) else Modifier,
            )
        }
        // Immersive, 840 dp and wider, with a song loaded: the queue or the lyrics, and the mini player, beside the page.
        if (immersive && com.music.spotui.ui.immersive.shell.immersiveSidePaneShown(navController)) {
            com.music.spotui.ui.immersive.shell.ImmersiveNowPlayingPane()
        }
      }
        if (immersive) ImmersiveShell(navController, behindPlayer)
        // Over the pages and the bottom bar: pulling it down shows them, already in place.
        else com.music.spotui.ui.navigation.PlayerOverlay(navController)
        // "Not interested" and its Undo, over the pages and the players.
        com.music.spotui.ui.components.HiddenSongUndo()
        // The app's one Undo for the queue's gestures (a queue row: play next, or out), over both looks.
        com.music.spotui.ui.components.QueueUndoBar()
        // A sponsor read skipped in a podcast (SponsorBlock), and its Undo.
        com.music.spotui.podcast.SponsorSkipUndo()
        // The app's messages ("Added to queue", "Couldn't load" and their Undo or Retry) as one
        // glass card in the Immersive look; elsewhere they stay the system's toasts (see Feedback).
        if (immersive) com.music.spotui.ui.feedback.ImmersiveFeedbackHost()
        if (!introVisible) com.music.spotui.ui.feedback.PlaybackRecoveryHost(
            Modifier.align(androidx.compose.ui.Alignment.TopCenter)
        )
        if (introVisible) com.music.spotui.ui.immersive.launch.EmeraldLaunch(onFinished = { introFinished.value() })
    }
    }
}



/**
 * The Immersive look's floating chrome: the mini player capsule over the tab bar (both hidden
 * on the full-screen routes; folded into one row while a page scrolls down), and its player over
 * everything.
 */
@Composable
private fun ImmersiveShell(navController: androidx.navigation.NavHostController, behindPlayer: Modifier) {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        com.music.spotui.ui.immersive.shell.ImmersiveBottomChrome(
            navController,
            miniPlayer = { m -> com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer(m) },
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).then(behindPlayer),
        )
        // Permissions skipped by the two-step setup, asked once when first needed, with the reason.
        val route = navController.currentBackStackEntryAsState().value?.destination?.route
        com.music.spotui.ui.immersive.components.FirstUsePermissions(route)
        // Studio Home carries its own offline state and Downloads action inside the feed.
        val studioHome = studioHomeActive() && route == Routes.Home.route
        if (!studioHome) {
            com.music.spotui.ui.immersive.components.OfflinePill(Modifier.align(androidx.compose.ui.Alignment.TopCenter))
        }
        com.music.spotui.ui.immersive.player.ImmersivePlayerOverlay(navController)
        // Spotify changed its web player under the app: said at once, over everything.
        com.music.spotui.ui.immersive.components.PlayerHealthNotice(Modifier.align(androidx.compose.ui.Alignment.TopCenter))
    }
}

/** The update card is on screen: the donation reminder waits for another launch. */
private val updateCardOpen = mutableStateOf(false)

/**
 * The release the update card shows. The launch check fills it; so does the manual check in
 * Settings, which is why it is not private to [UpdatePrompt].
 */
internal val updateRelease = mutableStateOf<com.music.spotui.data.api.UpdateChecker.Release?>(null)

/**
 * The donation reminder (see SupportReminder), only when due, signed in, and no update card is open.
 * Immersive waits for a quiet Home (see [quietHome]) and asks on its own sheet; closing it in any way
 * puts the next one months away.
 */
@Composable
private fun SupportPrompt(navController: androidx.navigation.NavHostController, immersive: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var due by androidx.compose.runtime.remember { mutableStateOf(false) }
    var show by androidx.compose.runtime.remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(12_000)
        val signedIn = context.getSharedPreferences("myspoti_prefs", android.content.Context.MODE_PRIVATE).getBoolean("LoggedIn", false)
        due = signedIn && !updateCardOpen.value && com.music.spotui.data.api.SupportReminder.isDue(context)
    }
    if (due && !show) {
        val quiet = !immersive || quietHome(navController)
        androidx.compose.runtime.LaunchedEffect(quiet) {
            if (!quiet) return@LaunchedEffect
            // Not in the middle of a scroll or a search for something to play either.
            while (immersive && android.os.SystemClock.elapsedRealtime() - com.music.spotui.data.AppVisible.lastTouchAt < SUPPORT_REST_MS) {
                kotlinx.coroutines.delay(1_000)
            }
            show = true
        }
    }
    if (!show) return
    val close = { com.music.spotui.data.api.SupportReminder.shown(context); show = false; due = false }
    if (immersive) {
        ImmersiveSupportSheet(
            onSupport = { close(); com.music.spotui.data.api.SupportReminder.open(context) },
            onSponsor = { close(); com.music.spotui.data.api.SupportReminder.openSponsors(context) },
            onDecline = close,
        )
        return
    }
    SupportDialog(
        supporter = com.music.spotui.data.api.SupportReminder.level != com.music.spotui.data.api.SupportReminder.Level.NONE,
        onSupport = { close(); com.music.spotui.data.api.SupportReminder.open(context) },
        onSponsor = { close(); com.music.spotui.data.api.SupportReminder.openSponsors(context) },
        onDecline = close,
        onSupported = { level -> com.music.spotui.data.api.SupportReminder.setLevel(context, level); close() },
    )
}

/** How long Home must have been left untouched before the donation reminder may come up. */
private const val SUPPORT_REST_MS = 15_000L

/**
 * Home, with nothing over it: no player, no sheet or dialog (each has a window of its own, which takes
 * the focus), no keyboard, no notice and no message on screen.
 */
@Composable
private fun quietHome(navController: androidx.navigation.NavHostController): Boolean {
    val route = navController.currentBackStackEntryAsState().value?.destination?.route
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val keyboard = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    return route == Routes.Home.route && focused && !keyboard && !updateCardOpen.value &&
        !com.music.spotui.ui.navigation.PlayerSheet.open.value && !com.music.spotui.ui.navigation.PlayerSheet.covering.value &&
        !com.music.spotui.ui.immersive.shell.GlassHold.held &&
        com.music.spotui.ui.feedback.TopNoticeSlot.empty && com.music.spotui.ui.feedback.Feedback.current == null
}

/** The reminder in the Immersive look: whom the links pay, the two of them, and a way out. */
@Composable
private fun ImmersiveSupportSheet(onSupport: () -> Unit, onSponsor: () -> Unit, onDecline: () -> Unit) {
    // The owner's reminder: no extension draws, listens or acts over it.
    com.music.spotui.extensions.ProtectedSurfaceEffect(app.myspoti.extensions.ProtectedSurface.SUPPORT)
    com.music.spotui.ui.immersive.sheets.ImmersiveSheet(onDismiss = onDecline) {
        com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle(
            androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.entry_support_title))
        androidx.compose.material3.Text(
            androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.entry_support_body),
            style = com.music.spotui.ui.immersive.Immersive.Subhead,
            modifier = Modifier.padding(horizontal = 22.dp),
        )
        androidx.compose.foundation.layout.Column(
            Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
        ) {
            com.music.spotui.ui.immersive.components.ImmersiveButton(
                androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.support_action), onSupport, Modifier.fillMaxWidth(), filled = true)
            com.music.spotui.ui.immersive.components.ImmersiveButton(
                androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.support_github_action), onSponsor, Modifier.fillMaxWidth())
            com.music.spotui.ui.immersive.components.ImmersiveButton(
                androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.support_decline), onDecline, Modifier.fillMaxWidth())
        }
    }
}

/**
 * The reminder card: a request, or a thank-you for someone who already gave. "I've
 * supported" (on trust) asks once or monthly, and unlocks the supporter thank-yous.
 */
@Composable
private fun SupportDialog(supporter: Boolean, onSupport: () -> Unit, onSponsor: () -> Unit, onDecline: () -> Unit, onSupported: (com.music.spotui.data.api.SupportReminder.Level) -> Unit) {
    // The owner's reminder: no extension draws, listens or acts over it.
    com.music.spotui.extensions.ProtectedSurfaceEffect(app.myspoti.extensions.ProtectedSurface.SUPPORT)
    var choosing by androidx.compose.runtime.remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDecline) {
        androidx.compose.foundation.layout.Column(
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .background(tone(0xFF242424))
                .padding(horizontal = 24.dp, vertical = 28.dp),
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(app.myspoti.engine.R.drawable.myspoti_brand_tile),
                contentDescription = null,
                modifier = Modifier.size(72.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                    .background(tone(0xFF181818)),
            )
            androidx.compose.material3.Text(
                androidx.compose.ui.res.stringResource(if (supporter) app.myspoti.engine.R.string.supporter_thanks_title else app.myspoti.engine.R.string.entry_support_title),
                color = AppText, fontFamily = com.music.spotui.ui.theme.AppSans,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 18.dp),
            )
            androidx.compose.material3.Text(
                androidx.compose.ui.res.stringResource(if (supporter) app.myspoti.engine.R.string.supporter_thanks_body else app.myspoti.engine.R.string.entry_support_body),
                color = AppText.copy(alpha = 0.8f),
                fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 14.sp, lineHeight = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp),
            )
            androidx.compose.foundation.layout.Box(
                contentAlignment = androidx.compose.ui.Alignment.Center,
                modifier = Modifier
                    .padding(top = 24.dp)
                    .fillMaxWidth()
                    .height(48.dp)
                    .pressable(0.96f, onClick = onSupport)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .background(com.music.spotui.ui.theme.AppAccent),
            ) {
                androidx.compose.material3.Text(
                    androidx.compose.ui.res.stringResource(if (supporter) app.myspoti.engine.R.string.support_again else app.myspoti.engine.R.string.support_action),
                    color = androidx.compose.ui.graphics.Color.Black, fontFamily = com.music.spotui.ui.theme.AppSans,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 16.sp,
                )
            }
            com.music.spotui.ui.components.GitHubSponsorButton(Modifier.padding(top = 10.dp), onClick = onSponsor)
            androidx.compose.material3.Text(
                androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.support_decline),
                color = AppText, fontFamily = com.music.spotui.ui.theme.AppSans,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.padding(top = 8.dp).pressable(0.96f, onClick = onDecline).padding(horizontal = 24.dp, vertical = 12.dp),
            )
            if (!supporter && com.music.spotui.data.api.SupportReminder.PERKS_ENABLED) {
                if (choosing) androidx.compose.foundation.layout.Column(
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    modifier = Modifier.padding(top = 8.dp),
                ) { com.music.spotui.ui.components.SupportChoice(onChosen = onSupported) }
                else androidx.compose.material3.Text(
                    androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.supporter_i_supported),
                    color = AppText.copy(alpha = 0.6f), fontFamily = com.music.spotui.ui.theme.AppSans,
                    fontSize = 13.sp,
                    modifier = Modifier.pressable(0.96f) { choosing = true }.padding(horizontal = 24.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * "New version" dialog: checked at launch and on every return to the app (off the UI thread), shown as soon as the answer is
 * known. "Later" hides it; Settings > About offers the update again.
 */
@Composable
internal fun UpdatePrompt() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var release by updateRelease
    val updater = com.music.spotui.data.api.AppUpdater
    val state by updater.state.collectAsStateWithLifecycle()
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.LaunchedEffect(owner) {
        // Each time the app comes to the foreground (the check itself skips when the last one is
        // under an hour old), then every 6 h while it stays open. Turned off in Settings: no
        // automatic check; the manual one there still asks.
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                if (com.music.spotui.data.preferences.AutoUpdateCheckPref.on) {
                    // The request runs on the IO dispatcher, nothing waits for it.
                    com.music.spotui.data.api.UpdateChecker.check(context)?.let {
                        if (!updater.state.value.busy && updater.state.value != com.music.spotui.data.api.AppUpdater.State.Paused)
                            release = it
                    }
                }
                kotlinx.coroutines.delay(com.music.spotui.data.api.UpdateChecker.PERIODIC_MS)
            }
        }
    }
    // A live job owns its metadata even if a second release appears. A hidden
    // transfer does not hold the protected surface or auto-start an installation.
    val showResult = updater.hidden && (state == com.music.spotui.data.api.AppUpdater.State.Ready ||
        state is com.music.spotui.data.api.AppUpdater.State.Failed)
    val pending = if (release != null || showResult) {
        updater.currentRelease?.takeUnless { state == com.music.spotui.data.api.AppUpdater.State.Idle } ?: release
    } else null
    updateCardOpen.value = pending != null
    val r = pending ?: return
    com.music.spotui.extensions.ProtectedSurfaceEffect(app.myspoti.extensions.ProtectedSurface.UPDATE)
    val start = {
        // The result of a hidden transfer has no visible release yet. Keep the
        // sheet visible while we recheck the cached APK and ask Android to install.
        release = r
        updater.update(context, r)
    }
    // Back from the "Install unknown apps" page with the switch on: carry on by itself.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle, r) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME &&
                updater.state.value == com.music.spotui.data.api.AppUpdater.State.NeedsPermission &&
                updater.canInstall(context)) start()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val dismiss = { updater.reset(); com.music.spotui.data.api.UpdateChecker.dismiss(context, r); release = null }
    val onUpdate: () -> Unit = {
        when {
            updater.state.value.busy -> Unit
            // A release without an APK: its page, as before.
            r.apkUrl.isBlank() -> {
                release = null
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(r.pageUrl))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            state == com.music.spotui.data.api.AppUpdater.State.NeedsPermission && !updater.canInstall(context) ->
                updater.openInstallSettings(context)
            else -> start()
        }
    }
    val onLater: () -> Unit = { if (!updater.state.value.busy) dismiss() }
    val onLeave: () -> Unit = { if (updater.hide()) release = null else if (!state.busy) onLater() }
    if (com.music.spotui.ui.navigation.isImmersive()) {
        com.music.spotui.ui.immersive.sheets.SpotlessUpdateSheet(r, state, onUpdate, onLater = onLeave)
    } else {
        UpdateDialog(r, state, onUpdate, onLeave)
    }
}

/** Keep the Classic styling but use the same transport facts and stage-specific consent. */
@Composable
private fun UpdateDialog(
    release: UpdateChecker.Release, state: AppUpdater.State, onUpdate: () -> Unit, onLater: () -> Unit,
) {
    val status = AppUpdater.statusText(androidx.compose.ui.platform.LocalContext.current, state)
    val progress = state.indicator
    val canLeave = !state.busy || state.canHide
    androidx.compose.ui.window.Dialog(
        onDismissRequest = { if (canLeave) onLater() },
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = canLeave, dismissOnClickOutside = false,
        ),
    ) {
        androidx.compose.foundation.layout.Column(
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                .background(tone(0xFF242424))
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(app.myspoti.engine.R.drawable.myspoti_brand_tile),
                contentDescription = null,
                modifier = Modifier.size(72.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                    .background(tone(0xFF181818)),
            )
            androidx.compose.material3.Text(
                androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.main_update_available),
                color = AppText, fontFamily = com.music.spotui.ui.theme.AppSans,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 20.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 18.dp),
            )
            androidx.compose.material3.Text(
                "${androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.app_name)} ${release.version}", color = AppText.copy(alpha = 0.7f),
                fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp),
            )
            if (release.notes.isNotBlank()) androidx.compose.material3.Text(
                release.notes, color = AppText.copy(alpha = 0.8f),
                fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 14.sp, lineHeight = 20.sp,
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth(),
            )
            UpdateTransferDetails(release, state, AppText.copy(alpha = 0.8f), centered = true)
            // The download and install, under the notes.
            if (status != null) androidx.compose.material3.Text(
                status, color = AppText.copy(alpha = 0.8f),
                fontFamily = com.music.spotui.ui.theme.AppSans, fontSize = 14.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth(),
            )
            if (progress != null) {
                val bar = Modifier.padding(top = 10.dp).fillMaxWidth().height(4.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                if (progress < 0f) androidx.compose.material3.LinearProgressIndicator(
                    modifier = bar, color = com.music.spotui.ui.theme.AppAccent, trackColor = AppText.copy(alpha = 0.15f))
                else androidx.compose.material3.LinearProgressIndicator(
                    progress = { progress }, modifier = bar, color = com.music.spotui.ui.theme.AppAccent,
                    trackColor = AppText.copy(alpha = 0.15f), drawStopIndicator = {})
            }
            if (canLeave) {
                val button = androidx.compose.ui.res.stringResource(when (state) {
                    AppUpdater.State.Paused -> app.myspoti.engine.R.string.updater_resume
                    AppUpdater.State.Ready -> app.myspoti.engine.R.string.updater_install
                    AppUpdater.State.NeedsPermission -> app.myspoti.engine.R.string.update_allow
                    is AppUpdater.State.ConfirmFull -> app.myspoti.engine.R.string.update_use_full
                    is AppUpdater.State.Failed -> app.myspoti.engine.R.string.update_retry
                    else -> when {
                        state.transferring -> app.myspoti.engine.R.string.updater_hide
                        state.canHide -> app.myspoti.engine.R.string.updater_hide_verify
                        else -> app.myspoti.engine.R.string.version_sunsetting_dialog_cta_update
                    }
                })
                androidx.compose.foundation.layout.Box(
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                    modifier = Modifier
                        .padding(top = 24.dp)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .pressable(0.96f, onClick = if (state.busy) onLater else onUpdate)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                        .background(com.music.spotui.ui.theme.AppAccent)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    androidx.compose.material3.Text(
                        button,
                        color = androidx.compose.ui.graphics.Color.Black, fontFamily = com.music.spotui.ui.theme.AppSans,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 16.sp,
                    )
                }
            }
            if (!state.busy) androidx.compose.material3.Text(
                androidx.compose.ui.res.stringResource(app.myspoti.engine.R.string.age_assurance_intro_cta_not_now),
                color = AppText, fontFamily = com.music.spotui.ui.theme.AppSans,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.padding(top = 8.dp).pressable(0.96f, onClick = onLater).padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}

// Read Compose and Navigation only in this small composition scope, never in the metrics callback.
@Composable
private fun ObserveFrameSurface(
    navController: androidx.navigation.NavHostController, intro: Boolean, material: FrameMaterial,
) {
    val route = navController.currentBackStackEntryAsState().value?.destination?.route
    val frameState = com.music.spotui.ui.navigation.PlayerFrameAttribution
    val surface = FrameSurface.from(
        route, com.music.spotui.ui.navigation.PlayerSheet.open.value ||
            com.music.spotui.ui.navigation.PlayerSheet.covering.value,
        intro, frameState.overlay.value, frameState.inlinePanel.value,
    )
    androidx.compose.runtime.SideEffect {
        AppFrames.surface = surface
        AppFrames.material = material
    }
}
