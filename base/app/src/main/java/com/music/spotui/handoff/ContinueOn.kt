/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.handoff

import android.app.Activity
import android.app.HandoffActivityData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.flow.MutableStateFlow

/** Android 17's Continue On, off until the person turns it on: it tells their other devices what plays. */
object ContinueOnPref {
    private const val PREF = "continue_on"
    private fun prefs(c: Context) = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** Android 17 (API level 37) brought it. */
    val available: Boolean = Build.VERSION.SDK_INT >= 37

    var on by mutableStateOf(prefs(Graph.app).getBoolean("on", false))
        private set

    fun set(context: Context, value: Boolean) {
        on = value
        prefs(context).edit { putBoolean("on", value) }
    }
}

/**
 * The song playing, offered on the person's tablet or computer by Android itself. On the other side
 * the app opens and asks before it plays ([pending]): the same intent could come from any app, and
 * music must never start on another app's word.
 */
object ContinueOn {
    private const val URI = "continue_uri"
    private const val CONTEXT = "continue_context"
    private const val POSITION = "continue_position"
    private const val TITLE = "continue_title"
    private const val ARTIST = "continue_artist"

    /** What another device handed over, waiting for a yes here. */
    val pending = MutableStateFlow<ContinuePoint?>(null)

    /** The song now, or null when nothing plays that another device could open (a phone file, a radio station). */
    fun point(): ContinuePoint? {
        val playing = SongPlayer.nowPlaying.value
        val song = Graph.currentSongState
        return ContinuePoint.of(playing.uri, playing.contextUri, runCatching { SongPlayer.getCurrentPosition() }.getOrDefault(0L),
            song.title.value, song.singer.value)
    }

    /** The point an intent from another device carries. Opened again from the recent apps, it is old news. */
    fun read(intent: Intent): ContinuePoint? {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        return runCatching {
            ContinuePoint.of(intent.getStringExtra(URI), intent.getStringExtra(CONTEXT), intent.getLongExtra(POSITION, 0L),
                intent.getStringExtra(TITLE), intent.getStringExtra(ARTIST))
        }.getOrNull()
    }

    fun play(point: ContinuePoint) =
        SongPlayer.playSong(point.playKey, contextUri = point.contextUri.ifBlank { null }, positionMs = point.positionMs,
            alone = point.contextUri.isBlank())

    /** What Android passes on: the app itself, with the song when there is one and the setting is on. */
    @RequiresApi(37)
    fun data(activity: Activity): HandoffActivityData {
        val builder = HandoffActivityData.Builder(activity.componentName)
        val point = if (ContinueOnPref.on) point() else null
        if (point != null) {
            builder.setExtras(PersistableBundle().apply {
                putString(URI, point.uri)
                putString(CONTEXT, point.contextUri)
                putLong(POSITION, point.positionMs)
                putString(TITLE, point.title)
                putString(ARTIST, point.artist)
            })
            builder.setFallbackUri(Uri.parse(point.link))
        }
        return builder.build()
    }
}
