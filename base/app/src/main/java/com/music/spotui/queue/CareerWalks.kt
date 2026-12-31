package com.music.spotui.queue

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.local.ListenHistory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** An artist's albums in order, what was heard of them, and the place the walk is at. */
@Serializable
data class CareerWalk(
    val artistId: String,
    val artist: String,
    val cover: String = "",
    /** Every release kept, singles too: what the walk plays is [walk]. */
    val releases: List<CareerAlbum> = emptyList(),
    val singles: Boolean = false,
    /** The walk passes over albums heard already. */
    val skipHeard: Boolean = false,
    /** Album id → the songs heard of it, by title. */
    val heard: Map<String, Set<String>> = emptyMap(),
    val albumId: String = "",
    val trackId: String = "",
    val positionMs: Long = 0L,
    val started: Boolean = false,
    val updatedAt: Long = 0L,
) {
    fun walk(): List<CareerAlbum> = CareerRules.walk(releases, singles)
    fun heardOf(album: CareerAlbum): Int = heard[album.id]?.size ?: 0
    fun isHeard(album: CareerAlbum): Boolean = CareerRules.isHeard(heardOf(album), album.songs)
}

/** Career walks: kept on this phone, one for each artist, for as long as it takes. */
object CareerWalks {
    private const val FILE = "careers"
    private const val PAGE = 50
    /** As the artist page's own cap: beyond it nobody is walking. */
    private const val MOST = 1_000
    private val kind = ListSerializer(CareerWalk.serializer())

    private var held by mutableStateOf<List<CareerWalk>>(emptyList())
    private var owner: String? = null

    private fun load() {
        val who = QueueStore.owner()
        if (owner == who) return
        owner = who
        held = QueueStore.read(who, FILE, kind).orEmpty()
    }

    internal fun forget() { held = emptyList(); owner = null }

    /** The walks under way, the one played last first. */
    val started: List<CareerWalk> get() { load(); return held.filter { it.started }.sortedByDescending { it.updatedAt } }

    fun of(artistId: String): CareerWalk? { load(); return held.firstOrNull { it.artistId == artistId } }

    private fun put(walk: CareerWalk) {
        held = held.filterNot { it.artistId == walk.artistId } + walk
        QueueStore.write(owner ?: QueueStore.owner(), FILE, kind, held)
    }

    /**
     * Reads the artist's releases again (a new album joins the walk) and counts what this phone had
     * heard of them before. False: Spotify did not answer; a walk kept before stays as it was. On the main thread.
     */
    suspend fun refresh(artistId: String, name: String): Boolean {
        load()
        val who = owner
        val found = withContext(Dispatchers.IO) { releases(artistId) } ?: return false
        val known = of(artistId)
        val artist = name.ifBlank { known?.artist.orEmpty() }
        val before = withContext(Dispatchers.Default) {
            val plays = ListenHistory.all().filter { it.episode != true }
                .map { CareerRules.Play(it.title, it.album, it.artists, it.context) }
                .filter { p -> p.contextUri.startsWith("spotify:album:") || p.artists.any { it.trim().equals(artist.trim(), ignoreCase = true) } }
            CareerRules.walk(found, singles = true).associate { it.id to CareerRules.heardBefore(it, artist, plays) }
        }
        // The account changed while Spotify was asked: this is no longer its list.
        if (who != QueueStore.owner() || who != owner) return false
        val now = of(artistId) ?: CareerWalk(artistId, artist)
        val sizes = now.releases.associate { it.id to it.songs }
        put(now.copy(
            artist = artist.ifBlank { now.artist },
            cover = found.firstOrNull()?.cover ?: now.cover,
            // An album opened once has its real number of songs; the list may give none.
            releases = found.map { if (it.songs == 0) it.copy(songs = sizes[it.id] ?: 0) else it },
            heard = (now.heard.keys + before.keys).associateWith { now.heard[it].orEmpty() + before[it].orEmpty() }.filterValues { it.isNotEmpty() },
        ))
        return true
    }

    private suspend fun releases(artistId: String): List<CareerAlbum>? = try {
        val catalog = MyspotiRuntime.api.catalog
        val out = ArrayList<app.myspoti.api.Album>()
        var offset: Int? = 0
        while (offset != null && out.size < MOST) {
            val page = catalog.discography("spotify:artist:$artistId", offset, PAGE)
            if (page.items.isEmpty()) break
            out += page.items
            offset = page.nextOffset
        }
        out.map { a ->
            CareerAlbum(
                id = a.uri.substringAfterLast(':'), name = a.name, date = a.releaseDate.orEmpty().take(10),
                cover = a.images.minByOrNull { kotlin.math.abs((it.width ?: 300) - 300) }?.url.orEmpty(),
                songs = a.trackCount, type = a.type,
            )
        }.takeIf { it.isNotEmpty() }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        app.myspoti.host.android.Logbook.log("career walk: the releases of $artistId could not be read: ${error::class.simpleName}")
        null
    }

