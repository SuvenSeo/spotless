package com.music.spotui.data.ask

import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.IndexKind
import com.music.spotui.data.index.IndexedItem
import kotlin.math.max

/**
 * One song of the ask index: what a question can ask about it, and what a result row draws.
 * [lyrics] are the song's lines without timings, folded once when the index is built.
 */
data class AskTrack(
    val uri: String,
    val trackId: String,
    val title: String,
    val artists: List<String>,
    val album: String = "",
    val albumId: String = "",
    val durationMs: Long = 0L,
    val year: Int = 0,
    val addedAt: String = "",
    val coverUri: String = "",
    val explicit: Boolean = false,
    val playable: Boolean = true,
    val playCount: Int = 0,
    val lastPlayed: Long = 0L,
    val lyrics: List<String> = emptyList(),
) {
    val artistLine: String get() = artists.joinToString(", ")

    /** The index key: the Spotify id, or the folded title and artist for a file Spotify does not know. */
    val key: String get() = trackId.ifBlank { AskText.fold("$title|${artists.firstOrNull().orEmpty()}") }

    /** Listening history is projected at search time, never trusted from a cached song. */
    internal fun withCurrentPlays(row: IndexedItem?): AskTrack {
        val count = row?.playCount ?: 0
        val last = row?.lastPlayed ?: 0L
        return if (playCount == count && lastPlayed == last) this else copy(playCount = count, lastPlayed = last)
    }

    fun toSong(): SongsModel {
        val id = uri.hashCode() and 0x7fffffff
        return SongsModel(
            id = id,
            title = title,
            album = album,
            singer = artistLine,
            coverUri = coverUri,
            url = uri,
            spotifyTrackId = trackId,
            explicit = explicit,
            durationMs = durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            albumId = albumId,
            addedAt = addedAt,
            playable = playable,
        )
    }
}

/**
 * Folds every source the app already keeps on the phone into one list of songs, once each:
 * the liked songs and the playlist pages on storage (covers and album pages with them), the
 * library index (plays counted here, years from album pages) and the lyrics kept on disk.
 */
object AskIndexBuilder {
    fun build(
        songs: Iterable<SongsModel>,
        rows: Iterable<IndexedItem>,
        lyrics: Map<String, List<String>>,
        albumYears: Map<String, Int> = emptyMap(),
    ): List<AskTrack> {
        val byKey = LinkedHashMap<String, AskTrack>(2_048)
        for (song in songs) {
            if (song.isEpisode) continue
            val trackId = song.spotifyTrackId
            val artists = splitArtists(song.singer)
            val key = trackId.ifBlank { AskText.fold("${song.title}|${artists.firstOrNull().orEmpty()}") }
            if (key.isBlank() || byKey.containsKey(key)) continue
            byKey[key] = AskTrack(
                uri = if (trackId.isNotBlank()) "spotify:track:$trackId" else song.url,
                trackId = trackId, title = song.title, artists = artists, album = song.album,
                albumId = song.albumId, durationMs = song.durationMs.toLong(), addedAt = song.addedAt,
                coverUri = song.coverUri, explicit = song.explicit, playable = song.playable,
            )
        }

        for (row in rows) {
            if (row.kind != IndexKind.TRACK) continue
            val trackId = IndexedItem.trackId(row.uri)
            if (trackId.isBlank()) continue
            val existing = byKey[trackId]
            if (existing != null) {
                byKey[trackId] = existing.copy(
                    playCount = max(existing.playCount, row.playCount),
                    lastPlayed = max(existing.lastPlayed, row.lastPlayed),
                    year = existing.year.takeIf { it > 0 } ?: row.year,
                )
            } else {
                byKey[trackId] = AskTrack(
                    uri = row.uri, trackId = trackId, title = row.name, artists = row.artists,
                    album = row.album, durationMs = row.durationMs, year = row.year,
                    addedAt = row.addedAt, explicit = row.explicit, playCount = row.playCount,
                    lastPlayed = row.lastPlayed,
                )
            }
        }

        return byKey.values.map { t ->
            val year = t.year.takeIf { it > 0 } ?: albumYears[AskText.fold(t.album)].orZero()
            val lines = lyrics[t.key]
                ?: (if (t.title.isNotBlank()) lyrics[AskText.fold("${t.title}|${t.artists.firstOrNull().orEmpty()}")] else null)
            if (year == t.year && lines.isNullOrEmpty()) t
            else t.copy(year = year, lyrics = (lines ?: t.lyrics).map { AskText.fold(it) }.filter { it.isNotBlank() })
        }
    }

