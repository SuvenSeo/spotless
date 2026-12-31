/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.taste

import com.music.spotui.data.local.ListenHistory
import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

/** A song as a taste code carries it: enough to name it and to play it. */
data class TasteSong(val id: String, val title: String, val artist: String)

/** What one phone shows another: its most played artists and songs, most played first. Nothing else. */
data class TasteSummary(val artists: List<String> = emptyList(), val songs: List<TasteSong> = emptyList()) {
    val isEmpty: Boolean get() = artists.isEmpty() && songs.isEmpty()
}

/**
 * The text inside a taste match QR code. A version line, then one line per artist ("a" and the name)
 * and per song ("s", the Spotify id, the title and the artist). There is no account, no name of the
 * person, no date and no count in it.
 *
 * A code is just text a stranger can print, so [decode] takes only that exact shape: a bounded length,
 * a bounded number of lines, ids of 22 letters and digits, and names stripped of control characters.
 */
object TasteCode {
    const val MAX_ARTISTS = 12
    const val MAX_SONGS = 8
    /** Small enough for a phone's camera to read off another phone's screen. */
    const val MAX_BYTES = 900

    private const val HEADER = "SPOTLESS TASTE 1"
    private const val MAX_NAME = 60
    private const val SEPARATOR = '|'
    private const val TRACK = "spotify:track:"
    private val trackId = Regex("[A-Za-z0-9]{22}")

    /** The most played artists and songs of [listens], episodes and phone files left out of the songs. */
    fun fromListens(listens: List<ListenHistory.Listen>): TasteSummary {
        val music = listens.filter { it.episode != true && it.title.isNotBlank() }
        val artists = music.flatMap { l -> l.artists.map(::clean).filter { it.isNotEmpty() }.distinct().map { it to l.playedMs } }
            .groupBy({ it.first }, { it.second })
            .entries.sortedWith(compareByDescending<Map.Entry<String, List<Long>>> { it.value.size }.thenByDescending { it.value.sum() })
            .take(MAX_ARTISTS).map { it.key }
        val songs = music.mapNotNull { l -> idOf(l.key)?.let { it to l } }
            .groupBy({ it.first }, { it.second })
            .entries.sortedWith(compareByDescending<Map.Entry<String, List<ListenHistory.Listen>>> { it.value.size }
                .thenByDescending { e -> e.value.sumOf { it.playedMs } })
            .mapNotNull { (id, plays) -> songOf(id, plays.last().title, plays.last().artist) }
            .take(MAX_SONGS)
        return fit(TasteSummary(artists, songs))
    }

    /** [summary] cut from the end of its songs, then of its artists, until its code is small enough to scan. */
    fun fit(summary: TasteSummary): TasteSummary {
        var artists = summary.artists.take(MAX_ARTISTS)
        var songs = summary.songs.take(MAX_SONGS)
        while (text(artists, songs).toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            if (songs.size > 1 || artists.isEmpty()) songs = songs.dropLast(1) else artists = artists.dropLast(1)
        }
        return TasteSummary(artists, songs)
    }

    fun encode(summary: TasteSummary): String = fit(summary).let { text(it.artists, it.songs) }

