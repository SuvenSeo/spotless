/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.history

import android.content.Context
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.Connection
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.di.Graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Covers for imported plays. Spotify's history file names a song but carries no picture, so the
 * few songs a page shows are looked up once, one after the other, and kept on the phone.
 */
internal object HistoryCovers {
    private const val PREF = "history_covers"
    /** The most a single page asks for; the rest keep the note on a plain tile. */
    private const val PER_ASK = 40
    /** Past this the oldest answers are not worth keeping apart: the file starts again. */
    private const val KEPT = 3_000

    private val one = Mutex()
    private fun prefs() = Graph.app.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** The cover found earlier for [trackId], or null. */
    fun of(trackId: String): String? = runCatching { prefs().getString(trackId, null) }.getOrNull()?.ifBlank { null }

    /** After an import: the covers of the imported songs played most, which the recap shows first. */
    suspend fun findMostPlayed() {
        val top = withContext(Dispatchers.IO) {
            ListenHistory.all().filter { it.imported && it.cover.isBlank() && it.key.startsWith("spotify:track:") }
                .groupBy { it.key }.values.sortedByDescending { it.size }.take(PER_ASK)
                .map { HistorySong(it.first(), it.size, it.last().atMs) }
        }
        find(top)
    }

    /**
     * Looks up the covers [songs] lack and answers the ones known now, by track id. Offline or
     * with the data saver on it asks nothing. A song without an answer is simply not in the map.
     */
    suspend fun find(songs: List<HistorySong>): Map<String, String> = withContext(Dispatchers.IO) {
        val ids = songs.map { it.listen }.filter { it.cover.isBlank() && it.key.startsWith("spotify:track:") }
            .map { it.key.substringAfterLast(':') }.distinct().take(PER_ASK)
        if (ids.isEmpty()) return@withContext emptyMap()
        val found = HashMap<String, String>()
        var fresh = false
        one.withLock {
            if (prefs().all.size > KEPT) prefs().edit().clear().apply()
            for (id in ids) {
                val known = of(id)
                if (known != null) { found[id] = known; continue }
                if (Connection.offline) continue
                val cover = try {
                    Graph.api.songOf(MyspotiRuntime.api.catalog.track("spotify:track:$id")).coverUri
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // One failure is a song that left the catalogue; the next one may still answer.
                    continue
                }
                if (cover.isBlank()) continue
                prefs().edit().putString(id, cover).apply()
                found[id] = cover
                fresh = true
            }
        }
        if (fresh) ListenHistory.coversChanged()
        found
    }
}