    private fun Int?.orZero(): Int = this ?: 0

    /** "A, B" with a comma in a name ("Tyler, The Creator") kept whole when there is no id to split on. */
    internal fun splitArtists(line: String): List<String> =
        line.split(", ").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(line.trim()).filter { it.isNotBlank() } }
}

/**
 * Answers a parsed question against the index. Each clause scores 0..1 (null = the song does not
 * match); the groups are and-ed inside and or-ed between, and the best group's lowest clause is
 * the song's score, so an answer ordered by score is ordered by how well it answers.
 */
object AskRanking {
    const val ARTIST_MIN = 0.68
    const val TEXT_MIN = 0.55
    /** Below this a lyric fragment is not evidence the song is the one remembered. */
    const val LYRIC_MIN = 0.6
    const val DEFAULT_LIMIT = 60

    fun answer(tracks: List<AskTrack>, query: AskQuery, limit: Int = DEFAULT_LIMIT): List<AskTrack> {
        // "Most played" alone asks for no filter at all: every song, the played ones first.
        if (query.isEmpty && !query.mostPlayed) return emptyList()
        val scored = ArrayList<Pair<AskTrack, Double>>()
        for (track in tracks) {
            val score = score(track, query) ?: continue
            scored += track to score
        }
        val order = when {
            query.mostPlayed -> compareByDescending<Pair<AskTrack, Double>> { it.first.playCount }
                .thenByDescending { it.second }
                .thenBy { it.first.title.lowercase() }
            else -> compareByDescending<Pair<AskTrack, Double>> { it.second }
                .thenByDescending { it.first.playCount }
                .thenBy { it.first.title.lowercase() }
        }
        return scored.sortedWith(order).take(limit).map { it.first }
    }

    /** How well [track] answers [query], or null when it does not. */
    fun score(track: AskTrack, query: AskQuery): Double? {
        if (query.isEmpty && !query.mostPlayed) return null
        var best: Double? = null
        for (group in query.groups) {
            // An empty group (only the order was asked for) keeps every song.
            if (group.isEmpty()) {
                best = 1.0
                continue
            }
            var lowest = 1.0
            var failed = false
            for (clause in group) {
                val s = clauseScore(track, clause)
                if (s == null) {
                    failed = true
                    break
                }
                if (s < lowest) lowest = s
            }
            if (!failed && (best == null || lowest > best!!)) best = lowest
        }
        return best
    }

    private fun clauseScore(track: AskTrack, clause: AskClause): Double? = when (clause) {
        is AskClause.Artist ->
            track.artists.maxOfOrNull { AskText.similarity(clause.text, it) }?.takeIf { it >= ARTIST_MIN }
        is AskClause.Year -> if (track.year == clause.year) 1.0 else null
        is AskClause.LongerThan -> if (track.durationMs > clause.ms) 1.0 else null
        is AskClause.ShorterThan -> if (track.durationMs in 1 until clause.ms) 1.0 else null
        is AskClause.NotPlayedSince -> if (track.lastPlayed < clause.sinceMs) 1.0 else null
        is AskClause.Lyric -> lyricScore(track, clause.text)
        is AskClause.Text -> textScore(track, clause.text)
    }

    private fun lyricScore(track: AskTrack, line: String): Double? {
        if (track.lyrics.isEmpty()) return null
        val words = AskText.words(line).size
        var best = 0.0
        for (l in track.lyrics) {
            val s = AskText.lineScore(line, l)
            if (s > best) best = s
            if (best >= 1.0) break
        }
        return best.takeIf { AskText.lyricMatches(it, words) && it >= LYRIC_MIN }
    }

    private fun textScore(track: AskTrack, text: String): Double? {
        val title = AskText.similarity(text, track.title)
        val artist = track.artists.maxOfOrNull { AskText.similarity(text, it) } ?: 0.0
        val album = if (track.album.isBlank()) 0.0 else AskText.similarity(text, track.album)
        val together = AskText.similarity(text, "${track.title} ${track.artistLine}")
        return maxOf(title, artist, album, together).takeIf { it >= TEXT_MIN }
    }
}
