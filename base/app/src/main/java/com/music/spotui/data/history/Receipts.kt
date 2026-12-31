/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.history

import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.ListenHistory.Listen
import com.music.spotui.data.local.Yearly
import java.util.Calendar
import java.util.TimeZone

/** What a receipt is about. */
enum class ReceiptKind { SONG, ALBUM, ARTIST }

/** One song, album or artist; [trackId] is a song's Spotify id, blank when it has none. */
data class ReceiptSubject(val kind: ReceiptKind, val name: String, val artist: String = "", val trackId: String = "")

/** One calendar month of a receipt, from its local midnight. */
data class ReceiptMonth(val startMs: Long, val plays: Int, val minutes: Long)

/**
 * The listening record of one song, album or artist. The plays are counted as the recap counts
 * them: thirty seconds heard, and a pause with its resume is one play.
 */
data class Receipt(
    val plays: Int,
    val minutes: Long,
    val firstMs: Long,
    val lastMs: Long,
    /** Every month from the first play's to this one, the empty ones too. */
    val months: List<ReceiptMonth>,
    /** The songs behind an album or an artist, most played first; empty for a song. */
    val songs: List<ListenHistory.Ranked>,
    /** Some of it came from Spotify's own history. */
    val withImported: Boolean,
)

/** Pure: the same record always gives the same receipt. */
internal object Receipts {
    private const val SONGS = 10

    /** [subject]'s receipt out of the counted plays [listens]; null when it was never played. */
    fun of(listens: List<Listen>, subject: ReceiptSubject, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Receipt? {
        val rows = matching(listens, subject)
        if (rows.isEmpty()) return null
        val plays = Yearly.merge(rows)
        val first = plays.minOf { it.startedAtMs }
        return Receipt(
            plays = plays.size,
            minutes = plays.sumOf { it.playedMs } / 60_000,
            firstMs = first,
            lastMs = plays.maxOf { it.atMs },
            months = months(plays, first, nowMs, zone),
            songs = if (subject.kind == ReceiptKind.SONG) emptyList() else plays
                .groupBy { HistoryText.song(it) }
                .map { (_, l) ->
                    val named = l.firstOrNull { it.cover.isNotBlank() } ?: l.first()
                    ListenHistory.Ranked(named.title, named.artist, named.cover, l.size, l.sumOf { it.playedMs } / 60_000)
                }
                .sortedWith(compareByDescending<ListenHistory.Ranked> { it.count }.thenByDescending { it.minutes }.thenBy { it.name })
                .take(SONGS),
            withImported = rows.any { it.imported },
        )
    }

    private fun matching(listens: List<Listen>, subject: ReceiptSubject): List<Listen> {
        val name = HistoryText.fold(subject.name)
        // "A, B" as a screen writes it, and "A" as the first of it: a name with a comma stays findable.
        val artists = setOf(HistoryText.fold(subject.artist), HistoryText.fold(subject.artist.substringBefore(","))) - ""
        fun by(l: Listen) = l.artists.any { HistoryText.fold(it) in artists } || HistoryText.fold(l.artist) in artists
        return when (subject.kind) {
            ReceiptKind.SONG -> {
                val key = subject.trackId.takeIf { it.isNotBlank() }?.let { "spotify:track:$it" }
                listens.filter { l -> l.episode != true && (l.key == key || HistoryText.fold(l.title) == name && by(l)) }
            }
            // With no artist to go by, the name alone: two records called "Greatest Hits" would meet.
            ReceiptKind.ALBUM -> listens.filter { l ->
                l.episode != true && HistoryText.fold(l.album) == name && (artists.isEmpty() || by(l))
            }
            ReceiptKind.ARTIST -> listens.filter { l ->
                l.episode != true && (l.artists.any { HistoryText.fold(it) == name } || HistoryText.fold(l.artist) == name)
            }
        }
    }

    private fun months(plays: List<Listen>, firstMs: Long, nowMs: Long, zone: TimeZone): List<ReceiptMonth> {
        val cal = Calendar.getInstance(zone)
        fun month(ms: Long): Long = cal.run {
            timeInMillis = ms
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            timeInMillis
        }
        val byMonth = plays.groupBy { month(it.startedAtMs) }
        val last = month(maxOf(nowMs, plays.maxOf { it.startedAtMs }))
        val out = ArrayList<ReceiptMonth>()
        var start = month(firstMs)
        while (start <= last) {
            val heard = byMonth[start].orEmpty()
            out += ReceiptMonth(start, heard.size, heard.sumOf { it.playedMs } / 60_000)
            cal.timeInMillis = start
            cal.add(Calendar.MONTH, 1)
            // Where the clocks change at midnight a month can start at one: the next must not inherit it.
            start = month(cal.timeInMillis)
        }
        return out
    }
}
