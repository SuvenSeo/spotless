package com.music.spotui.data.library

import android.content.Context
import android.net.Uri
import app.myspoti.api.Playlist
import app.myspoti.api.Track
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.ScreenCache
import com.music.spotui.data.ask.AskText
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.LocalItem
import com.music.spotui.data.local.LocalPlaylists
import java.io.File

/** One row of a playlist as the doctor sees it: enough to find it again and to judge it. */
data class DoctorTrack(
    val uri: String,
    val uid: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val playable: Boolean = true,
) {
    val trackId: String get() = if (uri.startsWith("spotify:track:")) uri.removePrefix("spotify:track:") else ""

    /** The same song counted once: its Spotify id, or its uri for anything Spotify does not name. */
    val key: String get() = trackId.ifBlank { uri }
}

/** A playlist read in full (or as much of it as could be read: [complete] false when offline). */
data class DoctorPlaylist(
    val id: String,
    val name: String,
    val editable: Boolean,
    val tracks: List<DoctorTrack>,
    val complete: Boolean = true,
    val description: String = "",
) {
    val uri: String get() = "spotify:playlist:$id"
}

/** What the doctor found, one finding per line in the screen. */
sealed class DoctorFinding {
    abstract val key: String

    /** A song more than once inside one playlist; [uids] are the repeats after the first. */
    data class Duplicates(val playlist: DoctorPlaylist, val titles: List<String>, val uids: List<String>) : DoctorFinding() {
        override val key: String get() = "dupes:${playlist.id}"
    }

    /** Two playlists holding exactly the same tracks, under the same name. */
    data class SameTwice(val first: DoctorPlaylist, val second: DoctorPlaylist) : DoctorFinding() {
        override val key: String get() = "twice:${first.id}:${second.id}"
    }

    /** Two playlists that are the same list in another order (or nearly the same). */
    data class NearIdentical(
        val first: DoctorPlaylist,
        val second: DoctorPlaylist,
        val shared: Int,
        val onlyFirst: Int,
        val onlySecond: Int,
    ) : DoctorFinding() {
        override val key: String get() = "near:${first.id}:${second.id}"
    }

    /** Rows Spotify marks not playable any more (removed, blocked by region). */
    data class Unplayable(val playlist: DoctorPlaylist, val titles: List<String>, val uids: List<String>) : DoctorFinding() {
        override val key: String get() = "unplayable:${playlist.id}"
    }

    /** A playlist that holds nothing. */
    data class Empty(val playlist: DoctorPlaylist) : DoctorFinding() {
        override val key: String get() = "empty:${playlist.id}"
    }

    /** A playlist nothing has played and that was last opened over a year ago. */
    data class Stale(val playlist: DoctorPlaylist, val lastUsedMs: Long) : DoctorFinding() {
        override val key: String get() = "stale:${playlist.id}"
    }

    /** A phone playlist pointing at files that are no longer on the phone. */
    data class MissingLocalFile(val playlistId: String, val playlistName: String, val keys: List<String>, val titles: List<String>) : DoctorFinding() {
        override val key: String get() = "local:$playlistId"
    }
}

/**
 * The rules of the Playlist doctor, on plain data: duplicates inside a playlist, the same playlist
 * saved twice, near-identical ones (same songs, another order), unplayable rows, empty and stale
 * playlists. [PlaylistDoctor] reads the playlists and performs the action a finding offers; this
 * object only judges, so it is tested without a phone.
 */
object DoctorRules {
    const val STALE_MS = 365L * 24 * 3_600_000
    const val NEAR = 0.9
    /** Below a few songs, "the same list" is a coincidence (two playlists of one song). */
    const val NEAR_MIN_SONGS = 3

