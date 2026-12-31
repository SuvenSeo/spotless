package com.music.spotui.queue

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.myspoti.engine.R
import app.myspoti.host.android.Logbook
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.preferences.ContentFilters
import com.music.spotui.data.preferences.HiddenSongs
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.extensions.Extensions
import com.music.spotui.ui.feedback.Feedback
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

@Serializable
data class CommuteShow(val id: String, val name: String, val cover: String = "")

/** The commute mix as it was set up, and what the last ones held. */
@Serializable
data class CommuteSetup(
    val shows: List<CommuteShow> = emptyList(),
    val minutes: Int = 45,
    val songsBetween: Int = 2,
    /** Where the songs come from: a playlist's uri, or Liked Songs. */
    val musicUri: String = LIKED,
    val musicName: String = "",
    val usedEpisodes: List<String> = emptyList(),
    val usedSongs: List<String> = emptyList(),
) {
    companion object { const val LIKED = "spotify:collection:tracks" }
}

/**
 * The commute mix: new episodes of the shows chosen and songs in turn, about as long as the trip. One tap reads the
 * shows, builds it afresh and plays it. In Spotify's queue where that can hold both; where an add-on
 * plays the songs in the app's own player, which takes no Spotify episode, [MixRelay] plays it leg by leg.
 */
object CommuteMix {
    private const val FILE = "commute"
    private const val READ_MS = 25_000L
    private const val LAND_MS = 20_000L
    /** Episodes a mix held are not new for that many mixes' worth. */
    private const val KEEP_EPISODES = 200
    private const val KEEP_SONGS = 150

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var held by mutableStateOf(CommuteSetup())
    private var owner: String? = null
    private var job: Job? = null

    /** The mix is being put together. */
    var building by mutableStateOf(false)
        private set
    /** The mix last started, in its order; empty after a restart of the app. */
    var last by mutableStateOf<List<SongsModel>>(emptyList())
        private set

    val setup: CommuteSetup get() { load(); return held }

    /** Set up, and allowed to play: "hide podcasts" hides this too. */
    val ready: Boolean get() = !ContentFilters.hidePodcasts && setup.shows.isNotEmpty()

    private fun load() {
        val who = QueueStore.owner()
        if (owner == who) return
        owner = who
        held = QueueStore.read(who, FILE, CommuteSetup.serializer()) ?: CommuteSetup()
    }

    fun change(edit: (CommuteSetup) -> CommuteSetup) {
        load()
        held = edit(held)
        QueueStore.write(owner ?: QueueStore.owner(), FILE, CommuteSetup.serializer(), held)
    }

    internal fun forget() {
        job?.cancel()
        held = CommuteSetup(); owner = null; building = false; last = emptyList()
    }

    /** Songs added by hand wait in Spotify's queue, and would play in the middle of the mix. */
    val handQueue: Int get() = if (legByLeg()) 0 else SongPlayer.engineQueue.value.queued.size

    private fun legByLeg(): Boolean = StrictLosslessPref.on || Extensions.hasAudioSource()

    /** Builds a fresh mix and plays it. [clearQueue]: the songs added by hand are taken out first. */
    fun start(clearQueue: Boolean = false) {
        if (building) return
        if (ContentFilters.hidePodcasts) return Feedback.show(Graph.app, R.string.queue_commute_hidden, long = true)
        if (setup.shows.isEmpty()) return
        if (DataSaver.active || !OfflineStore.networkAllowed(Graph.app)) return Feedback.show(Graph.app, R.string.queue_commute_offline, Feedback.Kind.ERROR, long = true)
        building = true
        val asked = PlaybackFollow.Asked()
        job = scope.launch {
            try {
                val plan = setup
                val mix = withContext(Dispatchers.Default) { build(plan) }
                // Something else was put on, or the music paused, while the shows were read.
                if (asked.overtaken()) return@launch
                if (mix.isEmpty()) return@launch Feedback.show(Graph.app, R.string.queue_commute_nothing, Feedback.Kind.ERROR, long = true)
                if (mix.none { it.isEpisode }) Feedback.show(Graph.app, R.string.queue_commute_no_news, long = true)
                play(mix, clearQueue)
            } finally { building = false }
        }
    }

