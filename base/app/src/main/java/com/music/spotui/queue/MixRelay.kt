package com.music.spotui.queue

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.myspoti.engine.R
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer

/** Plays a mix of episodes and songs leg by leg (see [RelayRules]), each through the player that has it. */
object MixRelay {
    private const val LAND_MS = 30_000L

    private var legs by mutableStateOf<List<List<SongsModel>>>(emptyList())
    private var at by mutableStateOf(-1)
    private var landed = false
    /** The place in the leg of the item heard last. */
    private var heard = -1
    /** The leg plays in the app's own player, which goes through it by itself. */
    private var inOwnPlayer = false
    private var startedAt = 0L
    /** The app's own player's queue as the leg made it: another one means another pick. */
    private var ownQueue: Any? = null

    internal val follows: Boolean get() = at in legs.indices

    internal fun start(mix: List<SongsModel>) {
        legs = RelayRules.legs(mix)
        if (SongPlayer.isShuffleOn()) { SongPlayer.setShuffle(false); Graph.currentSongState.shuffle.value = false }
        if (PlaybackFollow.repeatsSong()) SongPlayer.setRepeatMode(0)
        play(0)
    }

    fun stop() { at = -1; legs = emptyList(); landed = false; ownQueue = null }

    private fun play(index: Int) {
        val leg = legs.getOrNull(index) ?: return stop()
        at = index
        landed = false
        heard = -1
        inOwnPlayer = false
        ownQueue = null
        startedAt = SystemClock.elapsedRealtime()
        val first = leg.first()
        if (first.isEpisode) SongPlayer.playSong(first.url, Graph.app, alone = true)
        else SongPlayer.playSong(first.url, Graph.app, songs = leg, alone = true, fallbackTitle = first.title)
        Graph.currentSongState.updateSongState(first.coverUri, first.title, first.singer, true, first.id, 0, first.album)
        PlaybackFollow.schedule()
    }

    private fun place(leg: List<SongsModel>, now: PlaybackFollow.Now): Int = leg.indexOfFirst { s ->
        if (s.isEpisode) now.uri == "spotify:episode:" + s.url.removePrefix("episode:") else s.spotifyTrackId == now.trackId
    }

    internal fun onState(now: PlaybackFollow.Now) {
        val leg = legs.getOrNull(at) ?: return
        val place = place(leg, now)
        val local = LocalPlayer.active.value
        val byHand = SongPlayer.pickedByHandUri == now.uri || (local && ownQueue !== LocalPlayer.identityOfQueue())
        val waitedOut = now.playing && SystemClock.elapsedRealtime() - startedAt > LAND_MS
        // Spotify plays one item of a leg at a time: whichever it was, it is over when the player goes on.
        val wasLast = heard >= 0 && (heard == leg.lastIndex || !inOwnPlayer)
        when (RelayRules.step(place >= 0, landed, wasLast, now.queued, now.suggested, byHand, waitedOut)) {
            RelayRules.Step.WAIT -> Unit
            RelayRules.Step.LEFT -> stop()
            RelayRules.Step.LEG_OVER -> if (PlaybackFollow.mayGoOn(now)) goOn(leg)
            RelayRules.Step.PLAYING -> {
                landed = true
                ownQueue = if (local) LocalPlayer.identityOfQueue() else null
                inOwnPlayer = local
                heard = place
                if (AlbumRunRules.atEnd(place == leg.lastIndex || !local, now.positionMs, now.durationMs, PlaybackFollow.END_MARGIN_MS, now.playing,
                        PlaybackFollow.handQueueLeft(), PlaybackFollow.repeatsSong(), PlaybackFollow.stopsHere())) goOn(leg)
            }
        }
    }

    /** The rest of the leg when Spotify had to play a song of it alone (no add-on had it), else the next leg. */
    private fun goOn(leg: List<SongsModel>) {
        if (heard in 0 until leg.lastIndex) {
            legs = legs.toMutableList().also { it[at] = leg.drop(heard + 1) }
            play(at)
        } else next()
    }

    private fun next() {
        if (at + 1 >= legs.size) {
            stop()
            com.music.spotui.ui.feedback.Feedback.show(Graph.app, R.string.queue_commute_over)
        } else play(at + 1)
    }
}