    fun find(
        playlists: List<DoctorPlaylist>,
        lastUsed: Map<String, Long>,
        nowMs: Long = System.currentTimeMillis(),
        staleMs: Long = STALE_MS,
    ): List<DoctorFinding> {
        val out = ArrayList<DoctorFinding>()
        out += duplicates(playlists)
        out += unplayable(playlists)
        out += empty(playlists)
        out += stale(playlists, lastUsed, nowMs, staleMs)
        out += identical(playlists)
        return out
    }

    private fun duplicates(playlists: List<DoctorPlaylist>): List<DoctorFinding> = playlists.mapNotNull { p ->
        val seen = HashSet<String>()
        val titles = LinkedHashSet<String>()
        val uids = ArrayList<String>()
        for (t in p.tracks) {
            if (!seen.add(t.key)) {
                titles += t.title
                if (t.uid.isNotBlank()) uids += t.uid
            }
        }
        if (titles.isEmpty() || !p.editable || !p.complete) null else DoctorFinding.Duplicates(p, titles.toList(), uids)
    }

    private fun unplayable(playlists: List<DoctorPlaylist>): List<DoctorFinding> = playlists.mapNotNull { p ->
        val rows = p.tracks.filter { !it.playable }
        if (rows.isEmpty() || !p.editable || !p.complete) return@mapNotNull null
        val titles = rows.map { it.title }.distinct().take(6)
        DoctorFinding.Unplayable(p, titles, rows.mapNotNull { it.uid.takeIf { u -> u.isNotBlank() } })
    }

    private fun empty(playlists: List<DoctorPlaylist>): List<DoctorFinding> = playlists
        .filter { it.complete && it.tracks.isEmpty() && it.editable }
        .map { DoctorFinding.Empty(it) }

    private fun stale(
        playlists: List<DoctorPlaylist>,
        lastUsed: Map<String, Long>,
        nowMs: Long,
        staleMs: Long,
    ): List<DoctorFinding> = playlists.mapNotNull { p ->
        val used = lastUsed[p.id] ?: 0L
        // No sign of use at all is not "untouched for a year": it may be new.
        if (used == 0L || nowMs - used < staleMs || !p.editable) null else DoctorFinding.Stale(p, used)
    }

    private fun identical(playlists: List<DoctorPlaylist>): List<DoctorFinding> {
        val out = ArrayList<DoctorFinding>()
        // Only pairs the user can act on: at least one of the two is a playlist of their own.
        val usable = playlists.filter { it.complete && it.tracks.isNotEmpty() && it.editable }
        for (i in usable.indices) {
            val a = usable[i]
            val setA = a.tracks.mapTo(HashSet()) { it.key }
            for (j in i + 1 until usable.size) {
                val b = usable[j]
                val setB = b.tracks.mapTo(HashSet()) { it.key }
                val shared = setA.count { it in setB }
                if (shared == 0) continue
                val same = shared == setA.size && shared == setB.size
                if (same) {
                    if (AskText.fold(a.name) == AskText.fold(b.name)) out += DoctorFinding.SameTwice(a, b)
                    else if (shared >= NEAR_MIN_SONGS) out += DoctorFinding.NearIdentical(a, b, shared, 0, 0)
                    continue
                }
                val union = setA.size + setB.size - shared
                val jaccard = shared.toDouble() / union
                if (jaccard >= NEAR && minOf(setA.size, setB.size) >= NEAR_MIN_SONGS) {
                    out += DoctorFinding.NearIdentical(a, b, shared, setA.size - shared, setB.size - shared)
                }
            }
        }
        return out
    }
}

/** Reads the playlists, and does what a finding offers: through the same calls the app edits with. */
object PlaylistDoctor {
    private const val CHUNK = 100

    /** A playlist row as the library lists it, for when the API cannot answer (offline). */
    private data class FallbackPlaylist(val id: String, val name: String, val editable: Boolean, val tracks: List<DoctorTrack>)

