/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.IndexedItem
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.index.TrackFilter
import com.music.spotui.data.preferences.ContentFilters
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val CollectionInlineLimit = 128

internal fun eligibleCollectionRows(
    songs: List<SongsModel>,
    likes: Map<String, Boolean>,
    rules: TrackFilter,
    index: Map<String, IndexedItem>,
    checkpoint: () -> Unit = {},
): List<SongsModel> {
    if (likes.isEmpty() && rules.isOff) return songs
    return songs.filterIndexed { i, song ->
        if (i % 128 == 0) checkpoint()
        val uri = "spotify:track:${song.spotifyTrackId}"
        likes[uri] != false && (rules.isOff || rules.keeps(song, index[uri]))
    }
}

@Composable
internal fun rememberCollectionEligibility(songs: List<SongsModel>, liked: Boolean): List<SongsModel>? {
    val likes = if (liked) SongPlayer.library.toMap() else emptyMap()
    val rules = TrackFilter(hideAiGuess = ContentFilters.hideAiGuess, hideExplicit = ContentFilters.hideExplicit)
    val index = if (rules.hideAiGuess) LibraryIndex.items.collectAsState().value else emptyMap()
    val request = remember(songs, likes, rules, index) { Any() }
    if (likes.isEmpty() && rules.isOff) return songs
    if (songs.size <= CollectionInlineLimit) return remember(request) { eligibleCollectionRows(songs, likes, rules, index) }

    val result by produceState<Pair<Any, List<SongsModel>>?>(null, request) {
        value = request to withContext(Dispatchers.Default) { eligibleCollectionRows(songs, likes, rules, index) { ensureActive() } }
    }
    // A new profile/content preference must never show or play the old generation.
    return result?.takeIf { it.first === request }?.second
}

/** Scope a queue without overwriting metadata or syncing the projection back to the user's library. */
internal fun com.music.spotui.data.entity.ContextPageModel.forPlayback(rows: List<SongsModel>) =
    copy(type = "liked-filtered", tracks = rows, complete = true, freshForSync = false, syncSession = null)
