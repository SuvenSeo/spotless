package com.music.spotui.queue

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.myspoti.engine.R
import app.myspoti.host.android.Logbook
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.offline.OfflineCollections
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.screens.ContextViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/** One album of a run. */
@Serializable
data class RunAlbum(val id: String, val name: String, val artist: String = "", val cover: String = "") {
    val uri: String get() = "spotify:album:$id"
}

/** Albums played whole, one after the other: [at] is the one playing. [artistId]: the career walk this is, blank for shuffle by album. */
@Serializable
data class RunState(
    val albums: List<RunAlbum>,
    val at: Int = 0,
    val artistId: String = "",
    /** On: the next album starts by itself. Off once something else was put on; the place is kept. */
    val active: Boolean = true,
    val trackId: String = "",
    val positionMs: Long = 0L,
) {
    val album: RunAlbum? get() = albums.getOrNull(at)
}

/**
 * Plays albums whole, one after the other: shuffle by album and the career walk. Each album is played as its own
 * page plays it (downloads, add-ons and Spotify alike), so its name, its cover and what Spotify remembers are
 * right; when its last song ends the next album is started here. Put anything else on and the run stops.
 */
object AlbumRun {
    private const val FILE = "albums"
    /** What the player still says of the list before an album just started is not read as leaving it. */
    private const val LAND_MS = 25_000L
    private const val READ_MS = 20_000L
    private const val READ_AGAIN_MS = 30_000L
    private const val SAVE_EVERY_MS = 15_000L
    /** Albums that would not open, in a row, before the run gives up. */
    private const val TRIES = 4

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var held by mutableStateOf<RunState?>(null)
    private var owner: String? = null

    /** The run under way or left, null when there is none. */
    val state: RunState? get() { load(); return held }

    private var page: ContextPageModel? = null
    /** The album whose follower was looked for. */
    private var preparedFor: String? = null
    private var ready: Pair<String, ContextPageModel>? = null
    private var landed = false
    /** Just started: the end of a song still reported is the one before's, also when the same album plays again. */
    private var fresh = false
    private var startedAt = 0L
    private var savedAt = 0L
    private var readAgainAt = 0L
    private var starting: Job? = null
    private var reading: Job? = null

    internal val follows: Boolean get() = held?.active == true

    private fun load() {
        val who = QueueStore.owner()
        if (owner == who) return
        owner = who
        held = QueueStore.read(who, FILE, RunState.serializer())
    }

    private fun keep(next: RunState?) {
        held = next
        savedAt = SystemClock.elapsedRealtime()
        QueueStore.write(owner ?: QueueStore.owner(), FILE, RunState.serializer(), next)
    }

    /** Shuffle by album: [albums] in a new order, each one whole. */
    fun shuffle(albums: List<RunAlbum>) {
        load()
        val before = held?.takeIf { it.artistId.isBlank() }?.album
        val dealt = AlbumRunRules.deal(albums.filter { it.id.isNotBlank() }, notFirst = before)
        if (dealt.isEmpty()) return
        open(RunState(dealt), 0)
    }

    /** The career walk [artistId] from [albumId], at [trackId] and [positionMs] when it goes on. */
    internal fun walk(artistId: String, albums: List<RunAlbum>, albumId: String, trackId: String = "", positionMs: Long = 0L) {
        load()
        val at = albums.indexOfFirst { it.id == albumId }.coerceAtLeast(0)
        if (albums.isEmpty()) return
        open(RunState(albums, at, artistId, trackId = trackId, positionMs = positionMs), at)
    }

    /** The walk's list changed (singles in or out) while it plays: the album playing stays where it is. */
    internal fun replaceWalk(artistId: String, albums: List<RunAlbum>) {
        val run = held?.takeIf { it.artistId == artistId } ?: return
        val now = run.album ?: return
        // An album the list no longer holds plays to its end; the walk goes on after it from its place.
        val list = if (albums.any { it.id == now.id }) albums else albums + now
        ready = null
        preparedFor = null
        keep(run.copy(albums = list, at = list.indexOfFirst { it.id == now.id }))
    }

    /** Goes on where the run was left. */
    fun resume() {
        load()
        val run = held ?: return
        open(run, run.at)
    }

