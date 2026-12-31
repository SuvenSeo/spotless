package com.music.spotui.queue

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What played since the app was opened, newest first, to step back to. Kept in memory only: it is the way
 * back through this sitting, not another history.
 */
object PlayedLog {
    /** [file]: the app's own player's copy of it, for what Spotify has no address for. */
    class Entry internal constructor(val id: Long, val song: SongsModel, val contextUri: String, internal val file: LocalTrack?)

    private const val KEPT = 100
    private var ids = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var entries by mutableStateOf<List<Entry>>(emptyList())
        private set

    /** Everything before the song playing now. */
    val before: List<Entry> get() = entries.drop(1)

    internal fun onTrack() {
        val file = LocalPlayer.current()?.takeIf { LocalPlayer.active.value }
        if (file?.isRadio == true || LocalPlayer.isPickedOriginal(file)) return
        val song = SongPlayer.djSong ?: return
        if (song.title.isBlank()) return
        entries = (listOf(Entry(++ids, song, SongPlayer.nowPlaying.value.contextUri, file)) + entries).take(KEPT)
    }

    fun clear() { entries = emptyList() }

    /**
     * Plays [entry] again now; the song it interrupts plays after it, then the queue goes on as it was. When
     * the queue cannot take it, it plays from the list it came from.
     */
    fun stepBack(entry: Entry) {
        val current = entries.firstOrNull()?.takeIf { it.id != entry.id }
        if (LocalPlayer.active.value) {
            val first = entry.file ?: com.music.spotui.extensions.ExtensionAudio.queueTrack(entry.song) ?: return playAlone(entry)
            if (LocalPlayer.enqueueAll(listOfNotNull(first, current?.file), next = true) > 0) {
                LocalPlayer.upcoming().firstOrNull()?.let { LocalPlayer.skipTo(it.first) }
                return
            }
            return playAlone(entry)
        }
        val uri = QueueRules.playlistUris(listOf(entry.song)).firstOrNull() ?: return playAlone(entry)
        val rows = listOf(entry.song) + listOfNotNull(current?.song?.takeIf { QueueRules.playlistUris(listOf(it)).isNotEmpty() })
        SongPlayer.queueSongs(rows, next = true) { count ->
            if (count == 0) return@queueSongs playAlone(entry)
            // Spotify has it first in its queue; the queue on screen follows a moment later.
            scope.launch {
                repeat(12) {
                    val row = SongPlayer.engineQueue.value.queued.firstOrNull()?.takeIf { it.uri == uri }
                    if (row != null) { SongPlayer.skipTo(row); return@launch }
                    delay(120)
                }
                SongPlayer.next(by = "played list")
            }
        }
    }

    private fun playAlone(entry: Entry) {
        if (entry.file != null && QueueRules.playlistUris(listOf(entry.song)).isEmpty()) {
            LocalPlayer.play(listOf(entry.file), 0)
            return
        }
        SongPlayer.playSong(entry.song.url, Graph.app, contextUri = entry.contextUri.ifBlank { null }, songs = listOf(entry.song))
    }
}
