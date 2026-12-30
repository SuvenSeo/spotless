/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.IndexKind
import com.music.spotui.data.index.IndexedItem
import com.music.spotui.data.index.TrackFilter
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class CollectionProjectionAuditTest {
    private val now = Instant.parse("2026-12-17T00:00:00Z")
    private fun row(i: Int, album: String = "Night Drive", credit: String = "Artist $i") =
        SongsModel(i,"Track $i",album,credit,"","spotify:track:$i",spotifyTrackId="$i",
            durationMs=162_000, albumId="id-$i", artistIds=listOf("artist-$i"))
    @Test fun sameTitleAlbumsStayDistinctAndCanBeIdentifiedWithoutCatalogKeys() {
        val a = row(1)
        val b = row(2, credit = a.singer)
        val c = row(3).copy(albumId="")
        val d = row(4).copy(albumId="")
        val songs = listOf(a,b,c,d)
        val indexed = mapOf(a.url to IndexedItem(a.url,IndexKind.TRACK,year=2020), b.url to IndexedItem(b.url,IndexKind.TRACK,year=2023))
        val catalog = LikedFacetIndex.build(songs,indexed,emptySet(),now)
        val albums = catalog.byFacet[LikedFacet.ALBUM].orEmpty()
        assertEquals(4, albums.size)
        assertEquals(4, albums.map { it.label }.toSet().size)
        assertEquals(1, catalog.matching(songs, setOf(albums.first { "2020" in it.label }.key)).single().id)
        assertTrue(albums.all { catalog.matching(songs, setOf(it.key)).size == 1 })
    }

    @Test fun globalRulesHideBothRowsAndFacetFacts() {
        val a = row(1).copy(explicit=true)
        val b = row(2)
        val c = row(3)
        val d = row(4)
        val indexed = mapOf(b.url to IndexedItem(b.url,IndexKind.TRACK, aiSuspect=true))
        val eligible = eligibleCollectionRows(listOf(a,b,c,d), mapOf(c.url to false),
            TrackFilter(hideExplicit = true, hideAiGuess = true), indexed)
        assertEquals(listOf(d), eligible)
        val catalog = LikedFacetIndex.build(eligible,indexed,emptySet(),now)
        assertFalse(catalog.byKey.containsKey(ExplicitLikes))
        assertEquals("Artist 4", catalog.byFacet[LikedFacet.ARTIST]?.single()?.label)
    }

    @Test fun projectionPreservesOccurrenceKeysAndCanCancelAtScale() {
        for (n in listOf(1_000,10_000,50_000)) {
            val rows = List(n) { i -> row(i, if (i % 3 == 0) "One" else "Two", credit="Artist").copy(albumId="album-${i % 3}") }
            val keys = rows.mapIndexed { i, r -> "row:${r.id}:$i" }
            var buildCheckpoints = 0
            val catalog = LikedFacetIndex.build(rows,emptyMap(),emptySet(),now) { buildCheckpoints++ }
            val kept = catalog.matchingRows(rows to keys,setOf(LikedFacetKey(LikedFacet.ALBUM,"id:album-0")))
            assertEquals(rows.filter { it.id % 3 == 0 }, kept.first)
            assertEquals(kept.first.map { keys[it.id] }, kept.second)
            assertTrue(buildCheckpoints >= n / 64)
            var checkpoints = 0
            try {
                catalog.matchingRows(rows to keys,setOf(LikedFacetKey(LikedFacet.ALBUM,"id:album-0"))) {
                    if (++checkpoints == 3) throw java.util.concurrent.CancellationException("test")
                }
                fail("A superseded query must be cancellable.")
            } catch (_: java.util.concurrent.CancellationException) {
                assertEquals(3,checkpoints)
            }
        }
    }
}
