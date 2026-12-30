/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import com.music.spotui.data.entity.SongsModel

/** The explicit order, or the supplied list, when there is no Spotify context to resume. */
internal object FallbackQueueOrder {
    private const val TRACK = "spotify:track:"

    fun after(
        id: String, rows: List<SongsModel>, picked: SongsModel?, order: List<String>?, shuffle: Boolean,
    ): List<SongsModel> {
        if (id.isBlank()) return emptyList()
        // An explicit order wins over shuffle. Keep each occurrence, even for the same URI.
        val queue = if (order == null) rows else {
            val byId = mutableMapOf<String, ArrayDeque<SongsModel>>()
            rows.forEach { byId.getOrPut(it.spotifyTrackId) { ArrayDeque() }.addLast(it) }
            order.mapNotNull { uri ->
                if (!uri.startsWith(TRACK)) return@mapNotNull null
                val key = uri.removePrefix(TRACK)
                if (key.isBlank()) return@mapNotNull null
                byId[key]?.removeFirstOrNull() ?: SongsModel().copy(url = uri, spotifyTrackId = key)
            }
        }
        val selected = if (picked == null) -1 else queue.indexOfFirst { it === picked && it.spotifyTrackId == id }
        val at = if (selected >= 0) selected else queue.indexOfFirst { it.spotifyTrackId == id }
        if (at < 0) return emptyList()
        val deal = shuffle && order == null
        val tail = queue.filterIndexed { index, song ->
            (if (deal) index != at else index > at) && song.playable && !song.isEpisode && song.spotifyTrackId.isNotBlank()
        }
        return if (deal) tail.shuffled() else tail
    }
}
