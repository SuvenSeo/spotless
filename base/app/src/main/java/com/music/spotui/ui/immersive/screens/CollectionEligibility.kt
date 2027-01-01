/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.ui.immersive.components.rememberKept
import com.music.spotui.ui.immersive.components.KeptWork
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
    // The very same inputs give the very same list, also on the page Back returns to: what is worked
    // out from it (its order, its keys) is then still good, and its rows are there on the first frame.
    val keep = rememberKept("collection:eligible") { KeptWork<List<SongsModel>>() }
    if (songs.size <= CollectionInlineLimit) return remember(request) {
        keep.take(songs, likes, rules, index)
            ?: eligibleCollectionRows(songs, likes, rules, index).also { keep.put(it, songs, likes, rules, index) }
    }

    val result by produceState<Pair<Any, List<SongsModel>>?>(
        keep.take(songs, likes, rules, index)?.let { request to it }, request,
    ) {
        if (value?.first === request) return@produceState
        val rows = withContext(Dispatchers.Default) { eligibleCollectionRows(songs, likes, rules, index) { ensureActive() } }
        keep.put(rows, songs, likes, rules, index)
        value = request to rows
    }
    // A new profile/content preference must never show or play the old generation.
    return result?.takeIf { it.first === request }?.second
}

/** Scope a queue without overwriting metadata or syncing the projection back to the user's library. */
internal fun com.music.spotui.data.entity.ContextPageModel.forPlayback(rows: List<SongsModel>) =
    copy(type = "liked-filtered", tracks = rows, complete = true, freshForSync = false, syncSession = null)
