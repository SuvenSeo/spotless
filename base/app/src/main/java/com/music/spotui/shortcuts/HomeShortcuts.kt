package com.music.spotui.shortcuts

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.myspoti.engine.R
import com.music.spotui.ui.navigation.Routes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The launcher's long-press shortcuts, rebuilt from what the app knows: the last playlist played,
 * Liked Songs, and the downloads on this phone. Each opens its page through [ACTION], which the
 * activity hands to [pending] and the app navigates to.
 */
object HomeShortcuts {

    const val ACTION = "app.myspoti.action.SHORTCUT"
    const val EXTRA_ROUTE = "route"
    /** A long press shows at most four of the app's own shortcuts. */
    const val MAX = 4

    private const val PREF = "myspoti_last_track"

    /** Where a shortcut asks the app to go, once the activity has it. */
    val pending = MutableStateFlow<String?>(null)

    /** A playlist the shortcuts can resume: its Spotify id and the name shown. */
    data class Playlist(val id: String, val name: String)

    /** One shortcut to publish: what it says and the page it opens. */
    data class Spec(val id: String, val shortLabel: String, val longLabel: String, val route: String)

    /**
     * The shortcuts for this state, in the order a long press shows them. Missing pieces are
     * simply absent: no playlist played yet, signed out, nothing downloaded.
     */
    fun build(lastPlaylist: Playlist?, liked: Boolean, downloads: Int): List<Spec> {
        val out = mutableListOf<Spec>()
        lastPlaylist?.takeIf { it.id.isNotBlank() }?.let {
            out += Spec("resume", "Resume", "Resume ${it.name.ifBlank { "playlist" }}", playlistRoute(it.id, it.name))
        }
        if (liked) out += Spec("liked", "Liked", "Liked Songs", Routes.Liked.route)
        if (downloads > 0) out += Spec("downloads", "Downloads", "Downloads ($downloads)", Routes.Downloads.route)
        return out.distinctBy { it.route }.take(MAX)
    }

    /** The playlist of the last session saved on the phone, if that is what it was playing in. */
    fun lastPlaylist(context: Context): Playlist? {
        val p = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val uri = p.getString("contextUri", "").orEmpty()
        if (!uri.startsWith("spotify:playlist:")) return null
        val id = uri.substringAfterLast(':').takeIf { it.isNotBlank() } ?: return null
        return Playlist(id, p.getString("contextName", "").orEmpty())
    }

    /**
     * Ask one worker to read current state and update the system launcher. Android's shortcut
     * service can take seconds, and rapid playback changes need only the latest refresh.
     */
    fun refresh(context: Context) = refreshWorker.request(context.applicationContext)

    private val refreshWorker by lazy {
        ShortcutRefreshWorker(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            snapshot = { application: Context ->
                val resume = lastPlaylist(application)
                val liked = application.getSharedPreferences("myspoti_prefs", Context.MODE_PRIVATE)
                    .getBoolean("LoggedIn", false)
                val downloads = runCatching { com.music.spotui.data.offline.OfflineStore.tracks.size }.getOrDefault(0)
                build(resume, liked, downloads)
            },
            publish = ::publish,
            onFailure = {
                app.myspoti.host.android.Logbook.logEvery("shortcuts", 60_000, "shortcuts not published: ${it.javaClass.simpleName}")
            },
        )
    }

    /** The playlist page's route, built here so the shortcuts need no Android API to be tested. */
    fun playlistRoute(id: String, name: String): String =
        "${Routes.Playlist.route}/${encoded(id)}?name=${encoded(name)}"

    private fun encoded(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** An intent that opens the app on [route] ("player" opens the full player over what was there). */
    fun routeIntent(context: Context, route: String): Intent =
        Intent(context, app.myspoti.MainActivity::class.java).setAction(ACTION).putExtra(EXTRA_ROUTE, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The route an intent from one of the shortcuts carries, or null for any other intent. */
    fun intentRoute(intent: Intent?): String? =
        intent?.takeIf { it.action == ACTION }?.getStringExtra(EXTRA_ROUTE)?.takeIf { it.isNotBlank() }

    private fun publish(context: Context, specs: List<Spec>): Boolean {
        val icons = mapOf(
            "resume" to R.drawable.aa_ic_library,
            "liked" to R.drawable.aa_ic_liked,
            "downloads" to R.drawable.aa_ic_downloads,
        )
        val infos = specs.map { spec ->
            ShortcutInfoCompat.Builder(context, spec.id)
                .setShortLabel(spec.shortLabel)
                .setLongLabel(spec.longLabel)
                .setIcon(IconCompat.createWithResource(context, icons.getValue(spec.id)))
                .setIntent(Intent(context, app.myspoti.MainActivity::class.java).setAction(ACTION).putExtra(EXTRA_ROUTE, spec.route))
                .build()
        }
        return ShortcutManagerCompat.setDynamicShortcuts(context, infos)
    }
}