    /** Leaves this album for the next one. */
    fun skipAlbum() { load(); held?.let(::advance) }

    /** The run ends; what plays goes on to its end. */
    fun stop() {
        starting?.cancel()
        load()
        held?.let { keep(it.copy(active = false)) }
    }

    internal fun forget() {
        starting?.cancel(); reading?.cancel()
        held = null; owner = null; page = null; ready = null; preparedFor = null; landed = false
    }

    private fun open(run: RunState, at: Int, tries: Int = TRIES) {
        val album = run.albums.getOrNull(at) ?: return
        starting?.cancel()
        landed = false
        fresh = true
        preparedFor = null
        startedAt = SystemClock.elapsedRealtime()
        // Another album than the one left: from its first song.
        val next = if (at == run.at) run.copy(active = true) else run.copy(active = true, at = at, trackId = "", positionMs = 0L)
        keep(next)
        val asked = PlaybackFollow.Asked()
        starting = scope.launch {
            val found = ready?.takeIf { it.first == album.id }?.second ?: withContext(Dispatchers.IO) { read(album.id) }
            // Something else was put on, or the music paused, while the album was read: the place is kept to go on from.
            if (asked.overtaken()) { keep(next.copy(active = false)); return@launch }
            val songs = found?.tracks.orEmpty().filter { it.playable && it.spotifyTrackId.isNotBlank() }
            if (found == null || songs.isEmpty()) {
                Logbook.log("albums: ${album.uri} could not be opened")
                val after = nextIndex(next)
                if (tries <= 1 || after == null || after == at || DataSaver.active) {
                    keep(next.copy(active = false))
                    Feedback.error(Graph.app, R.string.queue_album_failed) { resume() }
                } else open(next, after, tries - 1)
                return@launch
            }
            page = found
            ready = null
            // The time spent reading does not count against the player.
            startedAt = SystemClock.elapsedRealtime()
            CareerWalks.opened(next.artistId, album.id, found.tracks.size)
            play(found, songs.firstOrNull { it.spotifyTrackId == next.trackId } ?: songs.first(), next)
            PlaybackFollow.schedule()
        }
    }

    private fun play(found: ContextPageModel, song: SongsModel, run: RunState) {
        val state = Graph.currentSongState
        // Whole and in order is the point: shuffle and "repeat this song" would keep the album from ending.
        if (SongPlayer.isShuffleOn()) SongPlayer.setShuffle(false)
        state.shuffle.value = false
        if (PlaybackFollow.repeatsSong()) SongPlayer.setRepeatMode(0)
        val from = run.positionMs.takeIf { song.spotifyTrackId == run.trackId && it > 3_000L }
        val streams = OfflineStore.isOnline(Graph.app) && !DataSaver.active
        if (from != null && streams) {
            SongPlayer.registerContextName(found.uri, found.name)
            SongPlayer.playSong(song.url, Graph.app, contextUri = found.uri, positionMs = from, songs = found.tracks, pickedSong = song)
            state.updateSongState(song.coverUri, song.title, song.singer, true, song.id, 0, song.album)
        } else ContextViewModel().play(found, song)
    }

    /** The album as its page has it; the copy kept on the phone when there is no network. */
    private suspend fun read(id: String): ContextPageModel? {
        val answer = withTimeoutOrNull(READ_MS) {
            runCatching { Graph.api.getAlbumPage(id).first { it !is Response.Loading } }.getOrElse {
                if (it is kotlinx.coroutines.CancellationException) throw it
                null
            }
        }
        return (answer as? Response.Success)?.data?.takeIf { it.tracks.isNotEmpty() } ?: OfflineCollections.offlinePage("spotify:album:$id")
    }

    /** The place of the album after this one; null when a career has come to its end. */
    private fun nextIndex(run: RunState): Int? {
        if (run.artistId.isNotBlank()) return CareerWalks.after(run.artistId, run.album?.id.orEmpty())
            ?.let { next -> run.albums.indexOfFirst { it.id == next }.takeIf { it >= 0 } }
        return if (run.at + 1 < run.albums.size) run.at + 1 else 0
    }

