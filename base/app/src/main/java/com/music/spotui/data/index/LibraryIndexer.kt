package com.music.spotui.data.index

import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.offline.OfflineStore

/**
 * Turns the library calls the app already makes into rows for [LibraryIndex]. The screens keep
 * their own lists; nothing here is awaited by one — a rebuild lands on the index when the call that
 * fed it answers.
 */
object LibraryIndexer {
    /** The saved albums, artists and playlists of "Your Library" (folders hold rows, not facts). */
    fun library(entries: List<LibraryEntry>, session: Long? = LibraryIndex.session) {
        if (session == null || session != LibraryIndex.session) return
        val rows = entries.mapNotNull { rowOf(it) }
        LibraryIndex.reconcile("library", rows, session)
    }

    /** The followed shows, read apart from the library list. */
    fun shows(entries: List<LibraryEntry>, session: Long? = LibraryIndex.session) {
        if (session == null || session != LibraryIndex.session) return
        LibraryIndex.reconcile("shows", entries.mapNotNull { rowOf(it) }, session)
    }

    /** Liked Songs: the one track list the app reads in full. */
    fun liked(tracks: List<SongsModel>, session: Long? = LibraryIndex.session) {
        if (session == null || session != LibraryIndex.session) return
        val ownsDownloads = LibraryIndex.ownsDownloads(session)
        val rows = tracks.filter { it.spotifyTrackId.isNotBlank() && !it.isEpisode }.map { song ->
            val uri = "spotify:track:${song.spotifyTrackId}"
            val artists = ListenHistory.artistsOf(song.singer, song.artistIds)
            IndexedItem(
                uri = uri, kind = IndexKind.TRACK, name = song.title, artists = artists, album = song.album,
                durationMs = song.durationMs.toLong(), explicit = song.explicit, addedAt = song.addedAt,
                downloaded = ownsDownloads && OfflineStore.isDownloaded(song.spotifyTrackId),
                aiSuspect = AiSuspect.check(song.title, artists, song.album, emptyList()).suspect,
            )
        }
        LibraryIndex.reconcile("liked", rows, session)
    }

    /**
     * An album page opened: the album and its songs, with the release year Spotify gives the album
     * and the length it gives each song. Folded in beside the library's rows, never replacing them.
     */
    fun album(album: app.myspoti.api.Album, songs: List<SongsModel>, session: Long? = LibraryIndex.session) {
        if (session == null || session != LibraryIndex.session) return
        val ownsDownloads = LibraryIndex.ownsDownloads(session)
        val year = album.releaseDate?.take(4)?.toIntOrNull() ?: 0
        val artists = album.artists.map { it.name }
        val rows = ArrayList<IndexedItem>(songs.size + 1)
        rows += IndexedItem(
            uri = album.uri, kind = IndexKind.ALBUM, name = album.name, artists = artists, year = year, sources = listOf("album"),
            aiSuspect = AiSuspect.check(album.name, artists, "", emptyList()).suspect,
        )
        for (song in songs) {
            if (song.spotifyTrackId.isBlank() || song.isEpisode) continue
            val by = ListenHistory.artistsOf(song.singer, song.artistIds)
            rows += IndexedItem(
                uri = "spotify:track:${song.spotifyTrackId}", kind = IndexKind.TRACK, name = song.title,
                artists = by, album = album.name, durationMs = song.durationMs.toLong(), explicit = song.explicit,
                addedAt = song.addedAt, downloaded = ownsDownloads && OfflineStore.isDownloaded(song.spotifyTrackId), year = year,
                sources = listOf("album"),
                aiSuspect = AiSuspect.check(song.title, by, album.name, emptyList()).suspect,
            )
        }
        LibraryIndex.upsert(rows, session)
    }

    private fun rowOf(e: LibraryEntry): IndexedItem? {
        val kind = when {
            e.isFolder -> return null
            e.uri.startsWith("spotify:artist:") -> IndexKind.ARTIST
            e.uri.startsWith("spotify:show:") -> IndexKind.SHOW
            e.uri.startsWith("spotify:album:") -> IndexKind.ALBUM
            e.isPlaylist || e.uri.startsWith("spotify:playlist:") -> IndexKind.PLAYLIST
            else -> return null
        }
        if (e.uri.isBlank()) return null
        val artists = e.artists.ifBlank { e.subtitle.substringBefore(" • ") }
            .split(", ").map { it.trim() }.filter { it.isNotEmpty() }
        return IndexedItem(
            uri = e.uri, kind = kind, name = e.name, artists = artists, addedAt = e.addedAt,
            aiSuspect = kind == IndexKind.ALBUM && AiSuspect.check(e.name, artists, "", emptyList()).suspect,
        )
    }
}
