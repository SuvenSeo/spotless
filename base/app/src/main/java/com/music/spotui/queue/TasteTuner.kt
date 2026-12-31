package com.music.spotui.queue

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.myspoti.engine.R
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.IndexKind
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.feedback.Feedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The taste tuner: how familiar or new the songs a radio and autoplay suggest may be, and which genres stay
 * out. It works on what is suggested, with what this phone knows (the library, its plays, the tags given
 * to songs); nothing is asked of anyone and nothing leaves the phone.
 */
object TasteTuner {
    private const val PREFS = "taste_tuner"
    private const val FACTS_MS = 5 * 60_000L
    private const val READ_MS = 20_000L
    /** Spotify lists its next suggestions a moment after a song has started. */
    private const val SETTLE_MS = 3_000L
    private const val FAMILIAR_EXTRA = 25

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var settings by mutableStateOf(read())
        private set
    /** A radio is being put together. */
    var building by mutableStateOf(false)
        private set

    private fun prefs() = Graph.app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun read(): TasteRules.Settings = prefs().run {
        TasteRules.Settings(
            on = getBoolean("on", false),
            reach = TasteRules.Reach.entries.firstOrNull { it.name == getString("reach", null) } ?: TasteRules.Reach.AS_IT_COMES,
            offGenres = getStringSet("off", null).orEmpty().toSet(),
        )
    }

    /** Kept, and applied to what is coming at once. */
    fun change(next: TasteRules.Settings) {
        if (next == settings) return
        settings = next
        prefs().edit().putBoolean("on", next.on).putString("reach", next.reach.name).putStringSet("off", next.offGenres).apply()
        asked.clear()
        tidySoon(0L)
    }

    // ── What the phone knows ──

    internal class Known(val artists: Set<String>, val tracks: Set<String>, val byTrack: Map<String, Set<String>>, val byArtist: Map<String, Set<String>>) {
        fun fact(song: SongsModel): TasteRules.Fact {
            val names = artistsOf(song.singer)
            val genres = byTrack[song.spotifyTrackId] ?: names.firstNotNullOfOrNull { byArtist[it] }
            return TasteRules.Fact(familiar = song.spotifyTrackId in tracks || names.any { it in artists }, genres = genres.orEmpty())
        }
    }

    private var known: Known? = null
    private var knownAt = 0L
    private var knownFor: Long? = null

    /** The names on a song's line; the whole line too, for a name with a comma in it. */
    private fun artistsOf(line: String): List<String> =
        (listOf(line) + line.split(", ")).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()

    /** The facts, read off the main thread and kept for a few minutes. */
    internal suspend fun known(): Known {
        val now = android.os.SystemClock.elapsedRealtime()
        known?.takeIf { knownFor == LibraryIndex.session && now - knownAt < FACTS_MS }?.let { return it }
        val session = LibraryIndex.session
        val items = LibraryIndex.items.value
        val read = withContext(Dispatchers.Default) {
            val artists = HashSet<String>()
            val tracks = HashSet<String>()
            val byTrack = HashMap<String, Set<String>>()
            val byArtist = HashMap<String, MutableSet<String>>()
            for (item in items.values) {
                // The user's own tags say what a song is as well as a genre does, and are often all there is.
                val words = (item.genres + item.tags).mapTo(HashSet()) { it.trim().lowercase() }.filterTo(HashSet()) { it.isNotEmpty() }
                when (item.kind) {
                    IndexKind.TRACK -> {
                        val id = item.uri.substringAfterLast(':')
                        tracks += id
                        item.artists.firstOrNull()?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let {
                            artists += it
                            if (words.isNotEmpty()) byArtist.getOrPut(it) { HashSet() } += words
                        }
                        if (words.isNotEmpty()) byTrack[id] = words
                    }
                    IndexKind.ARTIST -> item.name.trim().lowercase().takeIf { it.isNotEmpty() }?.let {
                        artists += it
                        if (words.isNotEmpty()) byArtist.getOrPut(it) { HashSet() } += words
                    }
                    else -> Unit
                }
            }
            Known(artists, tracks, byTrack, byArtist)
        }
        known = read; knownAt = now; knownFor = session
        return read
    }

    // ── What is coming ──

    /** Radio playlists Spotify gave: a list played from one of them is suggestions, all of it. */
    private val radios = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    internal fun noteRadio(playlistId: String?) { if (!playlistId.isNullOrBlank()) radios += "spotify:playlist:$playlistId" }

    /** What plays next is a radio's or autoplay's to choose, or will be once the list is over. */
    fun isRadio(contextUri: String): Boolean = contextUri in radios

    /** The rows of the queue that were suggested rather than chosen, in their order. */
    internal fun coming(): List<SongPlayer.QueueItem> {
        val next = SongPlayer.engineQueue.value.nextUp
        return if (isRadio(SongPlayer.nowPlaying.value.contextUri)) next.filter { it.provider != SongPlayer.LOCAL } else next.filter(SongPlayer::isSuggestion)
    }

