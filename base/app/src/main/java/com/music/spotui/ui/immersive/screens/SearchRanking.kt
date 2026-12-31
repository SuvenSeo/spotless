/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.AlbumsModel
import com.music.spotui.data.entity.ArtistsModel
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.entity.PodcastModel
import com.music.spotui.data.entity.SearchResults
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.ui.components.foldForFind

/** The one result promoted over the sections, of whichever kind fits the words best. */
internal sealed interface TopHit {
    data class Song(val song: SongsModel) : TopHit
    data class Artist(val artist: ArtistsModel) : TopHit
    data class Album(val album: AlbumsModel) : TopHit
    data class Playlist(val playlist: LibraryEntry) : TopHit
    data class Show(val show: PodcastModel) : TopHit
}

/** Rows a kind shows under "Top" before its "See all". */
internal const val SEARCH_GROUP_ROWS = 4

private const val LOOKED_AT = 5

/**
 * The best match for [query] by name: the whole name, then its start, then every word in it, then
 * every word in the name and its artists. Only the first few of each kind are looked at (the
 * service's own order already says which are popular), and an artist wins only when the songs found
 * are theirs too: "Hello" is a song far more often than the artist of that name.
 */
internal fun bestMatch(query: String, data: SearchResults): TopHit? {
    val term = foldForFind(query.trim())
    val words = term.split(' ').filter { it.isNotEmpty() }
    fun score(name: String, by: String = ""): Int {
        val n = foldForFind(name)
        return when {
            words.isEmpty() || n.isBlank() -> 0
            n == term -> 4
            n.startsWith(term) -> 3
            words.all { it in n } -> 2
            by.isNotBlank() && foldForFind(by).let { b -> words.all { it in n || it in b } && words.any { it in n } } -> 2
            else -> 0
        }
    }
    val singers = data.songs.take(LOOKED_AT).map { foldForFind(it.singer) }
    val candidates = buildList<Pair<Int, TopHit>> {
        data.artists.take(LOOKED_AT).forEach { a ->
            val name = foldForFind(a.name)
            if (data.songs.isEmpty() || singers.any { name.isNotBlank() && name in it }) add(score(a.name) to TopHit.Artist(a))
        }
        data.songs.take(LOOKED_AT).forEach { add(score(it.title, it.singer) to TopHit.Song(it)) }
        data.albums.take(LOOKED_AT).forEach { add(score(it.name, it.artists) to TopHit.Album(it)) }
        data.playlists.take(LOOKED_AT).forEach { add(score(it.name) to TopHit.Playlist(it)) }
        data.shows.take(LOOKED_AT).forEach { add(score(it.name) to TopHit.Show(it)) }
    }
    // maxByOrNull keeps the first of equals: the kinds in the order above, each in its own order.
    val best = candidates.maxByOrNull { it.first }
    if (best != null && best.first > 0) return best.second
    return data.songs.firstOrNull()?.let(TopHit::Song)
        ?: data.artists.firstOrNull()?.let(TopHit::Artist)
        ?: data.albums.firstOrNull()?.let(TopHit::Album)
        ?: data.playlists.firstOrNull()?.let(TopHit::Playlist)
        ?: data.shows.firstOrNull()?.let(TopHit::Show)
}

/** [data] without the promoted result, so it is not listed a second time right under itself. */
internal fun withoutTopHit(data: SearchResults, hit: TopHit?): SearchResults = when (hit) {
    null -> data
    is TopHit.Song -> data.copy(songs = data.songs - hit.song)
    is TopHit.Artist -> data.copy(artists = data.artists - hit.artist)
    is TopHit.Album -> data.copy(albums = data.albums - hit.album)
    is TopHit.Playlist -> data.copy(playlists = data.playlists - hit.playlist)
    is TopHit.Show -> data.copy(shows = data.shows - hit.show)
}
