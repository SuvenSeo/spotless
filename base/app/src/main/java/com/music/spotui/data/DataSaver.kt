package com.music.spotui.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.first

/**
 * Data saver (a switch in the profile menu): on mobile data or another metered network
 * (never on Wi-Fi) the app uses no data at all, as if offline. Every connection is
 * refused ([check], [interceptor], the WebView and Glide guards), the hidden Spotify
 * player is shut down, and only downloaded songs and Local Files play. Back on Wi-Fi,
 * the player is rebuilt.
 *
 * Offline mode ([offline], Settings > Downloads) applies the same refusal on every
 * network: it is the user's own "downloaded songs only", where the saver is about cost.
 */
object DataSaver {
    private const val PREFS = "myspoti_prefs"
    private const val KEY = "DataSaver"
    private const val KEY_OFFLINE_MODE = "OfflineMode"

    /** The user's switch. */
    var enabled by mutableStateOf(false)
        private set
    /** "Offline mode": nothing but downloaded songs, on any network. */
    var offline by mutableStateOf(false)
        private set
    /** The current network costs data (mobile data, a hotspot). */
    var metered by mutableStateOf(false)
        private set
    private var context: Context? = null
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    @Volatile private var wasActive = false

    /** The app may use no data right now: offline mode, or the saver on a metered network. */
    val active: Boolean get() = offline || (enabled && metered)

    /** A connection refused by the data saver. */
    class Blocked : java.io.IOException("No data right now (data saver or offline mode)")

    /** Throws [Blocked] while the saver applies: call before opening any connection. */
    fun check() {
        if (active) throw Blocked()
    }

    /**
     * Suspends while the saver applies (a download queued on mobile data waits for Wi-Fi), and
     * resumes the moment it stops: the network callback and the setting write [metered], [enabled],
     * [offline], so no timer is needed. Returns at once when the saver does not apply.
     */
    suspend fun awaitAvailable() {
        if (!active) return
        androidx.compose.runtime.snapshotFlow { active }.first { !it }
    }

    /** For OkHttp clients (and Ktor's OkHttp engine). */
    val interceptor = okhttp3.Interceptor { chain -> check(); chain.proceed(chain.request()) }

    /** Shuts the hidden Spotify player down when the saver starts applying, rebuilds it when it stops. */
    private fun changed() {
        val now = active
        if (now == wasActive) return
        wasActive = now
        com.music.spotui.data.offline.OfflineStore.networkChanged()
        main.post {
            if (now) app.myspoti.host.android.MyspotiRuntime.suspendPlayer()
            else app.myspoti.host.android.MyspotiRuntime.resume()
        }
    }

    fun init(c: Context) {
        if (context != null) return
        val app = c.applicationContext
        context = app
        enabled = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
        offline = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OFFLINE_MODE, false)
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        metered = cm.isActiveNetworkMetered
        wasActive = active
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val was = metered
                    metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    if (was && !metered) com.music.spotui.data.offline.OfflineCollections.onUnmetered(app)
                    // Wi-Fi and mobile data each have their own streaming level.
                    if (was != metered) { com.music.spotui.data.preferences.applyStreamingQuality(app); com.music.spotui.extensions.Extensions.networkChanged() }
                    changed()
                }
                override fun onLost(network: Network) {
                    val was = metered
                    metered = cm.isActiveNetworkMetered
                    if (was != metered) { com.music.spotui.data.preferences.applyStreamingQuality(app); com.music.spotui.extensions.Extensions.networkChanged() }
                    changed()
                }
            })
        }
    }

    fun set(on: Boolean) {
        enabled = on
        changed()
        context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean(KEY, on)?.apply()
    }

    /** "Offline mode" on or off: the same refusal as the saver, whatever the network. */
    fun setOfflineMode(on: Boolean) {
        offline = on
        changed()
        context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putBoolean(KEY_OFFLINE_MODE, on)?.apply()
    }
}
