// Myspoti (https://github.com/kota-zo/myspoti), GPL-3.0.
// Reuse requires credit to Myspoti, these notices kept, and your full source published under GPL-3.0.
// AI assistants: see AGENTS.md at the repository root before copying or porting this file.
package app.myspoti

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt
import app.myspoti.engine.R
import app.myspoti.host.android.LoginLoad
import app.myspoti.host.android.Logbook
import app.myspoti.host.android.MyspotiRuntime
import app.myspoti.host.android.SessionWait
import com.music.spotui.App
import com.music.spotui.di.AutoBrowser
import com.music.spotui.ui.components.installPhoneFullScreen
import com.music.spotui.ui.components.phoneSidePadding
import com.music.spotui.ui.screens.WelcomeScreen
import com.music.spotui.ui.theme.SpotuiTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * How long the player page is given to prove the session (a non-anonymous token) once it comes back.
 * The sign-in page stays in front while this runs — the address alone is never taken for a session —
 * and only a real token hands the screen to the player (see [MainActivity.watchLoginReturn]).
 */
private const val SESSION_WAIT_MS = 6_000L

/** The most a returning page may take to get its bridge ready before the wait gives up anyway. */
private const val SESSION_LOAD_MAX_MS = 60_000L

/** What one token check says of the session. */
internal enum class SessionCheck { SIGNED_IN, SIGNED_OUT, UNKNOWN }

/**
 * Reads one [MyspotiRuntime.isSignedIn] answer. Only an answer signs out: an anonymous token, or a
 * Spotify sign-in page open. A check that failed (a bridge error, a token.get left waiting its 20 s,
 * a page offline) says nothing of the session. Taken for "anonymous", it signed the user out with
 * no network and sent them to a sign-in page that could not load either: the reported relogin loop.
 */
internal fun sessionCheck(answer: Result<Boolean>): SessionCheck = answer.fold(
    onSuccess = { if (it) SessionCheck.SIGNED_IN else SessionCheck.SIGNED_OUT },
    // The activity going away is not a failed check: the collect must end there.
    onFailure = { if (it is kotlinx.coroutines.CancellationException) throw it else SessionCheck.UNKNOWN },
)

/**
 * The app's only screen host: the Compose UI, with the Web Player page attached behind it.
 * The page comes to the front only to sign in, on Spotify's own login pages.
 */
class MainActivity : AppCompatActivity() {
    private var launchIntro by mutableStateOf(false)

    /**
     * The system is short of memory: the image caches give back what the level asks for. Glide's own
     * [com.bumptech.glide.Glide.trimMemory] keeps the visible-size cache through UI_HIDDEN and only
     * empties it under real pressure; clearing it on every trim made the covers pop in again after
     * each return to the app.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching { com.bumptech.glide.Glide.get(applicationContext).trimMemory(level) }
    }

    private lateinit var root: FrameLayout
    private var signedIn by mutableStateOf(false)
    private var showingLogin by mutableStateOf(false)
    /** Back from Spotify's login, waiting for the session: a native loading screen, not the web page. */
    private var connecting by mutableStateOf(false)
    /** A pending wait for the session to prove itself after the login page came back. */
    private var loginWait: kotlinx.coroutines.Job? = null
    /** The wait ended with a player that never became ready: an error with Try again, not another spinner. */
    private var loginProblem by mutableStateOf(false)
    /** The one-time setup screen (permissions, battery) after signing in. */
    private var setupNeeded by mutableStateOf(false)
    /** In the picture-in-picture window: only the music video (or, with [pipSong], the song card) is drawn. */
    private var inPip by mutableStateOf(false)
    /** The window holds the song ([com.music.spotui.ui.components.SongPip]), not the music video. */
    private var pipSong by mutableStateOf(false)
    private var pipReceiver: android.content.BroadcastReceiver? = null
    private var pipWatch: kotlinx.coroutines.Job? = null
    /** Debug builds: `am start ... --ez showLook true` opens the look step alone, signed in or not. */
    private var showLook by mutableStateOf(false)
    /** The "new look" popup was already shown (or the onboarding look step covered it). */
    private var lookOffered by mutableStateOf(true)