    /** The songs an ended queue goes on with in the app's own player, as the tuner wants them. On the main thread. */
    internal fun tune(songs: List<SongsModel>): List<SongsModel> {
        val facts = known ?: return songs
        return TasteRules.pick(songs, settings, fact = facts::fact)
    }

    /** Rows taken out once are not asked for again, should Spotify list them once more. */
    private val asked = HashSet<String>()
    private var tidying: Job? = null

    internal fun onTrack() { if (!settings.idle) tidySoon(SETTLE_MS) }

    private fun tidySoon(wait: Long) {
        tidying?.cancel()
        if (settings.idle) return
        tidying = scope.launch {
            val facts = known()
            delay(wait)
            val rows = coming()
            if (rows.isEmpty()) return@launch
            val out = TasteRules.leaving(rows, settings) { facts.fact(it.song) }.filter { asked.add(it.uid.ifBlank { it.uri }) }
            if (out.isNotEmpty()) SongPlayer.dropComing(out)
        }
    }

    // ── A radio of its own ──

    /** The song playing, as a radio can start from it; null for an episode or a file of the phone. */
    fun seed(): SongsModel? = SongPlayer.djSong?.let { s -> if (s.spotifyTrackId.isNotBlank()) s else s.copy(spotifyTrackId = SongPlayer.currentTrackId) }
        ?.takeIf { !SongPlayer.isEpisode && it.spotifyTrackId.isNotBlank() }

    private var starting: Job? = null

    /** [seed]'s radio, tuned: the song goes on where it is and the songs after it are the ones the settings pick. */
    fun startRadio(seed: SongsModel) {
        if (building) return
        building = true
        val since = PlaybackFollow.Asked()
        starting = scope.launch {
            try {
                val id = Graph.api.radioPlaylistId("spotify:track:${seed.spotifyTrackId}")
                val page = id?.let {
                    (withTimeoutOrNull(READ_MS) { Graph.api.getPlaylistPage(it).first { r -> r !is Response.Loading } } as? Response.Success)?.data
                }
                val radio = page?.tracks.orEmpty().filter { it.spotifyTrackId.isNotBlank() && it.playable && it.spotifyTrackId != seed.spotifyTrackId }
                if (id == null || page == null || radio.isEmpty()) return@launch Feedback.show(Graph.app, R.string.queue_tuner_failed, Feedback.Kind.ERROR)
                val facts = known()
                val list = withContext(Dispatchers.Default) { TasteRules.pick(withFamiliar(radio, seed), settings, fact = facts::fact) }
                // Something else was put on, or the music paused, while the radio was read.
                if (since.overtaken()) return@launch
                if (list.isEmpty()) return@launch Feedback.show(Graph.app, R.string.queue_tuner_failed, Feedback.Kind.ERROR)
                val songs = listOf(seed) + list
                val still = SongPlayer.currentTrackId == seed.spotifyTrackId
                if (SongPlayer.isShuffleOn()) { SongPlayer.setShuffle(false); Graph.currentSongState.shuffle.value = false }
                SongPlayer.registerContextName(page.uri, page.name)
                SongPlayer.playSong(
                    "spotify:track:" + seed.spotifyTrackId, Graph.app, contextUri = page.uri,
                    order = songs.map { "spotify:track:" + it.spotifyTrackId },
                    positionMs = SongPlayer.getCurrentPosition().takeIf { still && it > 0 }, songs = songs,
                )
                Feedback.show(Graph.app, Graph.app.resources.getQuantityString(R.plurals.queue_tuner_started, list.size, list.size), Feedback.Kind.SUCCESS)
            } finally { building = false }
        }
    }

    /** Towards familiar, liked songs by the radio's own artists join it: a radio alone brings few of them. */
    private fun withFamiliar(radio: List<SongsModel>, seed: SongsModel): List<SongsModel> {
        val share = settings.reach.newShare ?: return radio
        if (!settings.on || share >= 0.5f) return radio
        val around = (radio + seed).flatMapTo(HashSet()) { artistsOf(it.singer) }
        val held = radio.mapTo(HashSet()) { it.spotifyTrackId } + seed.spotifyTrackId
        val liked = Api.LikedCache.tracks.orEmpty()
            .filter { it.playable && it.spotifyTrackId.isNotBlank() && it.spotifyTrackId !in held && artistsOf(it.singer).any(around::contains) }
            .shuffled().take(FAMILIAR_EXTRA)
        return (radio + liked).distinctBy { it.spotifyTrackId }
    }

    internal fun forget() {
        tidying?.cancel()
        starting?.cancel()
        known = null; knownFor = null
        asked.clear(); radios.clear()
    }
}