    /** The summary in a scanned code, or null for anything that is not one. */
    fun decode(raw: String?): TasteSummary? {
        if (raw == null || raw.length > MAX_BYTES || raw.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return null
        val lines = raw.trimEnd('\n').split('\n')
        if (lines.first() != HEADER || lines.size > 1 + MAX_ARTISTS + MAX_SONGS) return null
        val artists = ArrayList<String>()
        val songs = ArrayList<TasteSong>()
        for (line in lines.drop(1)) {
            when (line.firstOrNull()) {
                'a' -> artists += clean(line.drop(1)).ifEmpty { return null }
                's' -> {
                    val parts = line.drop(1).split(SEPARATOR)
                    if (parts.size != 3) return null
                    songs += songOf(parts[0], parts[1], parts[2]) ?: return null
                }
                else -> return null
            }
        }
        if (artists.size > MAX_ARTISTS || songs.size > MAX_SONGS) return null
        return TasteSummary(artists.distinct(), songs.distinctBy { it.id }).takeIf { !it.isEmpty }
    }

    private fun text(artists: List<String>, songs: List<TasteSong>): String = buildString {
        append(HEADER)
        artists.forEach { append('\n').append('a').append(clean(it)) }
        songs.forEach {
            append('\n').append('s').append(it.id).append(SEPARATOR).append(clean(it.title)).append(SEPARATOR).append(clean(it.artist))
        }
    }

    private fun songOf(id: String, title: String, artist: String): TasteSong? {
        val name = clean(title)
        return if (trackId.matches(id) && name.isNotEmpty()) TasteSong(id, name, clean(artist)) else null
    }

    private fun idOf(key: String): String? =
        key.takeIf { it.startsWith(TRACK) }?.removePrefix(TRACK)?.substringBefore('|')?.takeIf { trackId.matches(it) }

    /**
     * One line of plain text: no control characters, no marks that turn the writing direction round,
     * no separator, at most [MAX_NAME] characters. The joiners some scripts need are kept.
     */
    internal fun clean(name: String): String {
        val out = StringBuilder()
        var count = 0
        var at = 0
        while (at < name.length && count < MAX_NAME) {
            val c = name.codePointAt(at)
            at += Character.charCount(c)
            val type = Character.getType(c)
            when {
                c == 0x200C || c == 0x200D -> out.appendCodePoint(c)
                type == Character.CONTROL.toInt() || type == Character.LINE_SEPARATOR.toInt() ||
                    type == Character.PARAGRAPH_SEPARATOR.toInt() -> out.append(' ')
                type == Character.FORMAT.toInt() || type == Character.SURROGATE.toInt() -> continue
                c == SEPARATOR.code -> out.append('/')
                else -> out.appendCodePoint(c)
            }
            count++
        }
        return out.toString().trim()
    }
}

/** How two summaries meet. [forMe] and [forThem] are the swap: one song each has and the other does not. */
data class TasteResult(
    val percent: Int,
    val artists: List<String>,
    val songs: List<TasteSong>,
    val forMe: TasteSong?,
    val forThem: TasteSong?,
)

/**
 * The match between two summaries. What both have counts by how high it stands in each list, against
 * everything in both: the same lists give 100, nothing in common gives 0. Artists weigh more than
 * songs, because two people who love an artist rarely have the same few songs on top.
 */
object TasteMatch {
    private const val ARTISTS_WEIGHT = 0.7

    fun compare(mine: TasteSummary, theirs: TasteSummary): TasteResult {
        val artists = overlap(mine.artists.map(::fold), theirs.artists.map(::fold))
        val songs = overlap(mine.songs.map(::songKey), theirs.songs.map(::songKey))
        val score = when {
            artists == null -> songs ?: 0.0
            songs == null -> artists
            else -> ARTISTS_WEIGHT * artists + (1 - ARTISTS_WEIGHT) * songs
        }
        val percent = (score * 100).roundToInt().coerceIn(if (score > 0.0) 1 else 0, 100)
        val theirArtists = theirs.artists.map(::fold).toSet()
        val theirSongs = theirs.songs.map(::songKey).toSet()
        return TasteResult(
            percent = percent,
            artists = mine.artists.filter { fold(it) in theirArtists },
            songs = mine.songs.filter { songKey(it) in theirSongs },
            forMe = swap(from = theirs, to = mine),
            forThem = swap(from = mine, to = theirs),
        )
    }

    /** The highest song of [from] that [to] lacks: one by an artist they share when there is one. */
    private fun swap(from: TasteSummary, to: TasteSummary): TasteSong? {
        val known = to.songs.map(::songKey).toSet()
        val fresh = from.songs.filter { songKey(it) !in known }
        val liked = to.artists.map(::fold).toSet()
        return fresh.firstOrNull { fold(it.artist) in liked } ?: fresh.firstOrNull()
    }

    /** 0 to 1, or null when a list is empty and there is nothing to compare. */
    private fun overlap(mine: List<String>, theirs: List<String>): Double? {
        if (mine.isEmpty() || theirs.isEmpty()) return null
        fun weight(rank: Int) = 1.0 / (rank + 3)
        val a = mine.distinct()
        val b = theirs.distinct()
        val shared = a.indices.filter { a[it] in b }.sumOf { weight(it) } + b.indices.filter { b[it] in a }.sumOf { weight(it) }
        return shared / (a.indices.sumOf { weight(it) } + b.indices.sumOf { weight(it) })
    }

    private fun songKey(song: TasteSong): String = fold(song.title) + "|" + fold(song.artist)

    /** A name without case, Latin accents, spaces or punctuation: "Beyoncé" and "beyonce" are one artist. */
    internal fun fold(name: String): String {
        val plain = Normalizer.normalize(name, Normalizer.Form.NFD).filterNot { it in '\u0300'..'\u036F' }.lowercase(Locale.ROOT)
        // Vowel signs of other scripts are marks, not letters: dropping them would merge different names.
        val kept = plain.filter { it.isLetterOrDigit() || it.isSurrogate() || Character.getType(it) in MARKS }
        return kept.ifEmpty { plain.trim() }
    }

    private val MARKS = setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt())
}
