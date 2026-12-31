package com.music.spotui.queue

import com.music.spotui.data.entity.SongsModel

/**
 * The plain rules behind the queue's tools: which moves put the songs added by hand in a new order,
 * and what of a queue a playlist can hold. No player and no Android here, so they are tested as they are.
 */
object QueueRules {
    /** [item] goes just before or [after] [anchor]. */
    data class Move<T>(val item: T, val anchor: T, val after: Boolean)

    /**
     * The fewest moves that take [current] to [target] (the same rows in another order), to be made one
     * after the other: Spotify's queue takes one row at a time, so every move saved is time saved. The
     * longest run of rows already in the right order stays where it is and the rest goes around it.
     * Empty when the two do not hold the same rows.
     */
    fun <T> moves(current: List<T>, target: List<T>): List<Move<T>> {
        if (current == target || current.size != target.size || current.toSet() != target.toSet() || current.toSet().size != current.size) return emptyList()
        val place = current.withIndex().associate { it.value to it.index }
        val kept = longestRise(target.map { place.getValue(it) }).mapTo(HashSet()) { target[it] }
        return buildList {
            target.forEachIndexed { i, row ->
                when {
                    row in kept -> Unit
                    i > 0 -> add(Move(row, target[i - 1], after = true))
                    // The rows moved so far leave the first one where it was: nothing has moved yet.
                    else -> add(Move(row, current.first(), after = false))
                }
            }
        }
    }

    /** The places in [values] of its longest rising run. */
    private fun longestRise(values: List<Int>): List<Int> {
        if (values.isEmpty()) return emptyList()
        val ends = ArrayList<Int>()
        val before = IntArray(values.size) { -1 }
        for (i in values.indices) {
            var low = 0
            var high = ends.size
            while (low < high) {
                val mid = (low + high) / 2
                if (values[ends[mid]] < values[i]) low = mid + 1 else high = mid
            }
            if (low > 0) before[i] = ends[low - 1]
            if (low == ends.size) ends += i else ends[low] = i
        }
        val out = ArrayList<Int>()
        var at = ends.last()
        while (at >= 0) { out += at; at = before[at] }
        return out.asReversed()
    }

    /** [rows] in a new order, never the one they have (two rows or more). */
    fun <T> dealt(rows: List<T>, random: kotlin.random.Random = kotlin.random.Random.Default): List<T> {
        if (rows.size < 2) return rows
        repeat(8) { rows.shuffled(random).let { if (it != rows) return it } }
        return rows.drop(1) + rows.first()
    }

    /** What a Spotify playlist can hold of [songs], in their order: songs and episodes, not files of the phone. */
    fun playlistUris(songs: List<SongsModel>): List<String> = songs.mapNotNull { s ->
        when {
            s.url.startsWith("episode:") -> "spotify:episode:" + s.url.removePrefix("episode:")
            s.spotifyTrackId.isNotBlank() -> "spotify:track:" + s.spotifyTrackId
            else -> null
        }
    }
}
