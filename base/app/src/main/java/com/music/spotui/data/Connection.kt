package com.music.spotui.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether the phone has a network, as one app-wide flag the screens can read and redraw on.
 *
 * It follows Android's default network only. The stream probe in OfflineStore.isOnline is the
 * answer for playback; this flag is for what the screens show (the Offline pill, Home's
 * downloads), so a VPN or a network Android never validates still counts as online here and no
 * screen goes into its offline state by mistake.
 */
object Connection {
    /** A network with internet is up. */
    var networkUp by mutableStateOf(true)
        private set

    /** No network or streaming blocked by user policy: the screens show what plays from the phone. */
    val offline: Boolean get() = !networkUp || DataSaver.active

    private var started = false

    fun init(context: Context) {
        if (started) return
        started = true
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        networkUp = hasInternet(cm)
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { post { networkUp = hasInternet(cm) } }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val up = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    post { networkUp = up }
                }
                override fun onLost(network: Network) { post { networkUp = hasInternet(cm) } }
            })
        }
    }

    private fun hasInternet(cm: ConnectivityManager): Boolean = runCatching {
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    /** The callback runs on a binder thread; the state is written on the main thread. */
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private fun post(block: () -> Unit) = main.post(block)
}
