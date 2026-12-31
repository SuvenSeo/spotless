package com.music.spotui.queue

import android.os.Handler
import android.os.Looper
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.LocalRepeat
import com.music.spotui.di.SongPlayer

/**
 * Tells the queue's tools what plays. The player calls [onState] with each state it takes in, Spotify's or its
 * own; the tools that must act at the very end of a song are asked again between two states, only
 * while one of them is waiting for that.
 */
internal object PlaybackFollow {
    data class Now(
        val uri: String,
        val trackId: String,
        val title: String,
        val album: AlbumKey,
        val contextUri: String,
        /** One of the songs the listener added by hand. */
        val queued: Boolean,
        /** Autoplay or a song radio picked it. */
        val suggested: Boolean,
        val playing: Boolean,
        val positionMs: Long,
        val durationMs: Long,
    ) {
        val leftMs: Long get() = if (durationMs > 0) durationMs - positionMs else Long.MAX_VALUE
    }

    /** As the player's own "end of track" timer: early enough that the next item is not heard. */
    const val END_MARGIN_MS = 600L

    private val main = Handler(Looper.getMainLooper())
    private var lastUri = ""
    private val tick = Runnable { onTick() }

    fun now(): Now? {
        val np = SongPlayer.nowPlaying.value
        // A song an add-on is still being asked for is not playing yet.
        if (np.uri.isBlank() || SongPlayer.routing) return null
        val song = SongPlayer.djSong
        return Now(
            uri = np.uri,
            trackId = SongPlayer.currentTrackId,
            title = song?.title.orEmpty(),
            album = AlbumKey(song?.albumId.orEmpty(), song?.album.orEmpty()),
            contextUri = np.contextUri,
            queued = np.provider == "queue",
            suggested = np.provider == "autoplay" || (LocalPlayer.active.value && LocalPlayer.playsRadioSong()),
            playing = SongPlayer.isPlaying(),
            positionMs = SongPlayer.getCurrentPosition(),
            durationMs = SongPlayer.getDuration(),
        )
    }

    private val state = Runnable { onNewState() }

    /** The player took a state in. Looked at once it is done with it: a tool may start something else to play. */
    fun onState() {
        main.removeCallbacks(state)
        main.post(state)
    }

    private fun onNewState() {
        val now = now() ?: return
        val changed = now.uri != lastUri
        if (changed) {
            lastUri = now.uri
            PlayedLog.onTrack()
            TasteTuner.onTrack()
        }
        noteSleep(now)
        // The music was just stopped: nothing else is started after it.
        if (if (changed) StopAfter.onTrack(now) else StopAfter.onTick(now)) return
        AlbumRun.onState(now)
        MixRelay.onState(now)
        schedule()
    }

    private fun onTick() {
        val now = now()
        if (now != null) {
            noteSleep(now)
            if (StopAfter.onTick(now)) return
            AlbumRun.onState(now)
            MixRelay.onState(now)
        }
        schedule()
    }

    /** Asked again soon while a tool waits for the end of a song; not at all otherwise, nor while nothing plays. */
    fun schedule() {
        main.removeCallbacks(tick)
        if (!StopAfter.waits && !AlbumRun.follows && !MixRelay.follows) return
        if (!SongPlayer.isPlaying()) return
        val left = SongPlayer.getDuration() - SongPlayer.getCurrentPosition()
        main.postDelayed(tick, if (left in 0..3_000L) 200L else 1_000L)
    }

    /** The sleep timer held the music at the end of a song, and it was not played on since. */
    private var asleep = false
    private fun noteSleep(now: Now) {
        if (stopsHere()) asleep = true else if (now.playing) asleep = false
    }

    /** The player went past the end of a list: whether the next one may start by itself. With autoplay off the player pauses there on its own. */
    fun mayGoOn(now: Now): Boolean = !stopsHere() && (now.playing || (!com.music.spotui.data.preferences.AutoplayPref.on && !asleep))

    /** Nothing may follow this song: it repeats, or the sleep timer ends the music with it. */
    fun stopsHere(): Boolean = SongPlayer.sleepEndsAt.value == -1L
    fun repeatsSong(): Boolean = SongPlayer.repeatMode.value.let { it == LocalRepeat.ONE || it == LocalRepeat.ONCE }
    fun handQueueLeft(): Boolean = SongPlayer.engineQueue.value.queued.isNotEmpty()

    /** What played when the listener asked for something that is read first, to tell later whether it is still wanted. */
    class Asked {
        private val version = SongPlayer.playbackIntentVersion
        private val uri = SongPlayer.nowPlaying.value.uri
        private val wanted = SongPlayer.playbackRequested

        /** The listener picked something else, or paused, since: that is not undone by a late answer. */
        fun overtaken(): Boolean = AlbumRunRules.overtaken(
            acted = SongPlayer.playbackIntentVersion != version,
            moved = SongPlayer.routing || SongPlayer.nowPlaying.value.uri != uri,
            wasWanted = wanted, wanted = SongPlayer.playbackRequested,
        )
    }

    /** The account leaves: what it was playing is not carried over to the next one. */
    fun clear() {
        main.removeCallbacks(tick)
        main.removeCallbacks(state)
        lastUri = ""
        asleep = false
        PlayedLog.clear()
        StopAfter.clear()
        AlbumRun.forget()
        CareerWalks.forget()
        CommuteMix.forget()
        MixRelay.stop()
        TasteTuner.forget()
    }
}
