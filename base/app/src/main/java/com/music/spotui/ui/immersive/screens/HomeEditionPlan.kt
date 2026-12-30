/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.api.Api
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.preferences.HomeLayout

/** The optional music arrangements reuse the server's objects, never labels or destinations from a demo. */
internal fun HomeLayout.appliesTo(parent: String): Boolean =
    this != HomeLayout.CURRENT && this != HomeLayout.PREVIOUS &&
        (parent.isEmpty() || parent == "music-chip")

internal val HomeItem.isLikedTile: Boolean
    get() = this is HomeItem.Playlist && id == Api.HomeCache.LIKED_SONGS_ID

internal val HomeItem.playUri: String
    get() = if (isLikedTile) "spotify:collection:tracks" else contextUri()

internal data class HomeEditionPlan(
    val layout: HomeLayout,
    val shortcuts: List<HomeItem>,
    val feature: List<HomeItem>,
    val heading: String,
    val remaining: List<HomeSection>,
) {
    val fullBleed get() = layout == HomeLayout.APERTURE && feature.isNotEmpty()
}

/**
 * Promote a collection only once, by kind + id. Preserve all non-promoted items in their original
 * shelves (including the tail of long ones). Never translate a chart, a search or an artist into
 * a made-up genre or "Made for you" mix. If Spotify sent only artists, leave the artist shelf.
 */
internal fun homeEditionPlan(
    layout: HomeLayout,
    shortcuts: List<HomeItem>,
    sections: List<HomeSection>,
    hasResume: Boolean = false,
): HomeEditionPlan {
    val items = sections.flatMap { it.items }
    val eligible: (HomeItem) -> Boolean = {
        (it is HomeItem.Album || it is HomeItem.Playlist && !it.isLikedTile) &&
            it.name.isNotBlank() && it.contextUri().isNotBlank()
    }
    val lead = if (layout == HomeLayout.PRISM || layout == HomeLayout.RECORD_DESK) {
        sections.firstOrNull { s -> s.items.count { it is HomeItem.Playlist && eligible(it) } >= 3 }
            ?: sections.firstOrNull { s -> s.items.any(eligible) }
    } else null
    val feature = when (layout) {
        HomeLayout.APERTURE, HomeLayout.LISTENING_ROOM, HomeLayout.REWIND -> {
            val albums = items.filterIsInstance<HomeItem.Album>().filter(eligible)
                .ifEmpty { shortcuts.filterIsInstance<HomeItem.Album>().filter(eligible) }
            val candidates = when {
                layout == HomeLayout.REWIND && hasResume -> emptyList()
                albums.isNotEmpty() -> albums
                layout == HomeLayout.LISTENING_ROOM -> emptyList()
                else -> items.filter(eligible).ifEmpty { shortcuts.filter(eligible) }
            }
            candidates.distinctBy { it.playUri }.take(if (layout == HomeLayout.REWIND) 1 else 4)
        }
        HomeLayout.PRISM, HomeLayout.RECORD_DESK ->
            lead?.items.orEmpty().filter(eligible).distinctBy { it.playUri }.take(12)
        else -> emptyList()
    }
    val promoted = feature.mapTo(hashSetOf()) { it.playUri }
    val remaining = sections.mapNotNull { s ->
        s.copy(items = s.items.filterNot { it.playUri in promoted }).takeIf { it.items.isNotEmpty() }
    }
    val visibleShortcuts = if (sections.isNotEmpty()) shortcuts else
        shortcuts.filterNot { it.playUri in promoted }
    return HomeEditionPlan(layout, visibleShortcuts, feature, lead?.title.orEmpty(), remaining)
}

/** Restore positions, not copies of a previous feed. Retired cards can never be resurrected. */
internal fun orderedDeskTiles(items: List<HomeItem>, order: List<String>): List<HomeItem> {
    val slots = items.filterNot { it.isLikedTile }
    val ranks = order.withIndex().associate { it.value to it.index }
    return slots.sortedBy { ranks[it.contextUri()] ?: Int.MAX_VALUE }
}

/** A snapshot of the active account's library, separate from the network Home feed. */
internal data class HomeEditionLibrary(
    val listens: List<ListenHistory.Listen> = emptyList(),
    val liked: List<SongsModel>? = null,
    val album: String = "",
    val elapsedMs: Long? = null,
    val durationMs: Long? = null,
    val likedCount: Int? = liked?.size,
)

internal fun ListenHistory.Listen.trackIdOrNull(): String? =
    key.takeIf { episode != true && it.startsWith("spotify:track:") && title.isNotBlank() }
        ?.removePrefix("spotify:track:")?.substringBefore('|')
        ?.takeIf { it.length == 22 && it.all { c -> c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' } }

/** A track that appeared twice in the recap is genuinely on repeat. Searches and skips are not. */
internal fun editionPlays(
    listens: List<ListenHistory.Listen>,
    layout: HomeLayout,
): List<ListenHistory.Listen> {
    val actual = listens.filter { it.trackIdOrNull() != null && it.playedMs >= ListenHistory.MIN_PLAYED_MS && it.startedAtMs > 0L }
        .distinctBy { it.trackIdOrNull() to it.atMs }
        .sortedByDescending { it.atMs }
    if (layout == HomeLayout.REWIND) return actual.take(20)
    val distinct = actual.distinctBy { it.trackIdOrNull() }
    if (layout != HomeLayout.APERTURE) return distinct.take(5)
    val count = actual.groupingBy { it.trackIdOrNull() }.eachCount()
    return distinct.filter { count.getValue(it.trackIdOrNull()) > 1 }
        .sortedByDescending { count.getValue(it.trackIdOrNull()) }.take(5)
}
