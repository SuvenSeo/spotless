package com.music.spotui.queue

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.di.SongPlayer

/**
 * "Stop after this album" and "stop after N songs". When the last song is reached it becomes the sleep timer's own "end
 * of track", which pauses the music just before the next one starts.
 */
object StopAfter {
    var goal by mutableStateOf<StopRules.Goal?>(null)
        private set

    /** The album's end is looked for between two songs too. */
    internal val waits: Boolean get() = goal?.album != null

    /** The song playing is the first of [count]. */
    fun songs(count: Int) {
        SongPlayer.setSleepTimer(null)
        if (count <= 1) { clear(); SongPlayer.setSleepTimer(0); return }
        goal = StopRules.Goal(songs = count)
    }

    /** The album of the song playing, when it names one. */
    fun albumNow(): String? = SongPlayer.djSong?.takeIf { !SongPlayer.isEpisode }?.album?.takeIf { it.isNotBlank() }

    fun album() {
        val now = PlaybackFollow.now() ?: return
        if (!now.album.known) return
        SongPlayer.setSleepTimer(null)
        goal = StopRules.Goal(album = now.album, albumName = now.album.name, contextUri = now.contextUri)
        onTick(now)
        PlaybackFollow.schedule()
    }

    fun clear() { goal = null }

    /** Another song plays. True: the music was stopped. */
    internal fun onTrack(now: PlaybackFollow.Now): Boolean {
        val g = goal ?: return false
        if (g.album != null) return onTick(now)
        val left = StopRules.moved(g)
        goal = left
        return act(StopRules.songs(left))
    }

    /** The end of the album is looked for. True: the music was stopped. */
    internal fun onTick(now: PlaybackFollow.Now): Boolean {
        val g = goal?.takeIf { it.album != null } ?: return false
        val queue = SongPlayer.engineQueue.value
        val next = queue.nextUp.firstOrNull()?.song?.let { AlbumKey(it.albumId, it.album) }
        return act(StopRules.album(
            g, StopRules.Now(now.uri, now.album, now.contextUri, now.queued, now.suggested),
            next, queuedLeft = queue.queued.isNotEmpty(),
        ))
    }

    private fun act(verdict: StopRules.Verdict): Boolean {
        when (verdict) {
            StopRules.Verdict.WAIT -> Unit
            StopRules.Verdict.DROP -> clear()
            StopRules.Verdict.LAST -> { clear(); SongPlayer.setSleepTimer(0) }
            StopRules.Verdict.STOP -> { clear(); if (SongPlayer.isPlaying()) SongPlayer.pause(by = "sleep timer") }
        }
        return verdict == StopRules.Verdict.STOP
    }
}
