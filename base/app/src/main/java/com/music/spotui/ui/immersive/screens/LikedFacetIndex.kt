/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.IndexKind
import com.music.spotui.data.index.IndexedItem
import com.music.spotui.data.local.ListenHistory
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale

internal enum class LikedFacet { LIKED, DOWNLOAD, TAG, ARTIST, ALBUM, YEAR, LENGTH, CONTENT, HISTORY }
internal data class LikedFacetKey(val facet: LikedFacet, val id: String)
internal data class LikedFacetOption(val key: LikedFacetKey, val label: String = "", val count: Int = 0)
internal val RecentLikes = LikedFacetKey(LikedFacet.LIKED, "30d")
internal val DownloadedLikes = LikedFacetKey(LikedFacet.DOWNLOAD, "saved")
internal val ExplicitLikes = LikedFacetKey(LikedFacet.CONTENT, "explicit")
internal val PlayedLikes = LikedFacetKey(LikedFacet.HISTORY, "played")
internal val RecentPlayedLikes = LikedFacetKey(LikedFacet.HISTORY, "30d")

private fun stamp(iso: String) = if (iso.isBlank()) null else runCatching { Instant.parse(iso) }.getOrNull()
private fun normalized(text: String) = text.trim().lowercase(Locale.ROOT)

/** One off-main pass over this account's real song metadata. Unknown fields never match a filter. */
internal class LikedFacetIndex private constructor(
    val options: List<LikedFacetOption>,
    private val rows: Map<SongsModel, Set<LikedFacetKey>>,
) {
    fun matching(songs: List<SongsModel>, selected: Set<LikedFacetKey>): List<SongsModel> {
        if (selected.isEmpty()) return songs
        val grouped = selected.groupBy(LikedFacetKey::facet).values
        // Any value in each chosen group; all of the chosen groups. Preserve song order.
        return songs.filter { song ->
            val keys = rows[song] ?: return@filter false
            grouped.all { choices -> choices.any { it in keys } }
        }
    }

    companion object {
        fun build(songs: List<SongsModel>, index: Map<String, IndexedItem>, downloadIds: Set<String>,
            now: Instant, checkpoint: () -> Unit = {}): LikedFacetIndex {
            val rows = HashMap<SongsModel, Set<LikedFacetKey>>(songs.size)
            val counts = LinkedHashMap<LikedFacetKey, LikedFacetOption>()
            val month = now.minus(30, ChronoUnit.DAYS)
            val historyWindow = month.toEpochMilli()..now.toEpochMilli()
            val currentYear = now.atOffset(ZoneOffset.UTC).year
            songs.forEachIndexed { n, song ->
                if (n % 64 == 0) checkpoint()
                val row = HashSet<LikedFacetKey>()
                fun add(key: LikedFacetKey, label: String = "") {
                    if (row.add(key)) {
                        val old = counts[key]
                        counts[key] = LikedFacetOption(key, old?.label ?: label, (old?.count ?: 0) + 1)
                    }
                }
                if (stamp(song.addedAt)?.let { it >= month && it <= now } == true) add(RecentLikes)
                if (song.explicit) add(ExplicitLikes)
                val id = song.spotifyTrackId
                if (id.isNotBlank()) {
                    if (id in downloadIds) add(DownloadedLikes)
                    val item = index["spotify:track:" + id]?.takeIf { it.kind == IndexKind.TRACK }
                    if (item != null) {
                        if (item.year in 1000..currentYear) {
                            val year = item.year.toString()
                            add(LikedFacetKey(LikedFacet.YEAR, year), year)
                        }
                        if (item.playCount > 0) {
                            add(PlayedLikes)
                            if (item.lastPlayed in historyWindow) add(RecentPlayedLikes)
                        }
                        item.tags.map(String::trim).filter(String::isNotEmpty).forEach { tag ->
                            add(LikedFacetKey(LikedFacet.TAG, normalized(tag)), tag)
                        }
                    }
                }
                val names = ListenHistory.artistsOf(song.singer, song.artistIds)
                val aligned = song.artistIds.size == names.size
                names.forEachIndexed { i, name ->
                    val key = song.artistIds.getOrNull(i)?.takeIf { aligned && it.isNotBlank() }
                        ?.let { "id:" + it } ?: "credit:" + normalized(name)
                    add(LikedFacetKey(LikedFacet.ARTIST, key), name)
                }
                song.album.trim().takeIf(String::isNotBlank)?.let { album ->
                    val key = song.albumId.takeIf(String::isNotBlank)?.let { "id:" + it } ?: "title:" + normalized(album)
                    add(LikedFacetKey(LikedFacet.ALBUM, key), album)
                }
                if (song.durationMs > 0) {
                    val length = when {
                        song.durationMs < 180_000 -> "short"
                        song.durationMs < 300_000 -> "medium"
                        else -> "long"
                    }
                    add(LikedFacetKey(LikedFacet.LENGTH, length))
                }
                rows[song] = row
            }
            return LikedFacetIndex(counts.values.sortedWith(compareBy<LikedFacetOption> { it.key.facet }
                .thenByDescending { it.count }.thenBy { normalized(it.label) }.thenBy { it.key.id }), rows)
        }
    }
}

/** Never infer when a song was saved. Newest verified saves first, preserving order at equal timestamps. */
internal fun latestLikedArtwork(tracks: List<SongsModel>, now: Instant, cover: (String) -> String?): List<String> =
    buildList {
        val albums = HashSet<String>()
        val images = HashSet<String>()
        tracks.asSequence().mapNotNull { row ->
            stamp(row.addedAt)?.takeIf { it <= now }?.let { it to row }
        }.sortedByDescending { it.first }.forEach { (_, row) ->
            if (size >= 12) return@buildList
            val url = cover(row.coverUri.trim()) ?: return@forEach
            if (url in images || row.albumId.isNotBlank() && row.albumId in albums) return@forEach
            images += url
            if (row.albumId.isNotBlank()) albums += row.albumId
            add(url)
        }
    }
