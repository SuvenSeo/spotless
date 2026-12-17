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
    val byKey = options.associateBy(LikedFacetOption::key)
    val byFacet = options.groupBy { it.key.facet }
    val quick = listOfNotNull(byKey[RecentLikes], byKey[DownloadedLikes]) + byFacet[LikedFacet.TAG].orEmpty()

    fun matching(songs: List<SongsModel>, selected: Set<LikedFacetKey>): List<SongsModel> =
        matchingRows(songs to emptyList(), selected).first

    /** Preserve occurrence identity when earlier duplicates are filtered out. */
    fun matchingRows(source: Pair<List<SongsModel>, List<String>>, selected: Set<LikedFacetKey>,
        checkpoint: () -> Unit = {},
    ): Pair<List<SongsModel>, List<String>> {
        if (selected.isEmpty()) return source
        val grouped = selected.groupBy(LikedFacetKey::facet).values
        val kept = ArrayList<SongsModel>()
        val keys = ArrayList<String>()
        source.first.forEachIndexed { i, song ->
            if (i % 128 == 0) checkpoint()
            val present = rows[song] ?: return@forEachIndexed
            if (grouped.all { choices -> choices.any { it in present } }) {
                kept.add(song)
                source.second.getOrNull(i)?.let(keys::add)
            }
        }
        return kept to keys
    }

    companion object {
        fun build(songs: List<SongsModel>, index: Map<String, IndexedItem>, downloadIds: Set<String>,
            now: Instant, checkpoint: () -> Unit = {}): LikedFacetIndex {
            val rows = HashMap<SongsModel, Set<LikedFacetKey>>(songs.size)
            val counts = LinkedHashMap<LikedFacetKey, LikedFacetOption>()
            val albumHints = HashMap<LikedFacetKey, AlbumHint>()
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
                val item = index["spotify:track:" + id]?.takeIf { id.isNotBlank() && it.kind == IndexKind.TRACK }
                if (id.isNotBlank()) {
                    if (id in downloadIds) add(DownloadedLikes)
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
                    val credit = song.singer.trim()
                    val year = item?.year?.takeIf { it in 1000..currentYear }
                    // A catalog id is authoritative. Unknown ids do not justify conflating two same-title records.
                    val fallback = if (credit.isBlank()) "track:" + song.url
                        else "credit:" + albumPart(normalized(album)) + albumPart(normalized(credit)) + year.orEmptyYear()
                    val key = LikedFacetKey(LikedFacet.ALBUM, song.albumId.takeIf(String::isNotBlank)?.let { "id:" + it } ?: fallback)
                    add(key, album)
                    albumHints[key] = albumHints[key]?.merge(credit, year) ?: AlbumHint(credit, year)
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
            checkpoint()
            val labelled = distinguishAlbums(counts.values, albumHints, checkpoint)
            return LikedFacetIndex(labelled.sortedWith(compareBy<LikedFacetOption> { it.key.facet }
                .thenByDescending { it.count }.thenBy { normalized(it.label) }.thenBy { it.key.id }), rows)
        }
    }
}

private fun albumPart(s: String) = "${s.length}:$s"
private fun Int?.orEmptyYear() = this?.toString().orEmpty()

private data class AlbumHint(val credit: String, val year: Int?) {
    fun merge(other: String, value: Int?) = AlbumHint(
        listOf(credit, other).filter(String::isNotBlank).minOrNull().orEmpty(),
        listOfNotNull(year, value).minOrNull(),
    )
}

/** Add real credits/years only when names collide. If those match too, label distinct catalog editions. */
private fun distinguishAlbums(options: Collection<LikedFacetOption>, hints: Map<LikedFacetKey, AlbumHint>,
    checkpoint: () -> Unit,
): List<LikedFacetOption> {
    val duplicates = options.filter { it.key.facet == LikedFacet.ALBUM }.groupBy { normalized(it.label) }
        .values.filter { it.size > 1 }
    val labels = HashMap<LikedFacetKey, String>()
    duplicates.forEachIndexed { i, group ->
        if (i % 128 == 0) checkpoint()
        val details = group.associateWith { option ->
            val hint = hints[option.key]
            listOfNotNull(option.label, hint?.credit?.takeIf(String::isNotBlank), hint?.year?.toString()).joinToString(" · ")
        }
        details.entries.groupBy { normalized(it.value) }.values.forEach { same ->
            same.sortedBy { it.key.key.id }.forEachIndexed { n, item ->
                labels[item.key.key] = if (same.size == 1) item.value else "${item.value} (${n + 1})"
            }
        }
    }
    return options.map { labels[it.key]?.let { label -> it.copy(label = label) } ?: it }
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
