/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.history

import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.ListenHistory.Listen
import java.io.File
import java.util.Locale

/** The words two records of one song agree on, whichever of the two wrote it down. */
internal object HistoryText {
    fun fold(text: String): String = text.trim().lowercase(Locale.ROOT)

    /** A song by its name and its first artist: the same recording can carry two Spotify ids. */
    fun song(title: String, artist: String): String = fold(title) + "\u0000" + fold(artist)

    fun firstArtist(l: Listen): String = l.artists.firstOrNull { it.isNotBlank() } ?: l.artist

    fun song(l: Listen): String = song(l.title, firstArtist(l))
}

/**
 * Joins the plays read from Spotify's own history to the ones this app heard. Spotify wrote down
 * most of what this app played too, so the same evening is in both: a play is counted once, and
 * the app's own line is the one kept. It knows the cover, the length and every credited artist.
 *
 * Pure, so the rule is tested on the JVM.
 */
internal object HistoryFold {
    /** The two records are written by two clocks, so the same play can sit this far apart. */
    const val SLACK_MS = 60_000L

    /** Each imported play once. Two plays of one song cannot end in the same second: the longer line stays. */
    fun distinct(plays: List<Listen>): List<Listen> {
        val seen = LinkedHashMap<String, Listen>(plays.size * 2)
        for (play in plays) {
            val id = play.key + "@" + play.atMs / 1000
            val kept = seen[id]
            if (kept == null || play.playedMs > kept.playedMs) seen[id] = play
        }
        return seen.values.toList()
    }

    /**
     * [own] and [imported] as one record, oldest first. An imported play goes when this app counted
     * a play of the same song over the same minutes; a skip of ours counts nothing, so it hides
     * nothing. [cover] is a cover found earlier for a track id, for the songs only Spotify's file knows.
     */
    fun merge(own: List<Listen>, imported: List<Listen>, cover: (String) -> String? = { null }): List<Listen> {
        if (imported.isEmpty()) return own
        val spans = HashMap<String, MutableList<Listen>>()
        val known = HashMap<String, Listen>()
        val albumCovers = HashMap<String, String>()
        for (play in own) {
            if (play.playedMs >= ListenHistory.MIN_PLAYED_MS) {
                spans.getOrPut(play.key) { ArrayList(2) }.add(play)
                spans.getOrPut(HistoryText.song(play)) { ArrayList(2) }.add(play)
            }
            if (play.cover.isNotBlank()) {
                known[play.key] = play
                if (play.album.isNotBlank()) albumCovers[HistoryText.song(play.album, HistoryText.firstArtist(play))] = play.cover
            }
        }
        fun heardHere(play: Listen): Boolean {
            fun List<Listen>?.covers() = this != null && any {
                play.startedAtMs < it.endedAtMs + SLACK_MS && play.endedAtMs > it.startedAtMs - SLACK_MS
            }
            return spans[play.key].covers() || spans[HistoryText.song(play)].covers()
        }
        val out = ArrayList<Listen>(own.size + imported.size)
        out += own
        for (play in distinct(imported)) {
            if (heardHere(play)) continue
            val same = known[play.key]
            out += if (same != null) play.copy(
                title = same.title, artist = same.artist, artists = same.artists,
                album = same.album.ifBlank { play.album }, cover = same.cover, durationMs = same.durationMs,
            ) else {
                val art = albumCovers[HistoryText.song(play.album, play.artist)] ?: cover(play.key.substringAfterLast(':'))
                if (art.isNullOrBlank()) play else play.copy(cover = art)
            }
        }
        out.sortBy { it.atMs }
        return out
    }
}

/**
 * The imported plays on the phone: one short line each, tab-separated, because years of listening
 * are read back every time the app starts. Only what the record needs is in it: when, how long,
 * and which song. Nothing about the device, the place or the account is ever written.
 */
internal object ImportedPlays {
    private const val FIELDS = 6
    private const val TEXT_MAX = 300

    fun read(file: File): List<Listen> {
        if (!file.exists()) return emptyList()
        return file.useLines { decode(it) }
    }

    /** Written beside the old file and moved over it, so a phone that dies half-way keeps the old one. */
    fun write(file: File, plays: List<Listen>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.bufferedWriter().use { out ->
            for (play in plays) { out.write(encode(play)); out.write("\n") }
        }
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw java.io.IOException("the imported history could not be saved")
        }
    }

    fun encode(play: Listen): String = listOf(
        play.atMs.toString(), play.playedMs.toString(), clean(play.key), clean(play.title), clean(play.artist), clean(play.album),
    ).joinToString("\t")

    fun decode(lines: Sequence<String>): List<Listen> {
        // A song played four hundred times is one title in memory, not four hundred.
        val texts = HashMap<String, String>()
        fun once(text: String) = texts.getOrPut(text) { text }
        val credits = HashMap<String, List<String>>()
        val out = ArrayList<Listen>()
        for (line in lines) {
            val f = line.split('\t')
            if (f.size != FIELDS) continue
            val at = f[0].toLongOrNull() ?: continue
            val played = f[1].toLongOrNull() ?: continue
            if (f[2].isBlank() || f[3].isBlank()) continue
            val artist = once(f[4])
            out += listen(at, played, once(f[2]), once(f[3]), artist, once(f[5]), credits.getOrPut(artist) { listOf(artist) })
        }
        return out
    }

    /** One play as the record keeps it. Spotify's file credits one artist, whole, commas included. */
    fun listen(
        atMs: Long, playedMs: Long, key: String, title: String, artist: String, album: String,
        artists: List<String> = listOf(artist),
    ) = Listen(
        atMs = atMs, key = key, title = title, artist = artist, album = album, cover = "",
        playedMs = playedMs, source = ListenHistory.Source.SPOTIFY, artists = artists,
        episode = key.startsWith("spotify:episode:"), imported = true,
    )

    fun clean(text: String): String = text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim().take(TEXT_MAX)
}