    private suspend fun build(plan: CommuteSetup): List<SongsModel> = coroutineScope {
        val gate = Semaphore(3)
        val shows = plan.shows.map { show ->
            async(Dispatchers.IO) { gate.withPermit { answer { Graph.api.getShowEpisodes(show.id) } }.orEmpty() }
        }
        val music = async(Dispatchers.IO) { songsOf(plan.musicUri) }
        CommuteRules.build(
            shows = shows.awaitAll().map { list -> list.filter { !ContentFilters.hideExplicit || !it.explicit }.sortedByDescending { it.releaseDate } },
            songs = music.await().filter { ContentFilters.keeps(it) && !HiddenSongs.isHidden(it.spotifyTrackId) }.shuffled(),
            minutes = plan.minutes, songsBetween = plan.songsBetween,
            usedEpisodes = plan.usedEpisodes.toSet(), usedSongs = plan.usedSongs.toSet(),
        )
    }

    private suspend fun songsOf(uri: String): List<SongsModel> {
        val api = Graph.api
        val page = if (uri == CommuteSetup.LIKED) Api.LikedCache.tracks ?: answer { api.getLikedPage() }?.tracks
            else answer { api.getPlaylistPage(uri.substringAfterLast(':')) }?.tracks
        return page.orEmpty()
    }

    private suspend fun <T> answer(ask: suspend () -> Flow<Response<T>>): T? = try {
        (withTimeoutOrNull(READ_MS) { ask().first { it !is Response.Loading } } as? Response.Success)?.data
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun play(mix: List<SongsModel>, clearQueue: Boolean) {
        last = mix
        if (legByLeg()) {
            Logbook.log("commute: ${mix.size} items, leg by leg")
            MixRelay.start(mix)
            used(mix)
            return
        }
        if (clearQueue && !LocalPlayer.active.value && SongPlayer.engineQueue.value.queued.isNotEmpty()) {
            SongPlayer.clearQueue()
            withTimeoutOrNull(6_000L) { while (SongPlayer.engineQueue.value.queued.isNotEmpty()) delay(100) }
        }
        val first = mix.first()
        val uri = QueueRules.playlistUris(listOf(first)).first()
        begin(first)
        val asked = SongPlayer.playbackIntentVersion
        val landed = withTimeoutOrNull(LAND_MS) {
            while (SongPlayer.nowPlaying.value.uri != uri || LocalPlayer.active.value || SongPlayer.isBuffering) delay(150)
            true
        } == true
        // Something else was put on meanwhile, or Spotify did not start it: nothing is added to a queue that is not the mix's.
        if (!landed) {
            if (SongPlayer.playbackIntentVersion != asked) return
            if (SongPlayer.nowPlaying.value.uri == uri) queueRest(mix, asked) else Feedback.show(Graph.app, R.string.queue_commute_not_started, Feedback.Kind.ERROR, long = true)
            return
        }
        queueRest(mix, SongPlayer.playbackIntentVersion)
    }

    private suspend fun queueRest(mix: List<SongsModel>, asked: Long) {
        val rest = mix.drop(1)
        if (rest.isEmpty()) { used(mix); return }
        val done = CompletableDeferred<Int>()
        SongPlayer.queueSongs(rest, next = false) { done.complete(it) }
        val told = withTimeoutOrNull(LAND_MS) { done.await() }
        // The listener paused or skipped meanwhile: the queue on screen says how far it got, no message does.
        if (told == null && SongPlayer.playbackIntentVersion != asked) return used(mix)
        val count = told ?: 0
        used(mix.take(count + 1))
        if (count >= rest.size) {
            Feedback.show(Graph.app, Graph.app.resources.getQuantityString(R.plurals.queue_commute_ready, mix.size, mix.size), Feedback.Kind.SUCCESS)
        } else {
            Logbook.log("commute: $count of ${rest.size} items joined the queue")
            Feedback.show(Graph.app, Graph.app.getString(R.string.queue_commute_partly, count + 1, mix.size), Feedback.Kind.ERROR, long = true)
        }
    }

    private fun begin(first: SongsModel) {
        val state = Graph.currentSongState
        if (PlaybackFollow.repeatsSong()) SongPlayer.setRepeatMode(0)
        SongPlayer.playSong(first.url, Graph.app, songs = listOf(first), askExtensions = false, alone = true, fallbackTitle = first.title)
        state.updateSongState(first.coverUri, first.title, first.singer, true, first.id, 0, first.album)
    }

    private fun used(mix: List<SongsModel>) = change { s ->
        s.copy(
            usedEpisodes = (mix.filter { it.isEpisode }.map { it.url } + s.usedEpisodes).distinct().take(KEEP_EPISODES),
            usedSongs = (mix.filterNot { it.isEpisode }.map { it.url } + s.usedSongs).distinct().take(KEEP_SONGS),
        )
    }
}