    /**
     * Every playlist of the library, read in full, with [onProgress] as each one is done. Offline,
     * the pages kept on storage are used instead (and marked incomplete).
     */
    suspend fun snapshots(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<DoctorPlaylist> {
        val api = MyspotiRuntime.api
        val mine: List<Playlist> = runCatching { api.playlists.mine() }.getOrNull().orEmpty()
        val listed = if (mine.isNotEmpty()) mine.map { FallbackPlaylist(it.uri.substringAfterLast(':'), it.name, it.editable, emptyList()) } else offlineList()
        val out = ArrayList<DoctorPlaylist>(listed.size)
        listed.forEachIndexed { i, p ->
            val rows = readTracks(p.id)
            out += DoctorPlaylist(
                id = p.id, name = p.name, editable = p.editable,
                tracks = rows.first, complete = rows.second,
            )
            onProgress(i + 1, listed.size)
        }
        return out
    }

    /** The library as last saved, for a phone that cannot ask Spotify right now. */
    private fun offlineList(): List<FallbackPlaylist> {
        val entries = Api.HomeCache.libraryRoot ?: ScreenCache.libraryRoot.read().orEmpty()
        return entries.filter { it.isPlaylist && it.uri.startsWith("spotify:playlist:") }.map {
            FallbackPlaylist(it.uri.substringAfterLast(':'), it.name, editable = false, emptyList())
        }
    }

    /** A playlist's rows from the network, else from its page on storage; second = whether it is whole. */
    private suspend fun readTracks(id: String): Pair<List<DoctorTrack>, Boolean> {
        val uri = "spotify:playlist:$id"
        val live = runCatching {
            val out = ArrayList<DoctorTrack>()
            var offset = 0
            while (true) {
                val page = MyspotiRuntime.api.playlists.tracks(uri, offset, CHUNK)
                page.items.forEach { out += doctorRow(it) }
                offset = page.nextOffset ?: break
            }
            out
        }.getOrNull()
        if (live != null) return live to true
        val saved = runCatching { ScreenCache.page(id).read() ?: ScreenCache.offlinePage(id).read() }.getOrNull()
        return saved?.tracks?.map { doctorRow(it) }.orEmpty() to false
    }

    private fun doctorRow(t: Track) = DoctorTrack(
        uri = t.uri, uid = t.uid.orEmpty(), title = t.name,
        artist = t.artists.joinToString(", ") { it.name }, album = t.album?.name.orEmpty(),
        durationMs = t.durationMs, playable = t.playable,
    )

    private fun doctorRow(s: SongsModel) = DoctorTrack(
        uri = if (s.spotifyTrackId.isNotBlank()) "spotify:track:${s.spotifyTrackId}" else s.url,
        uid = s.rowUid, title = s.title, artist = s.singer, album = s.album,
        durationMs = s.durationMs.toLong(), playable = s.playable && !s.isUnmatchedLocal,
    )

    private val SongsModel.isUnmatchedLocal: Boolean get() = url.startsWith("spotify:local:")

    /** When each playlist was last played from on this phone (a saved page is not a listen). */
    fun lastUsed(): Map<String, Long> {
        val out = HashMap<String, Long>()
        runCatching {
            for (listen in ListenHistory.everything()) {
                val ctx = listen.context
                if (!ctx.startsWith("spotify:playlist:")) continue
                val id = ctx.substringAfterLast(':')
                out[id] = maxOf(out[id] ?: 0L, listen.startedAtMs)
            }
        }
        return out
    }

    /** The phone playlists holding files that are no longer on the phone. */
    fun missingLocalFiles(context: Context): List<DoctorFinding> = LocalPlaylists.playlists.values.mapNotNull { list ->
        val gone = list.items.filter { gone(context, it) }
        if (gone.isEmpty()) null else DoctorFinding.MissingLocalFile(
            list.id, list.name, gone.map { it.key }, gone.map { it.title }.distinct().take(6),
        )
    }

    private fun gone(context: Context, item: LocalItem): Boolean = runCatching {
        val uri = Uri.parse(item.uri)
        when (uri.scheme) {
            "file" -> uri.path?.let { !File(it).isFile } ?: true
            else -> context.contentResolver.openFileDescriptor(uri, "r")?.use { false } ?: true
        }
    }.getOrDefault(true)

    // ── Actions, on the same API calls the app's playlist edits use ──

    /** Removes the rows named by [uids] (the repeats, the unplayable ones), keeping the first. */
    suspend fun removeRows(playlistId: String, uids: List<String>): Boolean {
        if (uids.isEmpty()) return false
        val uri = "spotify:playlist:$playlistId"
        val ok = runCatching {
            uids.chunked(CHUNK).forEach { MyspotiRuntime.api.playlists.removeTracks(uri, it) }
            true
        }.getOrDefault(false)
        if (ok) Api.HomeCache.invalidatePlaylist(playlistId)
        return ok
    }

    /**
     * Merges [source] into [target]: the songs the target lacks are added (in the source's order),
     * then the source is deleted. A failure adding leaves the source in place.
     */
    suspend fun merge(target: DoctorPlaylist, source: DoctorPlaylist): Boolean {
        if (!target.editable && !source.editable) return false
        val have = target.tracks.mapTo(HashSet()) { it.key }
        val add = source.tracks.filter { it.uri.startsWith("spotify:track:") && it.key !in have }
            .map { it.uri }.distinct()
        val added = runCatching {
            add.chunked(CHUNK).forEach { MyspotiRuntime.api.playlists.addTracks(target.uri, it) }
            true
        }.getOrDefault(false)
        if (!added) return false
        Api.HomeCache.invalidatePlaylist(target.id)
        return delete(source.id)
    }

    /** Deletes a playlist (the owner's delete: it can be restored from Spotify for 90 days). */
    suspend fun delete(playlistId: String): Boolean {
        val ok = runCatching { MyspotiRuntime.api.playlists.delete("spotify:playlist:$playlistId") }.isSuccess
        if (ok) {
            Api.HomeCache.invalidatePlaylist(playlistId)
            Api.HomeCache.libraryRoot = null
        }
        return ok
    }

    /** Removes files that are gone from a phone playlist. */
    suspend fun removeLocalFiles(playlistId: String, keys: List<String>): Boolean =
        keys.isNotEmpty() && LocalPlaylists.removeAll(playlistId, keys.toSet())

    /** Every playlist, with its rows in order, for the backup file. */
    suspend fun backup(playlists: List<DoctorPlaylist>): String =
        PlaylistBackup.encode(
            playlists.map { p ->
                PlaylistBackup.Playlist(
                    name = p.name,
                    description = p.description,
                    tracks = p.tracks.map {
                        PlaylistBackup.Track(it.uri, it.title, it.artist, it.album, it.durationMs)
                    },
                )
            },
        )

    /**
     * Restores a backup: a playlist whose name is already taken is left alone; the others are
     * created and filled. Returns how many were created and how many songs were added.
     */
    suspend fun restore(json: String, existing: List<DoctorPlaylist>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Pair<Int, Int> {
        val parsed = PlaylistBackup.decode(json) ?: return 0 to 0
        val taken = existing.mapTo(HashSet()) { AskText.fold(it.name) }
        var created = 0
        var songs = 0
        parsed.forEachIndexed { i, p ->
            onProgress(i + 1, parsed.size)
            val name = p.name.trim().ifBlank { "Restored" }
            if (!taken.add(AskText.fold(name))) return@forEachIndexed
            val uri = runCatching { MyspotiRuntime.api.playlists.create(name, null) }.getOrNull() ?: return@forEachIndexed
            created++
            val uris = p.tracks.map { it.uri }.filter { it.startsWith("spotify:track:") }
            runCatching { uris.chunked(CHUNK).forEach { MyspotiRuntime.api.playlists.addTracks(uri, it) } }
                .onSuccess { songs += uris.size }
        }
        Api.HomeCache.libraryRoot = null
        return created to songs
    }
}