    private fun advance(run: RunState) {
        val done = run.album ?: return
        val next = nextIndex(run)
        if (next == null) {
            keep(run.copy(active = false, trackId = "", positionMs = 0L))
            Feedback.show(Graph.app, R.string.queue_walk_finished, Feedback.Kind.SUCCESS, long = true)
            return
        }
        // Every album was played: dealt again, not starting with the one just heard.
        val again = run.artistId.isBlank() && next == 0
        val albums = if (again) AlbumRunRules.deal(run.albums, notFirst = done) else run.albums
        Logbook.log("albums: ${done.uri} is over, ${albums.getOrNull(next)?.uri} plays")
        open(run.copy(albums = albums, trackId = "", positionMs = 0L, at = if (again) -1 else run.at), next)
    }

    internal fun onState(now: PlaybackFollow.Now) {
        load()
        val run = held?.takeIf { it.active } ?: return
        val album = run.album ?: return
        // The album is still being read: what plays is the one before's, even when it is the same album.
        if (starting?.isActive == true) return
        val waitedOut = now.playing && SystemClock.elapsedRealtime() - startedAt > LAND_MS
        when (AlbumRunRules.step(album.uri, AlbumRunRules.Now(now.trackId, now.contextUri, now.queued, now.suggested), landed, waitedOut)) {
            AlbumRunRules.Step.WAIT -> Unit
            AlbumRunRules.Step.LEFT -> { landed = false; keep(run.copy(active = false)) }
            // Paused by the sleep timer, or by hand, the next album waits for the next play.
            AlbumRunRules.Step.ALBUM_OVER -> if (PlaybackFollow.mayGoOn(now)) advance(run)
            AlbumRunRules.Step.PLAYING -> {
                landed = true
                playing(run, album, now)
            }
        }
    }

    private fun playing(run: RunState, album: RunAlbum, now: PlaybackFollow.Now) {
        val songs = page?.takeIf { it.uri == album.uri }?.tracks?.filter { it.playable && it.spotifyTrackId.isNotBlank() }
        if (songs == null) { readAgain(album); return }
        if (now.trackId.isNotBlank()) {
            CareerWalks.heard(run.artistId, album.id, now)
            val moved = now.trackId != run.trackId
            val next = run.copy(trackId = now.trackId, positionMs = now.positionMs)
            if (moved || !now.playing || SystemClock.elapsedRealtime() - savedAt > SAVE_EVERY_MS) keep(next) else held = next
        }
        if (!AlbumRunRules.ending(now.positionMs, now.durationMs, PlaybackFollow.END_MARGIN_MS)) fresh = false
        val last = songs.lastOrNull() ?: return
        // Spotify may play another copy of a song than the one listed: then its title says it.
        val isLast = now.trackId == last.spotifyTrackId ||
            (songs.none { it.spotifyTrackId == now.trackId } && now.title.isNotBlank() && now.title.equals(last.title, ignoreCase = true))
        if (!isLast) return
        prepare(run)
        if (!fresh && AlbumRunRules.atEnd(isLast, now.positionMs, now.durationMs, PlaybackFollow.END_MARGIN_MS, now.playing,
                PlaybackFollow.handQueueLeft(), PlaybackFollow.repeatsSong(), PlaybackFollow.stopsHere())) held?.let(::advance)
    }

    /** The app was closed and opened again in the middle of an album: its songs are read once more. */
    private fun readAgain(album: RunAlbum) {
        if (reading?.isActive == true || SystemClock.elapsedRealtime() < readAgainAt) return
        readAgainAt = SystemClock.elapsedRealtime() + READ_AGAIN_MS
        reading = scope.launch {
            val found = withContext(Dispatchers.IO) { read(album.id) }
            if (held?.album?.id == album.id && found != null) page = found
        }
    }

    /** The next album is read during the last song of this one, so it starts at once. */
    private fun prepare(run: RunState) {
        if (preparedFor == run.album?.id || reading?.isActive == true) return
        preparedFor = run.album?.id
        val next = nextIndex(run)?.let(run.albums::getOrNull) ?: return
        reading = scope.launch {
            withContext(Dispatchers.IO) { read(next.id) }?.let { ready = next.id to it }
        }
    }
}