    fun setSingles(artistId: String, on: Boolean) {
        val walk = of(artistId) ?: return
        put(walk.copy(singles = on))
        // The run in the player follows the walk as it is now, from the album it is at.
        of(artistId)?.let { AlbumRun.replaceWalk(artistId, albumsOf(it)) }
    }

    fun setSkipHeard(artistId: String, on: Boolean) { of(artistId)?.let { put(it.copy(skipHeard = on)) } }

    private fun albumsOf(walk: CareerWalk): List<RunAlbum> = walk.walk().map { RunAlbum(it.id, it.name, walk.artist, it.cover) }

    /** Plays the walk: where it was left, or from [albumId] when one is picked. */
    fun play(artistId: String, albumId: String? = null) {
        val walk = of(artistId) ?: return
        val albums = albumsOf(walk)
        if (albums.isEmpty()) return
        val here = walk.albumId.takeIf { id -> walk.started && albums.any { it.id == id } }
        val target = albumId ?: here ?: albums.first().id
        val goesOn = target == here && albumId == null
        put(walk.copy(started = true, albumId = target, trackId = if (goesOn) walk.trackId else "", positionMs = if (goesOn) walk.positionMs else 0L, updatedAt = System.currentTimeMillis()))
        AlbumRun.walk(artistId, albums, target, if (goesOn) walk.trackId else "", if (goesOn) walk.positionMs else 0L)
    }

    /** The walk goes back to its first album; what was heard stays heard. */
    fun startOver(artistId: String) {
        val walk = of(artistId) ?: return
        put(walk.copy(albumId = "", trackId = "", positionMs = 0L, started = false))
    }

    /** The walk and everything kept of it goes. */
    fun remove(artistId: String) {
        load()
        if (AlbumRun.state?.artistId == artistId) AlbumRun.stop()
        held = held.filterNot { it.artistId == artistId }
        QueueStore.write(owner ?: QueueStore.owner(), FILE, kind, held)
    }

    // ── The player's side (AlbumRun) ──

    /** The album was opened: its number of songs is known now. */
    internal fun opened(artistId: String, albumId: String, songs: Int) {
        val walk = of(artistId.ifBlank { return }) ?: return
        put(walk.copy(
            releases = walk.releases.map { if (it.id == albumId && songs > 0) it.copy(songs = songs) else it },
            albumId = albumId, started = true, updatedAt = System.currentTimeMillis(),
        ))
    }

    private var writtenAt = 0L

    /** A song of [albumId] plays: the place is kept, and past its middle the song counts as heard. */
    internal fun heard(artistId: String, albumId: String, now: PlaybackFollow.Now) {
        val walk = of(artistId.ifBlank { return }) ?: return
        val title = CareerRules.songTitle(now.title)
        val counts = title.isNotBlank() && now.durationMs > 0 && now.positionMs * 2 >= now.durationMs && title !in walk.heard[albumId].orEmpty()
        val moved = walk.trackId != now.trackId || walk.albumId != albumId
        val next = walk.copy(
            albumId = albumId, trackId = now.trackId, positionMs = now.positionMs, updatedAt = System.currentTimeMillis(),
            heard = if (counts) walk.heard + (albumId to walk.heard[albumId].orEmpty() + title) else walk.heard,
        )
        val at = android.os.SystemClock.elapsedRealtime()
        if (counts || moved || !now.playing || at - writtenAt > 15_000L) { writtenAt = at; put(next) }
        else held = held.map { if (it.artistId == artistId) next else it }
    }

    /** The album that follows [albumId] in the walk, null after the last. */
    internal fun after(artistId: String, albumId: String): String? {
        val walk = of(artistId) ?: return null
        val list = walk.walk()
        // A single playing when singles were switched off: the walk goes on with what came out after it.
        val rest = if (list.any { it.id == albumId }) list else {
            val everything = CareerRules.walk(walk.releases, singles = true)
            val later = everything.drop(everything.indexOfFirst { it.id == albumId } + 1).mapTo(HashSet()) { it.id }
            list.filter { it.id in later }
        }
        return CareerRules.next(rest, albumId, walk::isHeard, walk.skipHeard)?.id
    }
}
