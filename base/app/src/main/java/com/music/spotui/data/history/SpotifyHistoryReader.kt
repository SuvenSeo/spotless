/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.history

import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.ListenHistory.Listen
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeToSequence
import java.io.BufferedInputStream
import java.io.InputStream
import java.time.Instant
import java.util.zip.ZipInputStream

/**
 * One line of Spotify's "Extended streaming history", with only the fields the record needs.
 * The file also carries the ip address, the country, the device and the user name; they are not
 * named here, so the parser steps over them and they never become part of the app.
 */
@Serializable
internal class SpotifyPlayLine(
    /** When the play ended, in UTC. */
    val ts: String? = null,
    @SerialName("ms_played") val msPlayed: Long? = null,
    @SerialName("master_metadata_track_name") val track: String? = null,
    @SerialName("master_metadata_album_artist_name") val artist: String? = null,
    @SerialName("master_metadata_album_album_name") val album: String? = null,
    @SerialName("spotify_track_uri") val trackUri: String? = null,
    @SerialName("episode_name") val episode: String? = null,
    @SerialName("episode_show_name") val show: String? = null,
    @SerialName("spotify_episode_uri") val episodeUri: String? = null,
    @SerialName("incognito_mode") val privateSession: Boolean? = null,
    /** Only the short "Account data" history has this one; it names no song uris. */
    val endTime: String? = null,
)

/**
 * Reads Spotify's history files, one line at a time so a file of any size costs the memory of its
 * counted plays only. A play is kept by the rule the recap already uses: thirty seconds heard.
 * Plays from a private session stay out, as Spotify keeps them out of its own figures.
 *
 * Pure (streams in, plays out), so it is tested on the JVM.
 */
internal class SpotifyHistoryReader(
    /** Whether "Don't count this" was on at any time from the first instant to the second. */
    private val notCounted: (Long, Long) -> Boolean = { _, _ -> false },
    /** Told now and then how many plays are kept so far; throw from it to stop. */
    private val onPlays: (Int) -> Unit = {},
) {
    val plays = ArrayList<Listen>()
    /** Plays under thirty seconds. */
    var short = 0; private set
    /** Plays from a private session. */
    var privateSession = 0; private set
    /** Plays made while "Don't count this" was on. */
    var paused = 0; private set
    /** Files of the right kind that were read to the end. */
    var files = 0; private set
    /** Files that broke off or made no sense part of the way. */
    var broken = 0; private set
    /** The short history was found instead: it has no song uris and only a year of plays. */
    var shortKind = false; private set

    private val texts = HashMap<String, String>()
    private val credits = HashMap<String, List<String>>()
    private fun once(text: String): String = ImportedPlays.clean(text).let { t -> texts.getOrPut(t) { t } }

    /** A picked file: the zip as Spotify sends it, or one of the .json files from inside it. */
    fun read(input: InputStream) {
        val stream = if (input.markSupported()) input else BufferedInputStream(input)
        stream.mark(4)
        val zip = stream.read() == 'P'.code && stream.read() == 'K'.code
        stream.reset()
        if (zip) readZip(stream) else readJson(stream)
    }

    private fun readZip(stream: InputStream) {
        val zip = ZipInputStream(stream)
        while (true) {
            val entry = try {
                zip.nextEntry
            } catch (e: java.io.IOException) {
                // A zip cut short (a download that stopped): the plays read before the cut stay.
                if (plays.isEmpty()) throw e
                broken++
                null
            } ?: break
            when {
                entry.isDirectory -> Unit
                isExtended(entry.name) -> readJson(zip)
                isShort(entry.name) -> shortKind = true
            }
        }
    }

    /** One .json file. What was read before a break is kept, and the break is reported. */
    @OptIn(ExperimentalSerializationApi::class)
    fun readJson(stream: InputStream) {
        var lines = 0
        var extended = 0
        try {
            for (line in json.decodeToSequence(stream, SpotifyPlayLine.serializer(), DecodeSequenceMode.ARRAY_WRAPPED)) {
                lines++
                if (line.ts != null) extended++ else if (line.endTime != null) shortKind = true
                add(line)
                if (lines % PROGRESS_EVERY == 0) onPlays(plays.size)
            }
        } catch (_: kotlinx.serialization.SerializationException) {
            broken++
            return
        } catch (_: java.io.IOException) {
            broken++
            return
        }
        if (extended > 0) files++
        onPlays(plays.size)
    }

    private fun add(line: SpotifyPlayLine) {
        val end = line.ts?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return
        val ms = line.msPlayed ?: return
        val song = line.trackUri?.startsWith("spotify:track:") == true && !line.track.isNullOrBlank()
        val episode = !song && line.episodeUri?.startsWith("spotify:episode:") == true && !line.episode.isNullOrBlank()
        // Audiobook chapters and lines Spotify has no name for (a song long gone) say nothing here.
        if (!song && !episode) return
        if (ms < ListenHistory.MIN_PLAYED_MS) { short++; return }
        if (line.privateSession == true) { privateSession++; return }
        if (notCounted(end - ms, end)) { paused++; return }
        val by = once((if (song) line.artist else line.show).orEmpty())
        plays += ImportedPlays.listen(
            atMs = end, playedMs = ms,
            key = once((if (song) line.trackUri else line.episodeUri).orEmpty()),
            title = once((if (song) line.track else line.episode).orEmpty()),
            artist = by,
            album = once((if (song) line.album else line.show).orEmpty()),
            artists = credits.getOrPut(by) { listOf(by) },
        )
    }

    companion object {
        private const val PROGRESS_EVERY = 500
        private val json = Json { ignoreUnknownKeys = true }

        private fun base(name: String) = name.substringAfterLast('/').substringAfterLast('\\')

        /** The audio files of the extended history, by today's name and the one Spotify used before. */
        fun isExtended(name: String): Boolean = base(name).let {
            it.endsWith(".json", ignoreCase = true) &&
                (it.startsWith("Streaming_History_Audio", ignoreCase = true) || it.startsWith("endsong", ignoreCase = true))
        }

        /** The one-year files of the ordinary "Account data" download. */
        fun isShort(name: String): Boolean = base(name).let {
            it.endsWith(".json", ignoreCase = true) && it.startsWith("StreamingHistory", ignoreCase = true)
        }
    }
}
