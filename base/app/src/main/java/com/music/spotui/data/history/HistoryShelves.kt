/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.history

import com.music.spotui.data.local.ListenHistory.Listen
import com.music.spotui.data.local.Yearly
import java.util.Calendar
import java.util.TimeZone

/** A song out of the record: the line that names it best, its counted plays and its last one. */
data class HistorySong(val listen: Listen, val plays: Int, val lastMs: Long)

private fun spotifyTrack(l: Listen) = l.episode != true && l.key.startsWith("spotify:track:")

/** The line of a song's plays that can be played from Spotify and, best of all, has a cover. */
private fun bestOf(plays: List<Listen>): Listen =
    plays.lastOrNull { spotifyTrack(it) && it.cover.isNotBlank() } ?: plays.lastOrNull(::spotifyTrack) ?: plays.last()

/**
 * "Lost favourites": songs once played a lot and not for half a year or more. The more a song was
 * played and the longer it has been left, the higher it stands.
 */
internal object LostFavourites {
    /** Fewer plays than this was a song that came by, not one that was loved. */
    const val MIN_PLAYS = 8
    const val MIN_MONTHS = 6
    private const val DAY_MS = 86_400_000.0
    private const val SHELF = 20

    fun of(
        listens: List<Listen>, nowMs: Long, zone: TimeZone = TimeZone.getDefault(), hidden: (String) -> Boolean = { false },
    ): List<HistorySong> {
        val left = Calendar.getInstance(zone).run { timeInMillis = nowMs; add(Calendar.MONTH, -MIN_MONTHS); timeInMillis }
        return listens.filter { it.episode != true && it.title.isNotBlank() }
            .groupBy { HistoryText.song(it) }
            .mapNotNull { (_, rows) ->
                // Cheap questions first: most songs were played once or twice.
                if (rows.size < MIN_PLAYS || rows.any { it.atMs > left }) return@mapNotNull null
                val plays = Yearly.merge(rows)
                if (plays.size < MIN_PLAYS) return@mapNotNull null
                val best = bestOf(rows)
                if (!spotifyTrack(best) || hidden(best.key.substringAfterLast(':'))) return@mapNotNull null
                HistorySong(best, plays.size, plays.maxOf { it.atMs })
            }
            .sortedWith(
                compareByDescending<HistorySong> { it.plays * kotlin.math.ln(1.0 + (nowMs - it.lastMs) / DAY_MS) }.thenBy { it.listen.title },
            )
            // One song can be written down under two names (another language): it is one card.
            .distinctBy { it.listen.key }
            .take(SHELF)
    }
}

/**
 * A trip's soundtrack: the songs played between two days, each once, in the order the trip heard
 * them. A long trip keeps the songs it played most.
 */
internal object TripSoundtrack {
    const val MAX = 100

    data class Trip(val songs: List<HistorySong>, val minutes: Long, /** Songs heard, before [MAX] cut the list. */ val heard: Int)

    /** Out of the counted plays [listens], the ones that started from [fromMs] up to, not including, [untilMs]. */
    fun of(listens: List<Listen>, fromMs: Long, untilMs: Long): Trip {
        val rows = listens.filter { it.episode != true && it.title.isNotBlank() && it.startedAtMs in fromMs until untilMs }
        val plays = Yearly.merge(rows)
        val songs = plays.groupBy { HistoryText.song(it) }.values.map { l ->
            HistorySong(bestOf(l), l.size, l.maxOf { it.atMs }) to l.minOf { it.startedAtMs }
        }
        val kept = songs.sortedWith(compareByDescending<Pair<HistorySong, Long>> { it.first.plays }.thenBy { it.second }).take(MAX)
        return Trip(kept.sortedBy { it.second }.map { it.first }, plays.sumOf { it.playedMs } / 60_000, songs.size)
    }

    /** The local midnight of [day], a day as the date picker gives it (midnight UTC); [plusDays] steps on from it. */
    fun localDay(dayUtcMs: Long, plusDays: Int = 0, zone: TimeZone = TimeZone.getDefault()): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = dayUtcMs }
        return Calendar.getInstance(zone).run {
            clear()
            set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
            add(Calendar.DAY_OF_MONTH, plusDays)
            timeInMillis
        }
    }
}
