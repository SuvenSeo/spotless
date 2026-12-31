/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.run

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.music.spotui.data.local.LocalFileMatch
import com.music.spotui.data.local.LocalMusic
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * The songs whose tempo is known. Two sources and no guess: the tempo written in the person's own
 * files, and the tempos they tapped in themselves. Kept on this phone.
 */
object TempoLibrary {
    private const val PREFS = "tapped_tempos"
    private const val SEP = "\u001F"
    private const val TRACK = "spotify:track:"

    private fun prefs() = Graph.app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The songs whose tempo was tapped in, by title. Read in composition. */
    var tapped by mutableStateOf(readTapped())
        private set

    /** What each file's tag said, so a file is opened once per app start. */
    private val tags = ConcurrentHashMap<Uri, Double>()
    private const val NO_TAG = 0.0

    /** The phone files behind the keys of [songs]' last answer. */
    @Volatile private var files: Map<String, LocalTrack> = emptyMap()

    fun file(key: String): LocalTrack? = files[key]

    /** Every song with a known tempo. A tempo tapped in wins over a file's own tag. */
    suspend fun songs(context: Context): List<RunSong> = withContext(Dispatchers.IO) {
        val tracks = LocalMusic.tracks(context).filter { !it.speech }
        val found = ArrayList<RunSong>()
        for (track in tracks) {
            ensureActive()
            val bpm = tags.getOrPut(track.uri) { readTag(context, track.uri) ?: NO_TAG }
            if (bpm != NO_TAG) found += RunSong(LocalFileMatch.key(track), track.title, track.artist, bpm, tapped = false)
        }
        files = tracks.associateBy { LocalFileMatch.key(it) }
        val mine = tapped.filter { it.key.startsWith(TRACK) || it.key in files }
        val keys = mine.map { it.key }.toSet()
        mine + found.filter { it.key !in keys }
    }

    private fun readTag(context: Context, uri: Uri): Double? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { opened ->
            FileInputStream(opened.fileDescriptor).use { stream ->
                val channel = stream.channel
                TempoTag.read(object : TagBytes {
                    override val size: Long = channel.size()
                    override fun read(at: Long, count: Int): ByteArray {
                        val buffer = ByteBuffer.allocate(count)
                        while (buffer.hasRemaining() && channel.read(buffer, at + buffer.position()) > 0) Unit
                        return buffer.array().copyOf(buffer.position())
                    }
                })
            }
        }
    }.getOrNull()

    /** The song playing now, when a tempo can be kept for it: a Spotify song or a file of this phone. */
    fun playing(): RunSong? {
        val state = Graph.currentSongState
        val title = state.title.value.ifBlank { return null }
        val key = playingKey() ?: return null
        return RunSong(key, title, state.singer.value, 0.0, tapped = true)
    }

    fun playingKey(): String? {
        val uri = SongPlayer.nowPlaying.value.uri
        if (uri.startsWith(TRACK)) return uri
        val file = LocalPlayer.current()?.takeIf { LocalPlayer.active.value && !it.isRadio } ?: return null
        return LocalFileMatch.key(file).takeIf { file.uri.scheme == android.content.ContentResolver.SCHEME_CONTENT }
    }

    fun save(song: RunSong, bpm: Int) {
        if (bpm !in Tempo.RANGE) return
        prefs().edit { putString(song.key, listOf(bpm.toString(), song.title, song.artist).joinToString(SEP)) }
        tapped = readTapped()
    }

    fun forget(key: String) {
        prefs().edit { remove(key) }
        tapped = readTapped()
    }

    private fun readTapped(): List<RunSong> = prefs().all.mapNotNull { (key, value) ->
        val parts = (value as? String)?.split(SEP)?.takeIf { it.size == 3 } ?: return@mapNotNull null
        TempoTag.parse(parts[0])?.let { RunSong(key, parts[1], parts[2], it, tapped = true) }
    }.sortedBy { it.title.lowercase() }
}
