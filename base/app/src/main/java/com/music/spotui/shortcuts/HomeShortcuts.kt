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
 * Liked Songs, the downloads on this phone, and Search. Each opens its page through [ACTION], which the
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
    data class Spec(val id: String, val shortLabel: String, val longLabel: String, val route: String, val action: QuickAction? = null)

    /** What the shortcuts say, in the app's language ([wordsOf]); English here, so they are tested without Android. */
    data class Words(
        val resumePlaylist: String = "Resume playlist",
        val resumeNamed: String = "Resume %1\$s",
        val liked: String = "Liked Songs",
        val downloads: String = "Downloads",
        val search: String = "Search",
        val lastNight: String = "Last night's music",
        val randomAlbum: String = "Shuffle my albums",
    )

    /** The app's own language, which below Android 13 the application context does not follow by itself. */
    private fun wordsOf(context: Context): Words {
        val locales = androidx.appcompat.app.AppCompatDelegate.getApplicationLocales()
        val spoken = if (locales.isEmpty) context else context.createConfigurationContext(
            android.content.res.Configuration(context.resources.configuration).apply {
                setLocales(android.os.LocaleList.forLanguageTags(locales.toLanguageTags()))
            },
        )
        return Words(
            resumePlaylist = spoken.getString(R.string.shortcut_resume_playlist),
            // The name is put in later: the pattern itself is read here.
            resumeNamed = spoken.getString(R.string.shortcut_resume, "%1\$s"),
            liked = spoken.getString(R.string.shortcut_liked),
            downloads = spoken.getString(R.string.shortcut_downloads),
            search = spoken.getString(R.string.navigationbar_musicappitems_search_title),
            lastNight = spoken.getString(R.string.outside_action_last_night),
            randomAlbum = spoken.getString(R.string.outside_action_random_album),
        )
    }

    /**
     * The shortcuts for this state, in the order a long press shows them. Missing pieces are
     * simply absent: no playlist played yet, signed out, nothing downloaded.
     */
    fun build(
        lastPlaylist: Playlist?, liked: Boolean, downloads: Int, search: Boolean = false, words: Words = Words(),
        lastNight: Boolean = false, randomAlbum: Boolean = false,
    ): List<Spec> {
        val out = mutableListOf<Spec>()
        lastPlaylist?.takeIf { it.id.isNotBlank() }?.let {
            out += Spec("resume", words.resumePlaylist, if (it.name.isBlank()) words.resumePlaylist else words.resumeNamed.format(it.name),
                playlistRoute(it.id, it.name))
        }
        if (liked) out += Spec("liked", words.liked, words.liked, Routes.Liked.route)
        if (downloads > 0) out += Spec("downloads", words.downloads, "${words.downloads} ($downloads)", Routes.Downloads.route)
        // These play at once instead of opening a page (QuickActions). Search, a tab away, comes last.
        if (lastNight) out += Spec(QuickAction.LAST_NIGHT.id, words.lastNight, words.lastNight, "", QuickAction.LAST_NIGHT)
        if (randomAlbum) out += Spec(QuickAction.RANDOM_ALBUM.id, words.randomAlbum, words.randomAlbum, "", QuickAction.RANDOM_ALBUM)
        if (search) out += Spec("search", words.search, words.search, Routes.Search.route)
        return out.distinctBy { it.action?.id ?: it.route }.take(MAX)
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
                val lastNight = liked && runCatching { QuickActions.hasLastNight() }.getOrDefault(false)
                build(resume, liked, downloads, search = liked, words = wordsOf(application), lastNight = lastNight, randomAlbum = liked)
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
            "resume" to R.drawable.shortcut_resume,
            "liked" to R.drawable.shortcut_liked,
            "downloads" to R.drawable.shortcut_downloads,
            "search" to R.drawable.shortcut_search,
        ) + QuickAction.entries.associate { it.id to QuickActions.icon(it) }
        val infos = specs.map { spec ->
            ShortcutInfoCompat.Builder(context, spec.id)
                .setShortLabel(spec.shortLabel)
                .setLongLabel(spec.longLabel)
                .setIcon(IconCompat.createWithResource(context, icons.getValue(spec.id)))
                .setIntent(spec.action?.let { QuickActions.intent(context, it) }
                    ?: Intent(context, app.myspoti.MainActivity::class.java).setAction(ACTION).putExtra(EXTRA_ROUTE, spec.route))
                .build()
        }
        return ShortcutManagerCompat.setDynamicShortcuts(context, infos)
    }
}
