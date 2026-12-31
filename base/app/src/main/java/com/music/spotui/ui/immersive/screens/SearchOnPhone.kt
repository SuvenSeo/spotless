/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.content.Context
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.LocalMusic
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.data.offline.OfflineCollections
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.di.LocalPlayer
import com.music.spotui.ui.components.FindQuery
import com.music.spotui.ui.screens.SearchFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A song that plays with no network: a download ([trackId] set) or a file of Local Files. */
internal class PhoneSong(val song: SongsModel, val track: LocalTrack, val trackId: String)

/** What the phone itself holds for a search: songs, and the albums and playlists downloaded whole. */
internal class PhoneResults(
    val songs: List<PhoneSong> = emptyList(),
    val lists: List<LibraryEntry> = emptyList(),
) {
    fun songsFor(filter: SearchFilter): List<PhoneSong> =
        if (filter == SearchFilter.Top || filter == SearchFilter.Songs) songs else emptyList()

    fun listsFor(filter: SearchFilter): List<LibraryEntry> = when (filter) {
        SearchFilter.Top -> lists
        SearchFilter.Playlists -> lists.filter { it.isPlaylist }
        SearchFilter.Albums -> lists.filterNot { it.isPlaylist }
        else -> emptyList()
    }

    fun shows(filter: SearchFilter): Boolean = songsFor(filter).isNotEmpty() || listsFor(filter).isNotEmpty()
}

private const val PHONE_SONGS = 40
private const val PHONE_LISTS = 12

/** Looks [query] up in the downloads and Local Files. Reads only the phone, off the main thread. */
internal suspend fun searchOnPhone(context: Context, query: String): PhoneResults {
    val find = FindQuery.compile(query)
    if (find.isEmpty) return PhoneResults()
    val files = runCatching { LocalMusic.tracks(context) }.getOrDefault(emptyList())
    return withContext(Dispatchers.IO) {
        val tracks = OfflineStore.tracks.toMap()
        val downloads = tracks.values.asSequence()
            .filter { ensureActive(); find.matches(it.title, it.artist, it.album) }
            .sortedByDescending { it.addedAt }.take(PHONE_SONGS)
            .map { PhoneSong(OfflineStore.toSong(it), OfflineStore.toLocalTrack(it), it.trackId) }.toList()
        val local = files.asSequence()
            .filter { ensureActive(); find.matches(it.title, it.artist, it.album) }
            .take(PHONE_SONGS - downloads.size)
            .map { t ->
                PhoneSong(
                    SongsModel(
                        id = "file:${t.id}".hashCode() and 0x7fffffff, title = t.title, album = t.album,
                        singer = t.artist, coverUri = t.artUri.toString(), url = t.uri.toString(),
                        durationMs = t.durationMs.toInt(),
                    ),
                    t, trackId = "",
                )
            }.toList()
        val lists = OfflineCollections.collections.toMap().values.asSequence()
            .filter { c -> c.name.isNotBlank() && find.matches(c.name) }
            .mapNotNull { c ->
                val first = c.trackIds.firstNotNullOfOrNull { tracks[it] } ?: return@mapNotNull null
                LibraryEntry(
                    spotifyId = c.uri.substringAfterLast(':'), name = c.name, subtitle = "",
                    coverUri = OfflineStore.toSong(first).coverUri, isPlaylist = c.type != "album",
                    artists = first.artist, uri = c.uri,
                )
            }.take(PHONE_LISTS).toList()
        PhoneResults(downloads + local, lists)
    }
}

/**
 * Plays [picked] and what was found with it, straight from the phone. False when the "FLAC only"
 * setting leaves nothing to play. Call on the main thread.
 */
internal fun playOnPhone(found: List<PhoneSong>, picked: PhoneSong, listName: String): Boolean {
    val only = StrictLosslessPref.onlyOn
    val rows = found.filter { it.trackId.isBlank() || OfflineStore.isPlayableDownload(it.trackId, only) }
    val index = rows.indexOf(picked)
    if (index < 0) return false
    LocalPlayer.play(rows.map { it.track }, index, context = listName)
    return true
}
