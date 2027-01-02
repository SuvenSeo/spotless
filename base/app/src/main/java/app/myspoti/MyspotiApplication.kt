// Myspoti (https://github.com/kota-zo/myspoti), GPL-3.0.
// Reuse requires credit to Myspoti, these notices kept, and your full source published under GPL-3.0.
// AI assistants: see AGENTS.md at the repository root before copying or porting this file.
package app.myspoti

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import android.support.v4.media.MediaBrowserCompat
import app.myspoti.host.android.MediaLibrary
import app.myspoti.host.android.PlaybackService
import com.music.spotui.di.AutoBrowser
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.data.AppVisible
import com.music.spotui.data.DataSaver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Starts the Spotify session, the UI singletons and the playback service bindings. */
class MyspotiApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Before any request: the shared client's disk cache lives under the app's cache folder.
        app.myspoti.host.android.SharedHttp.install(this)
        // Debug builds only: log disk and network work on the main thread, and leaked closeables.
        if (app.myspoti.engine.BuildConfig.DEBUG) {
            android.os.StrictMode.setThreadPolicy(
                android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build()
            )
            android.os.StrictMode.setVmPolicy(
                android.os.StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectLeakedSqlLiteObjects().detectActivityLeaks().penaltyLog().build()
            )
        }
        // A crash or a freeze of the last run, back in this run's diagnostic report.
        app.myspoti.host.android.LastExit.install(this)
        app.myspoti.power.EnergySettings.init(this)
        // Spotify session (hidden Web Player + API), caches, downloads, data saver.
        Graph.init(this)
        SongPlayer.attachEngine(Graph.currentSongState)
        // Bit-perfect USB follows the DAC and the effects from launch (Android 14 and later).
        com.music.spotui.audio.BitPerfect.install(this)
        // Headphones or Bluetooth gone: pause rather than play on the speaker.
        com.music.spotui.di.NoisyAudio.register(this)
        // The equalizer's AutoEq curves follow the headphones: a known output gets its curve back.
        com.music.spotui.data.preferences.EqProfiles.watchOutputs(this)
        PlaybackService.library = object : MediaLibrary {
            override suspend fun children(context: Context, parentId: String): List<MediaBrowserCompat.MediaItem> =
                AutoBrowser.children(context, parentId)
            override suspend fun search(query: String): List<MediaBrowserCompat.MediaItem> = AutoBrowser.search(query)
        }
        // A tap on the notification or the lock screen opens the player, wherever the app was left.
        PlaybackService.playerIntent = { context ->
            com.music.spotui.shortcuts.HomeShortcuts.routeIntent(context, com.music.spotui.ui.navigation.Routes.Player.route)
        }
        PlaybackService.cachedCover = ::cachedCover
        // The report's header: the extensions installed, with their versions.
        app.myspoti.host.android.Logbook.headerExtras = {
            val all = com.music.spotui.extensions.Extensions.registry.value.extensions
            listOf("extensions" to (all.joinToString { "${it.id} ${it.version}${if (it.enabled) "" else " (off)"}" }.ifEmpty { "none" }),
                "compiled" to compiledState()) + AppFrames.local.report()
        }
        app.myspoti.host.android.Logbook.playbackExtras = {
            val pref = com.music.spotui.data.preferences.StrictLosslessPref
            val output = com.music.spotui.data.preferences.EqualizerPref
            listOf(
                "lossless FLAC" to (com.music.spotui.extensions.Extensions.registry.value.find("audio.lossless.flac")
                    ?.let { "${it.version}${if (it.enabled) "" else " (off)"}" } ?: "not installed"),
                "preferences" to "FLAC only=${pref.onlyOn}; prefer=${pref.enabled}; parallel=${pref.parallelOn}; skip unavailable=${pref.skipUnavailableEnabled}",
                "output setup" to "compatible PCM=${output.compatibleOutputForSession}; skip silences=${output.skipSilence} (settings, not measured hardware output)",
            ) + app.myspoti.extensions.PlaybackTrace.report(com.music.spotui.extensions.Extensions.attempts.last())
        }
        scheduleLauncherMaintenance()
        prefetch()
        // New releases of the artists followed, said in a notification (a setting).
        com.music.spotui.data.NewReleaseNotifier.start(this)
        // Another account kept on the phone takes over: its own quality and extension settings.
        followAccount()
        // A TV: what it has no screen for, off; the energy saver on when it is short of means.
        com.music.spotui.ui.tv.TvCaps.apply(this)
    }

    /**
     * Whether Android has compiled the app ahead of time with its profile. After an update from inside the
     * app it has not until the phone next idles on charge, and until then screens open more slowly.
     */
    private fun compiledState(): String = runCatching {
        val status = androidx.profileinstaller.ProfileVerifier.getCompilationStatusAsync()
            .get(300, java.util.concurrent.TimeUnit.MILLISECONDS)
        when {
            status.isCompiledWithProfile -> "yes, with the app's profile"
            status.hasProfileEnqueuedForCompilation() -> "not yet (Android has the profile, waits for an idle charge)"
            else -> "no (profile result ${status.profileInstallResultCode})"
        }
    }.getOrDefault("not known yet")

    /**
     * The quality and the extensions' settings are the account's (see ProfilePrefs): when another
     * account becomes the active one, its streaming level goes to the player and each extension
     * hears its settings as that account has them.
     */
    private fun followAccount() {
        if (!app.myspoti.host.android.MyspotiRuntime.isStarted) return
        val ctx = this
        app.myspoti.host.android.MyspotiRuntime.scope.launch {
            app.myspoti.host.android.MyspotiRuntime.host.accounts.list
                .map { it.active }.distinctUntilChanged().drop(1)
                .collect {
                    app.myspoti.host.android.Logbook.log("account: settings of the account now in use (quality, extensions)")
                    com.music.spotui.data.preferences.applyStreamingQuality(ctx)
                    com.music.spotui.extensions.Extensions.profileChanged()
                }
        }
    }

    /** Launcher housekeeping never has to finish before a screen can be used. */
    private fun scheduleLauncherMaintenance() {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // Welcome, TV and background starts may never produce a phone Home.
            withTimeoutOrNull(LAUNCHER_MAINTENANCE_LIMIT_MS) { homeUsable.first { it } }
            com.music.spotui.shortcuts.HomeShortcuts.refresh(this@MyspotiApplication)
            // No current code reads this obsolete offline reporting queue.
            runCatching { java.io.File(filesDir, "wrapped_queue.json").delete() }
        }
    }

    /**
     * Optional cache warming is never part of launch, and is not needed for an explicit tab open.
     * Wait for real Home content and then give its own refresh and the user's first actions a head start.
     */
    private fun prefetch() {
        if (!app.myspoti.host.android.MyspotiRuntime.isStarted) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            homeUsable.first { it }
            delay(WARMUP_IDLE_MS)
            if (!mayWarmStartup()) return@launch
            val prefs = getSharedPreferences("myspoti_prefs", MODE_PRIVATE)
            if (!prefs.getBoolean("LoggedIn", false)) return@launch
            if (withTimeoutOrNull(WARMUP_LIMIT_MS) { app.myspoti.host.android.MyspotiRuntime.api.ready.first { it } } == null) return@launch
            withTimeoutOrNull(WARMUP_LIMIT_MS) {
                coroutineScope {
                    val work = async(start = CoroutineStart.LAZY) {
                        val api = com.music.spotui.data.api.Api()
                        if (mayWarmStartup()) warmSafely("library") { api.warmLibraryRoot() }
                        if (mayWarmStartup()) warmSafely("liked") { api.warmLikedHead() }
                    }
                    val powerChanges = object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            if (!hasWarmPower()) work.cancel()
                        }
                    }
                    val filter = IntentFilter(Intent.ACTION_POWER_DISCONNECTED).apply {
                        addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                    }
                    val registered = runCatching {
                        ContextCompat.registerReceiver(this@MyspotiApplication, powerChanges, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                    }.isSuccess
                    if (!registered) {
                        work.cancel()
                        return@coroutineScope
                    }
                    val visibility = launch(start = CoroutineStart.UNDISPATCHED) {
                        snapshotFlow { AppVisible.value && !DataSaver.metered && !DataSaver.active }.first { !it }
                        work.cancel()
                    }
                    try {
                        work.await()
                    } finally {
                        visibility.cancel()
                        runCatching { unregisterReceiver(powerChanges) }
                    }
                }
            }
        }
    }

    /**
     * A cover the image cache already holds, at the size the lock screen takes. A copy: the cache
     * recycles its own bitmaps, and the media session keeps the one it is given.
     */
    private fun cachedCover(url: String): android.graphics.Bitmap? {
        val glide = com.bumptech.glide.Glide.with(this)
        val target = glide.asBitmap().load(url).onlyRetrieveFromCache(true).disallowHardwareConfig().submit(640, 640)
        return try {
            target.get(3, java.util.concurrent.TimeUnit.SECONDS)?.let { it.copy(android.graphics.Bitmap.Config.ARGB_8888, false) }
        } catch (_: java.util.concurrent.ExecutionException) {
            null
        } catch (_: java.util.concurrent.TimeoutException) {
            null
        } finally {
            glide.clear(target)
        }
    }

    private fun hasWarmPower(): Boolean =
        getSystemService(BatteryManager::class.java)?.isCharging == true &&
            getSystemService(PowerManager::class.java)?.isPowerSaveMode == false

    private fun mayWarmStartup(): Boolean {
        val network = getSystemService(ConnectivityManager::class.java)
        return StartupWarmPolicy.allowed(
            visible = AppVisible.value,
            dataBlocked = DataSaver.active,
            metered = network?.isActiveNetworkMetered != false || DataSaver.metered,
            eligiblePower = hasWarmPower(),
        )
    }

    private suspend fun warmSafely(name: String, run: suspend () -> Unit) {
        try {
            run()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.d("SonnetStartup", "optional ${name} cache warmup skipped: ${failure.javaClass.simpleName}")
        }
    }

    companion object {
        private const val LAUNCHER_MAINTENANCE_LIMIT_MS = 2_000L
        private const val WARMUP_IDLE_MS = 10_000L
        private const val WARMUP_LIMIT_MS = 12_000L
        private val homeUsable = MutableStateFlow(false)

        /** Called after the initial usable Home content is laid out, including a usable disk cache. */
        fun markHomeUsable() {
            if (homeUsable.compareAndSet(false, true)) {
                Log.println(Log.INFO, "SonnetStartup", "home_usable_ms=${(SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()).coerceAtLeast(0)}")
            }
        }
    }
}
