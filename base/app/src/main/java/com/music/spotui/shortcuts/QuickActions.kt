/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.shortcuts

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.myspoti.MainActivity
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.queue.SavedAlbums
import com.music.spotui.ui.feedback.Feedback
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Something the app can be asked to play in one go, from the launcher or by voice. */
enum class QuickAction(val id: String) {
    LAST_NIGHT("last-night"),
    RANDOM_ALBUM("random-album");

    companion object {
        fun of(id: String?): QuickAction? = entries.firstOrNull { it.id == id }

        /**
         * The action a voice request names, or null for anything else, which stays a search. The whole
         * request must be the sentence: "Last Night" is also a song.
         */
        fun matching(request: String): QuickAction? {
            val words = request.lowercase(Locale.ROOT).replace("'", " ").replace("’", " ")
                .replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim().removePrefix("play ")
            return when {
                lastNight.matches(words) -> LAST_NIGHT
                myAlbums.matches(words) -> RANDOM_ALBUM
                else -> null
            }
        }

        private val lastNight = Regex(
            "(what|the (music|songs|playlist)|music|songs) (i|we) (had( on)?|heard|played|was playing|were playing|" +
                "was listening to|were listening to|listened to) last night|last night s (music|songs)",
        )
        private val myAlbums = Regex("(shuffle )?my albums( on shuffle| shuffled)?|(one|any) of my albums|a random album( of mine| from my library)?")
    }
}

/** Runs a [QuickAction]: finds the music, plays it, and says in words when there is nothing to play. */
object QuickActions {
    private const val READY_MS = 30_000L
    private const val LANDS_MS = 20_000L

    fun launch(action: QuickAction) {
        MyspotiRuntime.scope.launch { perform(action) }
    }

    /** True once something was asked to play. */
    suspend fun perform(action: QuickAction): Boolean = when (action) {
        QuickAction.LAST_NIGHT -> playLastNight()
        QuickAction.RANDOM_ALBUM -> shuffleAlbums()
    }

    /** Last night's songs exist: the shortcut is offered only then. */
    fun hasLastNight(): Boolean = LastNight.songs(ListenHistory.all(), System.currentTimeMillis()).isNotEmpty()

    /** Shuffle by album, once the player can play. It says itself when there is no album to play. */
    private suspend fun shuffleAlbums(): Boolean {
        if (withTimeoutOrNull(READY_MS) { MyspotiRuntime.api.ready.first { it } } == null) {
            say(R.string.outside_action_not_ready); return false
        }
        withContext(Dispatchers.Main.immediate) { SavedAlbums.shuffle() }
        return true
    }

    private suspend fun playLastNight(): Boolean {
        val songs = withContext(Dispatchers.IO) { LastNight.songs(ListenHistory.all(), System.currentTimeMillis()) }.map(::songOf)
        if (songs.isEmpty()) { say(R.string.outside_action_no_last_night); return false }
        if (withTimeoutOrNull(READY_MS) { MyspotiRuntime.api.ready.first { it } } == null) {
            say(R.string.outside_action_not_ready); return false
        }
        withContext(Dispatchers.Main.immediate) {
            val first = songs.first()
            SongPlayer.playSong(first.url, songs = songs, alone = true)
            // Spotify was given one song: the rest follow it once it is the song playing. The local
            // player (extensions) was given the whole list and needs nothing more.
            withTimeoutOrNull(LANDS_MS) {
                while (SongPlayer.routing || !(LocalPlayer.active.value || SongPlayer.nowPlaying.value.uri == "spotify:track:${first.spotifyTrackId}")) delay(250)
                if (!LocalPlayer.active.value && songs.size > 1) SongPlayer.queueSongs(songs.drop(1), next = true) { }
            }
        }
        return true
    }

    private fun songOf(listen: ListenHistory.Listen): SongsModel {
        val id = LastNight.trackId(listen).orEmpty()
        return SongsModel(
            id = 0, title = listen.title, album = listen.album, singer = listen.artist, coverUri = listen.cover,
            url = SongPlayer.buildSpotifyPlayQuery(id, listen.title, listen.artist), spotifyTrackId = id,
            durationMs = (listen.durationMs ?: 0L).toInt(),
        )
    }

    private fun say(text: Int) = Feedback.show(Graph.app, text, Feedback.Kind.ERROR, long = true)

    /** What a launcher starts for [action]. The activity is not exported: only the app's own shortcuts reach it. */
    internal fun intent(context: Context, action: QuickAction): Intent =
        Intent(context, QuickActionActivity::class.java).setAction(QuickActionActivity.ACTION).putExtra(QuickActionActivity.EXTRA, action.id)

    internal fun icon(action: QuickAction): Int = when (action) {
        QuickAction.LAST_NIGHT -> R.drawable.shortcut_last_night
        QuickAction.RANDOM_ALBUM -> R.drawable.shortcut_random_album
    }

    /** Asks the launcher to put [action] on the home screen. False: this launcher takes no shortcuts. */
    fun pin(context: Context, action: QuickAction, label: String): Boolean = runCatching {
        ShortcutManagerCompat.isRequestPinShortcutSupported(context) && ShortcutManagerCompat.requestPinShortcut(
            context,
            ShortcutInfoCompat.Builder(context, action.id).setShortLabel(label).setLongLabel(label)
                .setIcon(IconCompat.createWithResource(context, icon(action))).setIntent(intent(context, action)).build(),
            null,
        )
    }.getOrDefault(false)
}

/**
 * Behind a launcher shortcut that plays: it asks for the music, brings the app up and leaves. Not
 * exported, so no other app can start music through it; the system starts a shortcut as its owner.
 */
class QuickActionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val action = QuickAction.of(intent?.getStringExtra(EXTRA))
        // Signed out, the app opens on its welcome page and nothing is asked to play.
        val signedIn = getSharedPreferences("myspoti_prefs", Context.MODE_PRIVATE).getBoolean("LoggedIn", false)
        if (savedInstanceState == null && action != null && signedIn) QuickActions.launch(action)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    internal companion object {
        const val ACTION = "app.myspoti.action.QUICK_ACTION"
        const val EXTRA = "action"
    }
}
