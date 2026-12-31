package com.music.spotui.queue

import com.music.spotui.data.entity.SongsModel

/** How a commute mix is put together: new episodes and songs in turn, about as long as the trip. */
object CommuteRules {
    val LENGTHS = listOf(20, 30, 45, 60, 90)
    val SONGS_BETWEEN = 1..4

    /** The episodes of each show in turn, each show's newest first: no show is heard twice before every other had its go. */
    fun inTurn(shows: List<List<SongsModel>>): List<SongsModel> {
        val queues = shows.map { ArrayDeque(it) }
        return buildList {
            while (queues.any { it.isNotEmpty() }) queues.forEach { q -> q.removeFirstOrNull()?.let(::add) }
        }
    }

    /**
     * [shows]: for each show chosen, in the order chosen, its episodes newest first. [songs]: the music,
     * in the order it may play. [usedEpisodes] / [usedSongs]: what the last mixes held (urls): those
     * episodes are not new any more, those songs come last.
     *
     * An episode longer than what is left is passed over for the next that fits; when none fits an empty mix, the
     * shortest one opens it all the same, since a mix with no news is not what was asked for. The
     * last song may run past the end, so the music does not stop before the trip does.
     */
    fun build(
        shows: List<List<SongsModel>>,
        songs: List<SongsModel>,
        minutes: Int,
        songsBetween: Int,
        usedEpisodes: Set<String> = emptySet(),
        usedSongs: Set<String> = emptySet(),
    ): List<SongsModel> {
        val budget = minutes.coerceAtLeast(1) * 60_000L
        val news = inTurn(shows.map { show ->
            show.filter { it.isEpisode && it.playable && !it.played && it.durationMs > 0 && it.url !in usedEpisodes }.take(PER_SHOW)
        }).distinctBy { it.url }.toMutableList()
        val fresh = songs.filter { !it.isEpisode && it.playable && it.spotifyTrackId.isNotBlank() }.distinctBy { it.spotifyTrackId }
        val music = ArrayDeque(fresh.filter { it.url !in usedSongs } + fresh.filter { it.url in usedSongs })
        val each = songsBetween.coerceIn(SONGS_BETWEEN)
        val out = ArrayList<SongsModel>()
        var total = 0L
        fun put(s: SongsModel) { out += s; total += s.durationMs.coerceAtLeast(0).let { if (it == 0) UNKNOWN_SONG_MS else it.toLong() } }
        while (total < budget) {
            val left = budget - total
            val episode = news.firstOrNull { it.durationMs <= left } ?: if (out.isEmpty()) news.minByOrNull { it.durationMs } else null
            if (episode != null) { news.remove(episode); put(episode) }
            var added = 0
            // With no episode left the music plays on to the end of the trip.
            while (total < budget && (added < each || episode == null)) { put(music.removeFirstOrNull() ?: break); added++ }
            if (episode == null && added == 0) break
            if (episode == null) break
        }
        return out
    }

    private const val PER_SHOW = 3
    private const val UNKNOWN_SONG_MS = 210_000L

    fun totalMs(mix: List<SongsModel>): Long = mix.sumOf { it.durationMs.toLong().coerceAtLeast(0L) }
}
