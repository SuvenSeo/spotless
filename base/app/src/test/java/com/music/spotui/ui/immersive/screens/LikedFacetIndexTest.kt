/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.IndexKind
import com.music.spotui.data.index.IndexedItem
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class LikedFacetIndexTest {
    private val now=Instant.parse("2026-12-16T12:00:00Z")
    private fun song(i:Int, added:String="", length:Int=180000)=SongsModel(i,"Song "+i,"Album "+i,"Tyler, The Creator",
        "image-"+i,"spotify:track:track"+i,"track"+i,durationMs=length,albumId="album"+i,
        addedAt=added,artistIds=listOf("artist"))
    private fun item(s:SongsModel,tags:List<String>,year:Int=0,plays:Int=0,last:Long=0L)=IndexedItem(
        s.url,IndexKind.TRACK,tags=tags,year=year,playCount=plays,lastPlayed=last)
    @Test fun truthfulFacetsStableClearAndIntersection(){
        val a=song(1,"2026-11-16T12:00:00Z",179999)
        val b=song(2,"2026-12-15T12:00:00Z",300000).copy(explicit=true)
        val c=song(3,"2026-11-16T11:59:59Z",0)
        val d=song(4,"2099-12-16T12:00:00Z",299999)
        val rows=listOf(b,c,a,d)
        val index=LikedFacetIndex.build(rows,mapOf(
            a.url to item(a,listOf("Chill"," chill "),2020,2,now.minusSeconds(5000).toEpochMilli()),
            b.url to item(b,listOf("Energy"),2022,1), c.url to item(c,listOf("chill")),
        ),setOf(a.spotifyTrackId,c.spotifyTrackId,"unrelated"),now)
        val chill=LikedFacetKey(LikedFacet.TAG,"chill")
        val energy=LikedFacetKey(LikedFacet.TAG,"energy")
        fun match(vararg key:LikedFacetKey)=index.matching(rows,key.toSet())
        assertEquals(2,index.options.single { it.key==chill }.count)
        assertEquals(listOf(b,a),match(RecentLikes))
        assertEquals(listOf(c,a),match(DownloadedLikes))
        assertEquals(listOf(b),match(ExplicitLikes))
        assertEquals(listOf(b,a),match(PlayedLikes))
        assertEquals(listOf(a),match(RecentPlayedLikes))
        assertEquals(listOf(a),match(chill,energy,RecentLikes,DownloadedLikes))
        assertEquals(listOf(a),match(LikedFacetKey(LikedFacet.YEAR,"2020")))
        assertEquals(listOf(a),match(LikedFacetKey(LikedFacet.LENGTH,"short")))
        assertEquals(listOf(b),match(LikedFacetKey(LikedFacet.LENGTH,"long")))
        assertEquals(listOf(d),match(LikedFacetKey(LikedFacet.LENGTH,"medium")))
        assertEquals(listOf(b),match(LikedFacetKey(LikedFacet.ALBUM,"id:album2")))
        assertEquals("Tyler, The Creator",index.options.single { it.key==LikedFacetKey(LikedFacet.ARTIST,"id:artist") }.label)
        assertSame(rows,match())
        assertTrue(match(ExplicitLikes,DownloadedLikes).isEmpty())
    }
    @Test fun unknownsWrongKindsAndEmptyList(){
        val a=song(1,"bad-date",0).copy(album="",singer="",albumId="",artistIds=emptyList())
        val idx=LikedFacetIndex.build(listOf(a),mapOf(a.url to item(a,listOf("Pop"),2020).copy(kind=IndexKind.ALBUM)),emptySet(),now)
        assertTrue(idx.options.isEmpty())
        assertTrue(idx.matching(listOf(a),setOf(RecentLikes)).isEmpty())
        assertTrue(LikedFacetIndex.build(emptyList(),emptyMap(),emptySet(),now).options.isEmpty())
    }
    @Test fun allRealArtistCreditsAndTagsRemainSelectable(){
        val rows=(1..3266).map { song(it).copy(singer="Artist "+it,artistIds=listOf("artist"+it)) }
        val idx=LikedFacetIndex.build(rows,rows.associate { it.url to item(it,listOf("Tag "+it.id)) },emptySet(),now)
        assertEquals(rows.size,idx.options.count { it.key.facet==LikedFacet.ARTIST })
        assertEquals(rows.size,idx.options.count { it.key.facet==LikedFacet.TAG })
        assertEquals(listOf(rows.last()),idx.matching(rows,setOf(LikedFacetKey(LikedFacet.TAG,"tag 3266"))))
    }
    @Test fun artworkNewestKnownDatesOnlyDistinctAlbumsAndTies(){
        val a=song(1,"2026-12-11T12:00:00Z")
        val b=song(2,"2026-12-15T11:00:00+01:00")
        val c=song(3,"2026-12-15T10:00:00Z").copy(albumId=b.albumId)
        val d=song(4,"2026-12-15T09:00:00Z").copy(coverUri=b.coverUri)
        val e=song(5,"2026-12-16T11:00:00Z").copy(coverUri="")
        val f=song(6,"2099-12-16T11:00:00Z")
        assertEquals(listOf(b.coverUri,a.coverUri),latestLikedArtwork(listOf(a,b,c,d,e,f),now){ it.takeIf(String::isNotBlank) })
        val many=(1..40).map{song(it,now.minusSeconds(it.toLong()).toString())}.reversed()
        assertEquals((1..12).map {"image-"+it},latestLikedArtwork(many,now){it})
        assertTrue(latestLikedArtwork(listOf(song(99)),now){it}.isEmpty())
    }
}