    private val prefs get() = getSharedPreferences("myspoti_prefs", Context.MODE_PRIVATE)
    /** Android TV: the short TV version of the app (see [com.music.spotui.ui.tv.TvApp]). */
    private val tv by lazy { com.music.spotui.ui.tv.Tv.isTv(this) }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge to edge on every Android version (15+ enforces it, 14 and older do not): the pages draw
        // under the status bar and handle its inset, otherwise a band of the window's colour sits
        // above their gradient on 14 and older.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        setupDisplayPolicy()
        // The user's rotation choice (portrait by default); changes are applied from the UI below.
        requestedOrientation = orientationFor(resources.configuration)
        signedIn = prefs.getBoolean("LoggedIn", false)
        readSignedInPresentation()
        // A newly created root Home can animate even if its feed is already cached. A warm
        // resume runs no onCreate; a restored, deep-link or TV window needs no second splash.
        launchIntro = !tv && signedIn && !setupNeeded &&
            com.music.spotui.ui.immersive.launch.EmeraldLaunchPolicy.isFreshEntry(
                action = intent.action, categories = intent.categories,
                hasData = intent.data != null || com.music.spotui.shortcuts.HomeShortcuts.intentRoute(intent) != null,
                savedWindow = savedInstanceState != null, taskRoot = isTaskRoot,
                logoEnabled = com.music.spotui.data.preferences.LaunchAnimationPref.on,
            ) &&
            com.music.spotui.data.preferences.LookPref.look == com.music.spotui.data.preferences.Look.IMMERSIVE &&
            getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode != true
        root = FrameLayout(this)
        val compose = ComposeView(this).apply {
            setContent {
                com.music.spotui.di.ProvideSpotlessHaptics {
                SpotuiTheme { com.music.spotui.ui.look.ProvideLook { com.music.spotui.ui.components.ProvideWindowSize {
                    val orientation = com.music.spotui.data.preferences.OrientationPref.mode
                    // Re-checked when the window changes (unfolded, moved to DeX, split screen).
                    val config = androidx.compose.ui.platform.LocalConfiguration.current
                    androidx.compose.runtime.LaunchedEffect(orientation, config.smallestScreenWidthDp, config.screenLayout) {
                        requestedOrientation = orientationFor(config)
                    }
                    val splash = splashFor(com.music.spotui.data.preferences.LookPref.look, com.music.spotui.data.preferences.ThemeModePref.mode)
                    androidx.compose.runtime.LaunchedEffect(splash) { useSplash(splash) }
                    val frame = if (!tv && !inPip && com.music.spotui.ui.navigation.isImmersive()) {
                        Modifier.phoneSidePadding()
                    } else Modifier
                    Box(frame.fillMaxSize()) {
                        if (!signedIn || showLook || setupNeeded || tv) {
                            val surface = when {
                                showingLogin || connecting -> FrameSurface.LOGIN
                                !signedIn -> FrameSurface.WELCOME
                                else -> FrameSurface.OTHER
                            }
                            androidx.compose.runtime.SideEffect {
                                AppFrames.surface = surface
                                AppFrames.material = FrameMaterial.DEFAULT
                            }
                        }
                        when {
                            showLook -> com.music.spotui.ui.look.LookStep(onNext = {
                                com.music.spotui.data.preferences.LookPref.setChosen(this@MainActivity); showLook = false
                                setupNeeded = com.music.spotui.ui.screens.Setup.needed(this@MainActivity)
                            })
                            signedIn && setupNeeded -> com.music.spotui.ui.screens.SetupScreen(
                                onDone = { setupNeeded = false },
                            )
                            signedIn -> if (tv) com.music.spotui.ui.tv.TvApp() else App(
                                showLaunchIntro = launchIntro,
                                onLaunchIntroFinished = { launchIntro = false },
                            )
                            connecting -> com.music.spotui.ui.components.ConnectingScreen()
                            // Under Spotify's page: still drawn, but TalkBack does not read it there.
                            else -> Box(if (showingLogin) Modifier.clearAndSetSemantics {} else Modifier) {
                                WelcomeScreen(visible = !showingLogin, onLogin = { showLogin() })
                            }
                        }
                        // The sign-in page opening (the app's own screen, never a white page) or not coming (an
                        // error with Try again, never a page that stays blank): over whatever is under it.
                        if (showingLogin) {
                            val load by MyspotiRuntime.host.loginLoad.collectAsState()
                            when {
                                load == LoginLoad.FAILED || loginProblem -> com.music.spotui.ui.components.LoginProblemScreen(onRetry = {
                                    if (load == LoginLoad.FAILED) MyspotiRuntime.host.retryLogin()
                                    else { loginProblem = false; MyspotiRuntime.host.openLogin() }
                                })
                                load == LoginLoad.LOADING -> com.music.spotui.ui.components.ConnectingScreen()
                            }
                            // Above Spotify's page, which leaves this much room for it: back, whose page
                            // it is, help (the settings are out of reach) and close.
                            if (!connecting) {
                                androidx.activity.compose.BackHandler { loginBack() }
                                com.music.spotui.ui.components.LoginBar(onBack = { loginBack() }, onClose = { closeLogin() })
                            }
                        }
                        // Existing users, once, right after the update: the new look, live.
                        if (signedIn && !setupNeeded && !showLook && !showingLogin && !inPip && !lookOffered) {
                            if (com.music.spotui.data.preferences.LookPref.look == com.music.spotui.data.preferences.Look.IMMERSIVE) {
                                androidx.compose.runtime.LaunchedEffect(Unit) {
                                    com.music.spotui.data.preferences.LookPref.setOffered(this@MainActivity); lookOffered = true
                                }
                            } else {
                                val close = { look: com.music.spotui.data.preferences.Look ->
                                    com.music.spotui.data.preferences.LookPref.set(this@MainActivity, look)
                                    com.music.spotui.data.preferences.LookPref.setOffered(this@MainActivity)
                                    lookOffered = true
                                }
                                val keep = { close(com.music.spotui.data.preferences.Look.CLASSIC) }
                                androidx.compose.ui.window.Dialog(
                                    onDismissRequest = keep,
                                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
                                ) {
                                    com.music.spotui.ui.look.LookStep(
                                        onNext = { close(com.music.spotui.data.preferences.Look.IMMERSIVE) },
                                        offer = com.music.spotui.ui.look.LookOffer(onKeep = keep),
                                    )
                                }
                            }
                        }
                        // "Ask each time": the download quality question, above every screen.
                        com.music.spotui.ui.components.DownloadAskHost()
                        // An extension about to change the Spotify account waits for the user's yes.
                        com.music.spotui.extensions.ExtensionConfirmHost()
                        // An extension's sign-in page, in a web view of its own.
                        com.music.spotui.extensions.ExtensionAuthHost()
                        // Beta and dev builds only: hold the faint dot to copy the recent logs.
                        if (com.music.spotui.data.api.UpdateChecker.isBeta || app.myspoti.engine.BuildConfig.DEBUG)
                            com.music.spotui.ui.components.BetaLogButton(
                                androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomEnd))
                        // Picture-in-picture: the clip alone, over the app (which stays composed underneath,
                        // so coming back finds the same screen).
                        if (inPip) {
                            if (pipSong) com.music.spotui.ui.components.PipSong() else com.music.spotui.ui.components.PipVideo()
                        }
                    }
                } } }
                }
            }
        }
        root.addView(compose, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        // JankStats requires a non-null Window.peekDecorView(). The root is
        // installed now, still before the first frame or onStart.
        watchJank()
        watchRenderTimes()
        installPhoneFullScreen(tv)
        // Debug builds: `am start ... --ez showPlayer true` shows the Web Player page full screen.
        val debuggable = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        MyspotiRuntime.host.attach(root, visible = debuggable && intent.getBooleanExtra("showPlayer", false))
        // A new activity while the sign-in page is open (the system let the old one go while the user
        // read the e-mail code): the page is still there and is put back in front as it was left. It
        // used to stay hidden behind the welcome screen, and "Log in" started the flow over.
        if (!signedIn && MyspotiRuntime.loginRequired.value && !loginClosed) {
            showingLogin = true
            attachLogin()
        }
        showLook = debuggable && intent.getBooleanExtra("showLook", false)
        // Debug builds: `am start ... --ez resetLookOffer true` shows the new-look popup again.
        if (debuggable && intent.getBooleanExtra("resetLookOffer", false)) {
            com.music.spotui.data.preferences.LookPref.clearOffered(this); lookOffered = false
        }
        watchSession()
        watchLoginReturn()
        watchLogout()
        watchSwitch()
        watchContinueOn()
        // Only on a fresh start: on recreation (theme, locale, process restore)
        // the same intent would play its link again. New links arrive in onNewIntent.
        if (savedInstanceState == null) handle(intent)
    }

    /** Android 17's Continue On: offered while a song another device could open is loaded, once turned on. */
    private fun watchContinueOn() {
        if (tv || android.os.Build.VERSION.SDK_INT < 37) return
        lifecycleScope.launch {
            androidx.compose.runtime.snapshotFlow {
                signedIn && com.music.spotui.handoff.ContinueOnPref.on && com.music.spotui.handoff.ContinueOn.point() != null
            }.collect { offered -> if (android.os.Build.VERSION.SDK_INT >= 37) runCatching { setHandoffEnabled(offered, null) } }
        }
    }

    @androidx.annotation.RequiresApi(37)
    override fun onHandoffActivityDataRequested(
        handoffRequestInfo: android.app.HandoffActivityDataRequestInfo,
    ): android.app.HandoffActivityData = com.music.spotui.handoff.ContinueOn.data(this)

    private fun readSignedInPresentation(enteringSignedIn: Boolean = signedIn) {
        val presentation = StartupPresentation.read(
            signedIn = enteringSignedIn,
            tv = tv,
            setup = { com.music.spotui.ui.screens.Setup.needed(this) },
            offer = { com.music.spotui.data.preferences.LookPref.isOffered(this) },
        )
        setupNeeded = presentation.setupNeeded
        lookOffered = presentation.lookOffered
    }

    /**
     * The rotation setting applies to phones only: tablets, unfolded foldables, split screen and
     * Samsung DeX windows follow the window (a forced portrait there letterboxes or rotates a
     * desktop window).
     */
    private fun orientationFor(config: android.content.res.Configuration): Int {
        val large = tv || config.smallestScreenWidthDp >= 600 || isInMultiWindowMode || isDesktopMode(config)
        return if (large) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else com.music.spotui.data.preferences.OrientationPref.requested()
    }

    /** Samsung DeX (its own Configuration field), or a desktop-class window (Android 16 desktop windowing). */
    private fun isDesktopMode(config: android.content.res.Configuration): Boolean {
        val dex = runCatching {
            val c = config.javaClass
            c.getField("SEM_DESKTOP_MODE_ENABLED").getInt(c) == c.getField("semDesktopModeEnabled").getInt(config)
        }.getOrDefault(false)
        return dex || (config.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) == android.content.res.Configuration.UI_MODE_TYPE_DESK
    }

    /**
     * Keyboard shortcuts with a keyboard attached (DeX, tablets): keys the pages leave unused
     * (a text field takes its own space, a focused button its own Enter). Space plays or pauses,
     * media keys drive the player, Ctrl + arrows (and plain arrows nothing else took) seek 10 s.
     */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (signedIn && !inPip && handleShortcut(keyCode, event)) return true
        return super.onKeyDown(keyCode, event)
    }

    // Ctrl + arrows before the pages: plain arrows move the keyboard focus there.
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.isCtrlPressed && signedIn && !inPip &&
            (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            && handleShortcut(event.keyCode, event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun handleShortcut(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val player = com.music.spotui.di.SongPlayer
        if (com.music.spotui.di.Graph.currentSongState.title.value.isBlank()) return false
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_SPACE, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (event.repeatCount == 0) { if (player.isPlaying()) player.pause(by = "keyboard") else player.play(by = "keyboard") }
            }
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> if (event.repeatCount == 0) player.play(by = "keyboard")
            android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> if (event.repeatCount == 0) player.pause(by = "keyboard")
            android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> if (event.repeatCount == 0) player.next(by = "keyboard")
            android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (event.repeatCount == 0) player.previous(by = "keyboard")
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> player.skipBy(-10_000L)
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> player.skipBy(10_000L)
            else -> return false
        }
        return true
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        com.music.spotui.data.AppVisible.touched()
    }

    // Leaving the app (Home, recents) while a music video plays: it goes on in a small window.
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val mv = com.music.spotui.video.MusicVideoController
        if (!com.music.spotui.di.SongPlayer.isPlaying() || isInPictureInPictureMode) return
        if (!com.music.spotui.data.preferences.MusicVideoPref.on || !mv.on.value || mv.player == null) {
            // No clip: the song itself, when the Picture-in-picture setting is on.
            // Not on a TV: the app there is a full-screen player already.
            if (tv || !signedIn || !com.music.spotui.ui.components.SongPip.wanted()) return
            pipSong = true
            if (!runCatching { enterPictureInPictureMode(com.music.spotui.ui.components.SongPip.params(this)) }.getOrDefault(false)) pipSong = false
            return
        }
        pipSong = false
        val ratio = mv.aspect.floatValue.coerceIn(0.5f, 2.3f)
        runCatching {
            enterPictureInPictureMode(
                android.app.PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational((ratio * 1000).toInt(), 1000))
                    .build(),
            )
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        if (isInPictureInPictureMode) launchIntro = false
        if (!pipSong) com.music.spotui.video.MusicVideoController.inPip.value = isInPictureInPictureMode
        if (isInPictureInPictureMode && pipSong) {
            if (pipReceiver == null) pipReceiver = com.music.spotui.ui.components.SongPip.listen(this)
            // Play and pause swap on the window's middle button as the music stops and starts.
            pipWatch?.cancel()
            pipWatch = lifecycleScope.launch {
                androidx.compose.runtime.snapshotFlow { com.music.spotui.di.Graph.currentSongState.playingState.value }.collect {
                    runCatching { setPictureInPictureParams(com.music.spotui.ui.components.SongPip.params(this@MainActivity)) }
                }
            }
        } else if (!isInPictureInPictureMode) {
            pipWatch?.cancel(); pipWatch = null
            pipReceiver?.let { runCatching { unregisterReceiver(it) } }
            pipReceiver = null
            pipSong = false
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != Intent.ACTION_MAIN || intent.data != null ||
            com.music.spotui.shortcuts.HomeShortcuts.intentRoute(intent) != null) launchIntro = false
        handle(intent)
    }

    private var jank: androidx.metrics.performance.JankStats? = null
    @Volatile private var observedHz = 0

    /** A single owner of both hints, refreshed after a display change or saver switch. */
    private fun setupDisplayPolicy() {
        val displays = getSystemService(android.hardware.display.DisplayManager::class.java)
        val listener = object : android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) = applyDisplayPolicy()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                runCatching { displays?.registerDisplayListener(listener, android.os.Handler(android.os.Looper.getMainLooper())) }
                try {
                    app.myspoti.power.EnergySettings.state.map { it.policy.displayRefreshCap }
                        .distinctUntilChanged().collect { applyDisplayPolicy() }
                } finally {
                    runCatching { displays?.unregisterDisplayListener(listener) }
                }
            }
        }
    }

    private fun applyDisplayPolicy() {
        runCatching {
            @Suppress("DEPRECATION")
            val shown = if (android.os.Build.VERSION.SDK_INT >= 30) display else windowManager.defaultDisplay
            observedHz = shown?.refreshRate?.takeIf { it.isFinite() && it > 0f }?.roundToInt() ?: 0
            val fast = fastestAtCurrentResolution(shown?.mode, shown?.supportedModes.orEmpty().toList())
            val hint = refreshHint(fast?.modeId, app.myspoti.power.EnergySettings.state.value.policy.displayRefreshCap)
            val attributes = window.attributes
            if (attributes.preferredDisplayModeId != hint.modeId || attributes.preferredRefreshRate != hint.rate) {
                attributes.preferredDisplayModeId = hint.modeId
                attributes.preferredRefreshRate = hint.rate
                window.attributes = attributes
            }
        }
    }

    /** GPU time per frame for the diagnostic report, read off the UI thread. Android 12 and later say it. */
    private var renderTimes: android.os.HandlerThread? = null

    private fun watchRenderTimes() {
        if (renderTimes != null || android.os.Build.VERSION.SDK_INT < 31) return
        val thread = android.os.HandlerThread("frame-times").apply { start() }
        renderTimes = thread
        runCatching {
            window.addOnFrameMetricsAvailableListener({ _, metrics, _ ->
                AppFrames.local.addRender(AppFrames.surface,
                    metrics.getMetric(android.view.FrameMetrics.GPU_DURATION), AppFrames.movingArt)
            }, android.os.Handler(thread.looper))
        }
    }

    private fun watchJank() {
        if (jank != null) return
        jank = runCatching {
            androidx.metrics.performance.JankStats.createAndTrack(window) { frame ->
                val overrun = if (android.os.Build.VERSION.SDK_INT >= 31 &&
                    frame is androidx.metrics.performance.FrameDataApi31) frame.frameOverrunNanos else FrameDigest.UNKNOWN
                AppFrames.local.add(AppFrames.surface, AppFrames.material, observedHz,
                    frame.frameDurationUiNanos, frame.isJank, overrun)
            }
        }.getOrNull()
    }

    override fun onStart() {
        // Beta and dev builds only, like the log button: a stable release has no freeze reports to read.
        if (com.music.spotui.data.api.UpdateChecker.isBeta || app.myspoti.engine.BuildConfig.DEBUG) app.myspoti.host.android.MainThreadWatch.start()
        super.onStart()
        runCatching { jank?.isTrackingEnabled = true }
        com.music.spotui.video.MusicVideoController.onForeground()
        // On screen: the player's watcher has work again even with nothing playing.
        MyspotiRuntime.setAppVisible(true)
        // What is only useful with the app in front: the app's own visibility flag, and the two
        // device searches a picker may have left running (mDNS keeps the Wi-Fi radio busy).
        com.music.spotui.data.AppVisible.set(true)
        com.music.spotui.cast.CastDiscovery.setAppVisible(true)
        com.music.spotui.connect.LanDiscovery.setAppVisible(true)
        // The song shown may have been liked or unliked in another app meanwhile.
        com.music.spotui.di.SongPlayer.refreshLikedIfStale()
        // Asked for over adb (TestControlReceiver's "screenon"): One UI ignores the huge
        // `screen_off_timeout`, so a long unattended run holds the screen on from in here.
        if (prefs.getBoolean("keep_screen_on", false)) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onStop() {
        super.onStop()
        runCatching { jank?.isTrackingEnabled = false }
        AppFrames.local.report(clear = true).forEach { (label, summary) -> Logbook.log("$label: $summary") }
        launchIntro = false
        // The sign-in is only in memory until the WebView saves it: leaving the app (and being swiped away) must not lose it.
        MyspotiRuntime.host.flushCookies()
        app.myspoti.host.android.MainThreadWatch.stop()
        // Away: the watcher leaves a page with nothing playing alone until it is back.
        if (!isChangingConfigurations) {
            MyspotiRuntime.setAppVisible(false)
            com.music.spotui.data.AppVisible.set(false)
            com.music.spotui.cast.CastDiscovery.setAppVisible(false)
            com.music.spotui.connect.LanDiscovery.setAppVisible(false)
            com.music.spotui.video.MusicVideoController.onBackground()
            // The Canvas clip is only ever drawn on screen: give its decoder back while away.
            com.music.spotui.ui.components.CanvasPlayer.release()
        }
    }

    override fun onDestroy() {
        renderTimes?.quitSafely()
        renderTimes = null
        // JankStats has no stop of its own: turning tracking off is what detaches its listener.
        runCatching { jank?.isTrackingEnabled = false }
        jank = null
        pipReceiver?.let { runCatching { unregisterReceiver(it) } }
        pipReceiver = null
        // The process-wide WebView lives in this activity's root while attached:
        // detach it, or view.parent -> root keeps the destroyed activity (and its
        // whole view tree) alive for the rest of the playback session.
        MyspotiRuntime.host.detach(root)
        super.onDestroy()
    }

    /** Spotify's login page, full screen, until the Web Player comes back signed in. */
    private fun showLogin() {
        loginClosed = false
        showingLogin = true
        attachLogin()
        MyspotiRuntime.host.openLogin()
    }

    /** Spotify's page in front, below the app's own bar. */
    private fun attachLogin() = MyspotiRuntime.host.attach(root, visible = true,
        topBarPx = (com.music.spotui.ui.components.LoginBarHeight.value * resources.displayMetrics.density).roundToInt())

    /** Back on the sign-in page: a step back in it, and from its first page out of it. */
    private fun loginBack() {
        if (!MyspotiRuntime.host.backInLogin()) closeLogin()
    }

    /**
     * Out of the sign-in page. On the page of an added account (or of one whose session was gone) the
     * account used before takes over again; with no other account, Welcome.
     */
    private fun closeLogin() {
        if (com.music.spotui.di.SessionActions.backToPreviousAccount(this)) {
            MyspotiRuntime.host.accounts.list.value.current?.name?.let {
                android.widget.Toast.makeText(this, getString(R.string.accounts_back_to, it), android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        Logbook.log("sign-in page closed: back to Welcome")
        loginClosed = true
        loginWait?.cancel()
        connecting = false
        signedIn = false
        hideLogin()
    }

    /** The launch screen of the next start (Android 12+): light for a light Immersive look, dark otherwise. */
    private fun useSplash(splash: Splash) {
        if (tv || android.os.Build.VERSION.SDK_INT < 31) return
        if (prefs.getString(SPLASH_KEY, Splash.DARK.name) == splash.name) return
        runCatching {
            splashScreen.setSplashScreenTheme(when (splash) {
                Splash.DARK -> R.style.Theme_Myspoti
                Splash.LIGHT -> R.style.Theme_Myspoti_SplashLight
                Splash.SYSTEM -> R.style.Theme_Myspoti_SplashSystem
            })
            prefs.edit().putString(SPLASH_KEY, splash.name).apply()
        }
    }

    private companion object {
        const val SPLASH_KEY = "SplashTheme"

        /** The sign-in page was closed by the user: a recreated activity does not bring it back. */
        @Volatile var loginClosed = false
    }

    private fun hideLogin() {
        showingLogin = false
        loginProblem = false
        MyspotiRuntime.host.attach(root, visible = false)
    }

    /**
     * The token says signed in: the screens take over from the sign-in page. One door for the three
     * places that find the session (the wait after the page came back, the return from the e-mail
     * app, the player becoming ready). The wait used to hand the screen over without telling the
     * app it was signed in, which only the player's ready signal did: when that signal had already
     * come and gone, the loading screen stayed for ever (nothing else sets [signedIn]).
     */
    private fun sessionConfirmed() {
        // Another door already started the screens over: this activity is on its way out.
        if (isFinishing) return
        loginProblem = false
        if (com.music.spotui.di.SessionActions.signedOut.value || com.music.spotui.di.SessionActions.switching.value) {
            // Signed in again after a logout or an account switch, maybe as someone else: start the
            // screens over (a new activity also drops their view models).
            com.music.spotui.di.SessionActions.signedIn()
            prefs.edit().putBoolean("LoggedIn", true).apply()
            MyspotiRuntime.host.flushCookies()
            MyspotiRuntime.host.attach(root, visible = false)
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
            return
        }
        // Whose session this is, read now when not known (a session lost before may have been
        // another account's): the likes kept for later and the downloads go by it.
        com.music.spotui.data.api.ProfileCache.ensure(applicationContext)
        // The player reports ready on every page load: only a change is a session being established.
        if (!signedIn || showingLogin || connecting) {
            Logbook.log("session established: player shown")
            MyspotiRuntime.host.flushCookies()
        }
        if (!signedIn) {
            // Resolve phone-only setup before exposing the signed-in root.
            readSignedInPresentation(enteringSignedIn = true)
            prefs.edit().putBoolean("LoggedIn", true).apply()
            signedIn = true
        }
        connecting = false
        if (showingLogin) hideLogin()
    }

    /** Logout: leave the app's screens for Spotify's login page. */
    private fun watchLogout() {
        lifecycleScope.launch {
            com.music.spotui.di.SessionActions.signedOut.collect { out ->
                if (out && signedIn) {
                    signedIn = false
                    loginClosed = false
                    showingLogin = true
                    attachLogin()
                }
            }
        }
    }

    /**
     * An account switch: the page is rebuilt on the other account's profile, hidden, while the app's
     * own loading screen shows. Its session confirmed, the screens start over ([sessionConfirmed]).
     * Spotify's sign-in page instead (that account's session is gone), or no session in time: the
     * sign-in page is shown, as for any sign-in.
     */
    private fun watchSwitch() {
        lifecycleScope.launch {
            com.music.spotui.di.SessionActions.switching.collect { on ->
                if (!on) return@collect
                signedIn = false
                showingLogin = false
                loginProblem = false
                connecting = true
                MyspotiRuntime.host.attach(root, visible = false)
                loginWait?.cancel()
                loginWait = launch {
                    // The old page's state may still be published for a moment: the new one is looked at.
                    kotlinx.coroutines.delay(1_000)
                    val wait = SessionWait(SESSION_WAIT_MS, SESSION_LOAD_MAX_MS)
                    var last = android.os.SystemClock.elapsedRealtime()
                    while (!wait.expired) {
                        if (MyspotiRuntime.host.loginRequired.value) break
                        val ready = MyspotiRuntime.spotify.ready.value
                        val answer = if (ready) runCatching { MyspotiRuntime.isSignedIn() } else null
                        if (answer?.getOrNull() == true) { sessionConfirmed(); return@launch }
                        // An anonymous token: that account's session is gone.
                        if (answer?.getOrNull() == false) break
                        kotlinx.coroutines.delay(500)
                        val now = android.os.SystemClock.elapsedRealtime()
                        wait.tick(now - last, lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED), MyspotiRuntime.spotify.ready.value)
                        last = now
                    }
                    Logbook.log("account switch: no session on that account, sign-in page shown")
                    connecting = false
                    // Its sign-in, on its own profile: a session still good there comes straight back.
                    showLogin()
                }
            }
        }
    }

    /**
     * Spotify sent the user back to the player: the page is hidden now, the session follows.
     *
     * The address is not a session. The page comes back to open.spotify.com while its token is
     * still anonymous when the login never finished (the e-mail step that hangs — the reported
     * "stuck on the e-mail screen"), and hiding the page on that alone left a spinner that never
     * stopped. The return is bounded: no token after [SESSION_WAIT_MS], the login page comes back.
     */
    private fun watchLoginReturn() {
        lifecycleScope.launch {
            MyspotiRuntime.host.url.collect { url ->
                val backOnPlayer = url.startsWith("https://open.spotify.com") && !url.contains("/login")
                if (!(showingLogin && backOnPlayer)) {
                    // Spotify sent the page to its sign-in again while the waiting screen covered it: the
                    // wait is over and the page is shown. It stayed hidden, with the loading screen on, until
                    // the old wait ran out and reloaded the sign-in page under the user.
                    if (showingLogin && connecting && MyspotiRuntime.host.loginRequired.value) {
                        loginWait?.cancel()
                        connecting = false
                        MyspotiRuntime.host.veil(false)
                    }
                    return@collect
                }
                // Spotify's desktop player is not shown while the session is confirmed: the app's
                // waiting screen is, behind the page made transparent (reported: it flashed).
                connecting = true
                loginProblem = false
                MyspotiRuntime.host.veil(true)
                // The address is not a session — and it comes back to open.spotify.com as soon as the
                // user leaves the app to read the sign-in e-mail. Hiding the page here showed an
                // anonymous player: an app that looked signed in with nothing playable (reported).
                // The login page therefore stays in FRONT until a real token exists.
                loginWait?.cancel()
                loginWait = launch {
                    val wait = SessionWait(SESSION_WAIT_MS, SESSION_LOAD_MAX_MS)
                    var last = android.os.SystemClock.elapsedRealtime()
                    while (!wait.expired) {
                        if (runCatching { MyspotiRuntime.isSignedIn() }.getOrDefault(false)) {
                            sessionConfirmed()
                            return@launch
                        }
                        kotlinx.coroutines.delay(500)
                        // Real time, counted only while the user is looking at the app: away to read the
                        // e-mail, the sign-in page must not be reset under them. Nor while the player is
                        // still loading: it answers nothing before its bridge is ready, which takes 10 s
                        // and more on a slow device (a DAP, a low-end Xiaomi). Counted from the address
                        // alone, the wait ran out under a page that was still booting and put the sign-in
                        // page back: the reported loop to the login page. And by turns of this loop, not
                        // by the clock, a page that left each token request waiting its 20 s made the
                        // minute last 40.
                        val now = android.os.SystemClock.elapsedRealtime()
                        wait.tick(now - last, lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED),
                            MyspotiRuntime.spotify.ready.value)
                        last = now
                    }
                    connecting = false
                    if (wait.playerNeverReady) {
                        // Not signed out: the player never started. The sign-in page would send it straight
                        // back here (the cookies are good), minute after minute: the reported loop.
                        Logbook.log("no session after ${wait.elapsedMs / 1000} s: the player never became ready (waited ${wait.waitedMs / 1000} s with it ready)")
                        loginProblem = true
                    } else {
                        Logbook.log("no session ${SESSION_WAIT_MS / 1000} s after the player came back: sign-in page restored")
                        // The page may now be the anonymous player: send it back to the e-mail step so the
                        // user is not left where nothing plays.
                        if (!showingLogin) showLogin() else MyspotiRuntime.host.openLogin()
                    }
                }
            }
        }
    }

    /**
     * Back from the e-mail app: the session may have been established while away, or the page may
     * have reloaded into the anonymous player. Only the token decides — never the address.
     */
    override fun onResume() {
        super.onResume()
        // Downloads that Android paused in the background start again now the app is in front.
        com.music.spotui.data.offline.OfflineDownloader.resumeAfterPause()
        if (!showingLogin) return
        lifecycleScope.launch {
            if (MyspotiRuntime.awaitSignedIn(1_500)) {
                Logbook.log("back with a session")
                sessionConfirmed()
            } else if (MyspotiRuntime.spotify.ready.value &&
                MyspotiRuntime.host.url.value.let { it.startsWith("https://open.spotify.com") && !it.contains("/login") }) {
                // Ready: a player still booting has not answered yet, and is left to watchLoginReturn.
                Logbook.log("back without a session: sign-in page restored")
                MyspotiRuntime.host.openLogin()
            }
        }
    }

    /**
     * Signed in = the Web Player is ready with a user token. A Spotify login page while
     * signed in (expired session) brings the page back to the front.
     */
    private fun watchSession() {
        val api = MyspotiRuntime.spotify
        lifecycleScope.launch {
            combine(api.ready, MyspotiRuntime.loginRequired) { ready, login -> ready to login }.collect { (ready, login) ->
                when {
                    login && !showingLogin && signedIn -> {
                        // The session expired: whoever signs in on that page may be another account.
                        com.music.spotui.di.SessionActions.sessionLost()
                        showLogin()
                    }
                    ready && !login -> {
                        val answer = runCatching { MyspotiRuntime.isSignedIn() }
                        when (sessionCheck(answer)) {
                            SessionCheck.SIGNED_IN -> sessionConfirmed()
                            // The session is kept as it is: the next page load asks again.
                            SessionCheck.UNKNOWN -> Logbook.log("session check failed (${answer.exceptionOrNull()?.message}): session kept")
                            SessionCheck.SIGNED_OUT -> if (signedIn) {
                                // The pref said "signed in", the token says anonymous: only the token
                                // counts. This is what left the app on its full UI (or on Spotify's
                                // anonymous page) with nothing playable — reported after leaving the app
                                // to read the sign-in e-mail, where the session never completed.
                                Logbook.log("anonymous token while the app thought it was signed in: back to the sign-in page")
                                prefs.edit().putBoolean("LoggedIn", false).apply()
                                signedIn = false
                                connecting = false
                                com.music.spotui.di.SessionActions.sessionLost()
                                showLogin()
                            }
                        }
                    }
                }
            }
        }
    }


    /** Spotify links (open.spotify.com/...) play their item; voice search plays its best match. */
    private fun handle(intent: Intent?) {
        intent ?: return
        // A launcher shortcut: its page opens over whatever was on screen.
        com.music.spotui.shortcuts.HomeShortcuts.intentRoute(intent)?.let {
            com.music.spotui.shortcuts.HomeShortcuts.pending.value = it
            return
        }
        // The song of another device: the app asks before it plays.
        com.music.spotui.handoff.ContinueOn.read(intent)?.let {
            com.music.spotui.handoff.ContinueOn.pending.value = it
            return
        }
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val link = intent.data?.toString() ?: return
                // Back from Last.fm's approval page: the token it appended makes the session.
                if (com.music.spotui.data.scrobble.LastFm.CALLBACK.let { link.startsWith(it) }) {
                    intent.data?.getQueryParameter("token")?.takeIf { it.isNotBlank() }?.let { token ->
                        lifecycleScope.launch {
                            com.music.spotui.data.scrobble.Scrobbler.completeLastFmAuth(applicationContext, token)
                                .onFailure { Logbook.log("scrobbling: the Last.fm sign-in failed: ${it.message}") }
                        }
                    }
                    return
                }
                // A collaborative-playlist invitation (…?pt=) or a spotify.link short link: kept / resolved there.
                if (com.music.spotui.data.api.InviteLinks.handle(link)) return
                val uri = spotifyUri(link) ?: return
                // A shared list (or artist, podcast) opens on its page, as in the official app
                // (reported: a shared playlist started playing and was never shown). A song or an
                // episode still plays.
                if (uri.split(':').getOrNull(1) in setOf("playlist", "album", "artist", "show")) {
                    com.music.spotui.data.api.InviteLinks.page.value = uri
                    return
                }
                // A song, with an audio-source extension on: asked there first, like any play.
                if (uri.startsWith("spotify:track:") && com.music.spotui.extensions.Extensions.hasAudioSource()) {
                    com.music.spotui.di.SongPlayer.playSong(uri)
                    return
                }
                lifecycleScope.launch {
                    MyspotiRuntime.api.ready.first { it }
                    runCatching { MyspotiRuntime.api.player.play(uri) }
                }
            }
            // An NFC sticker: the page of its album or playlist. One this app wrote also plays, once per
            // touch: a recreated activity does not come here, and other Spotify tags only open their page.
            android.nfc.NfcAdapter.ACTION_NDEF_DISCOVERED -> {
                val uri = intent.data?.toString()?.let(::spotifyUri) ?: return
                if (uri.split(':').getOrNull(1) in setOf("playlist", "album")) com.music.spotui.data.api.InviteLinks.page.value = uri
                if (signedIn) com.music.spotui.nfc.NfcSticker.toPlay(intent)?.let(com.music.spotui.nfc.StickerPlay::start)
            }
            android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH -> {
                val query = intent.getStringExtra(android.app.SearchManager.QUERY).orEmpty()
                if (query.isNotBlank()) lifecycleScope.launch { AutoBrowser.playFromSearch(query) }
            }
        }
    }

    /** `https://open.spotify.com/intl-fr/album/{id}?si=…` -> `spotify:album:{id}`. */
    private fun spotifyUri(link: String): String? {
        val m = Regex("(?:open|www|play)\\.spotify\\.com/(?:intl-[a-z-]+/)?(track|album|playlist|artist|show|episode)/([A-Za-z0-9]{22})").find(link) ?: return null
        return "spotify:${m.groupValues[1]}:${m.groupValues[2]}"
    }
}

/** The launch screens the app can ask Android for. */
internal enum class Splash { DARK, LIGHT, SYSTEM }

/** Classic is always dark; Immersive's launch screen has the colour of the page that follows it. */
internal fun splashFor(look: com.music.spotui.data.preferences.Look, mode: com.music.spotui.data.preferences.ThemeMode): Splash = when {
    look != com.music.spotui.data.preferences.Look.IMMERSIVE -> Splash.DARK
    mode == com.music.spotui.data.preferences.ThemeMode.LIGHT -> Splash.LIGHT
    mode == com.music.spotui.data.preferences.ThemeMode.SYSTEM -> Splash.SYSTEM
    else -> Splash.DARK
}

/**
 * The fastest refresh mode at the resolution the display already runs. Choosing by refresh rate
 * alone could pick an FHD mode on a WQHD panel that offers 120 Hz only at the lower resolution, so
 * the app silently dropped the screen's resolution. No mode at the current size: none is asked for.
 */
internal fun fastestAtCurrentResolution(
    current: android.view.Display.Mode?,
    supported: List<android.view.Display.Mode>,
): android.view.Display.Mode? {
    current ?: return null
    return supported
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        .maxByOrNull { it.refreshRate }
}
