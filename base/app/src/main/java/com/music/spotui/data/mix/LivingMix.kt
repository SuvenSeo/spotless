/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.mix

import com.music.spotui.data.ask.AskParser
import com.music.spotui.data.ask.AskRanking
import com.music.spotui.data.ask.AskTrack
import com.music.spotui.data.index.IndexedItem
import kotlinx.serialization.Serializable

/** Where a mix takes its songs from: always the songs this phone already knows. */
enum class MixSource { EVERYTHING, LIKED, DOWNLOADED, PLAYED, UNPLAYED }

/** What a mix puts first. [DAILY] is another draw each day, and the same one all day. */
enum class MixSort { DAILY, NEWEST, OLDEST, MOST_PLAYED, LEAST_PLAYED, LONGEST_UNHEARD }

/**
 * A mix that is a rule rather than a list: its songs are worked out again as the library and the
 * listening change. [words] is a question as "Ask your library" reads one ("by Queen", "not played
 * in 3 months"); empty keeps every song of the [source].
 */
@Serializable
data class LivingMix(
    val id: String,
    val name: String,
    val source: MixSource = MixSource.EVERYTHING,
    val words: String = "",
    val sort: MixSort = MixSort.DAILY,
    val limit: Int = 25,
    val onHome: Boolean = true,
) {
    /** The key of its shelf on Home; the id never changes, so neither does the shelf's place. */
    val shelfKey: String get() = SHELF + id

    companion object {
        const val SHELF = "mix:"
    }
}

/** Works a [LivingMix] out from the ask index and the library index. No clock and no storage of its own. */
object MixRules {
    val LIMITS = listOf(10, 25, 50, 100)

    /**
     * The songs of [mix] now. [rows] are the library index's, by uri: likes, downloads and plays are
     * read there, never from [tracks], which may be an older copy. [day] numbers the days for
     * [MixSort.DAILY]; [keeps] is what the person hides everywhere (explicit songs, hidden songs).
     */
    fun songs(
        mix: LivingMix,
        tracks: List<AskTrack>,
        rows: Map<String, IndexedItem>,
        nowMs: Long,
        day: Long,
        keeps: (AskTrack, IndexedItem?) -> Boolean = { _, _ -> true },
    ): List<AskTrack> {
        val query = AskParser.parse(mix.words, nowMs)
        val found = ArrayList<AskTrack>()
        for (stored in tracks) {
            if (stored.trackId.isBlank() || !stored.playable) continue
            val row = rows[stored.uri]
            if (!inSource(mix.source, row) || !keeps(stored, row)) continue
            val track = stored.withCurrentPlays(row)
            if (!query.isEmpty && AskRanking.score(track, query) == null) continue
            found += track
        }
        // "Most played" is an order in a question, and stays one in a mix.
        val sort = if (query.mostPlayed) MixSort.MOST_PLAYED else mix.sort
        // The day's draw first, so songs that tie in any other order take turns too.
        val drawn = found.sortedWith(compareBy({ drawOf(mix.id, day, it.key) }, { it.key }))
        val ordered = when (sort) {
            MixSort.DAILY -> drawn
            MixSort.NEWEST -> drawn.sortedByDescending { it.addedAt }
            MixSort.OLDEST -> drawn.sortedWith(compareBy({ it.addedAt.isBlank() }, { it.addedAt }))
            MixSort.MOST_PLAYED -> drawn.filter { it.playCount > 0 }.sortedByDescending { it.playCount }
            MixSort.LEAST_PLAYED -> drawn.sortedBy { it.playCount }
            MixSort.LONGEST_UNHEARD -> drawn.sortedBy { it.lastPlayed }
        }
        return ordered.take(mix.limit.coerceIn(1, LIMITS.last()))
    }

    private fun inSource(source: MixSource, row: IndexedItem?): Boolean = when (source) {
        MixSource.EVERYTHING -> true
        MixSource.LIKED -> row != null && "liked" in row.sources
        MixSource.DOWNLOADED -> row?.downloaded == true
        MixSource.PLAYED -> (row?.playCount ?: 0) > 0
        MixSource.UNPLAYED -> (row?.playCount ?: 0) == 0
    }

    /** A song's place in the day's draw. */
    internal fun drawOf(mix: String, day: Long, key: String): Int {
        var h = "$mix|$day|$key".hashCode()
        h = (h xor (h ushr 16)) * -0x7a143595
        h = (h xor (h ushr 13)) * -0x3d4d51cb
        return h xor (h ushr 16)
    }
}
