/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.myspoti.engine.R
import com.music.spotui.data.Connection
import com.music.spotui.data.api.Api
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.offline.OfflineCollections
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.radio.RadioFeaturePref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.screens.LOCAL_PLAYLIST_PREFIX

/**
 * What still opens and plays with no network, for the cards and rows of Home and Library: song rows
 * already dim what cannot play, and a playlist or an album at full strength looked playable.
 */
internal object OnThisPhone {
    /** The uris of the albums and playlists downloaded whole, with at least one song on the phone. */
    val lists: Set<String> by derivedStateOf {
        OfflineCollections.collections.values
            .filter { c -> c.trackIds.any { OfflineStore.tracks.containsKey(it) } }
            .mapTo(HashSet()) { it.uri }
    }

    private val anySong: Boolean by derivedStateOf { OfflineStore.tracks.isNotEmpty() }

    /** Kept on the phone: its own folders and playlists, and what was downloaded. A Spotify folder is only a shelf. */
    fun holds(entry: LibraryEntry): Boolean = when {
        entry.isFolder -> false
        entry.spotifyId.startsWith(LOCAL_PLAYLIST_PREFIX) -> true
        entry.spotifyId == Api.HomeCache.LOCAL_FILES_ID || entry.spotifyId == Api.HomeCache.DOWNLOADS_ID -> true
        entry.spotifyId == RadioFeaturePref.LIBRARY_ENTRY_ID -> false
        entry.spotifyId == Api.HomeCache.LIKED_SONGS_ID -> anySong
        else -> isDownloaded(entry)
    }

    /** An album or a playlist downloaded as a whole. */
    fun isDownloaded(entry: LibraryEntry): Boolean =
        !entry.isFolder && ("spotify:" + (if (entry.isPlaylist) "playlist" else "album") + ":" + entry.spotifyId) in lists

    fun holds(item: HomeItem): Boolean = when (item) {
        is HomeItem.Album -> "spotify:album:${item.id}" in lists
        is HomeItem.Playlist -> if (item.id == Api.HomeCache.LIKED_SONGS_ID) anySong else "spotify:playlist:${item.id}" in lists
        is HomeItem.Show -> item.isEpisode && OfflineStore.tracks.containsKey("episode:${item.id}")
        is HomeItem.Artist -> false
    }
}

/** Offline, and [item] is not on the phone. Redraws only the card whose answer changes. */
@Composable
internal fun rememberAway(item: HomeItem): Boolean {
    val away by remember(item) { derivedStateOf { Connection.offline && !OnThisPhone.holds(item) } }
    return away
}

/** As above for a row of the library. A folder still opens on what was last read, so it is not dimmed. */
@Composable
internal fun rememberAway(entry: LibraryEntry): Boolean {
    val away by remember(entry) { derivedStateOf { Connection.offline && !entry.isFolder && !OnThisPhone.holds(entry) } }
    return away
}

/** Has TalkBack say that a card needs a connection. The picture shows it with [dimmedArt]. */
@Composable
internal fun Modifier.saidAway(away: Boolean): Modifier {
    if (!away) return this
    val why = stringResource(R.string.immersive_offline_needs_connection)
    return semantics { stateDescription = why }
}

/** Dims the picture of what needs a connection. Its words are left alone, so they stay readable. */
internal fun Modifier.dimmedArt(away: Boolean): Modifier = if (away) alpha(AWAY_ART_ALPHA) else this

/**
 * As [dimmedArt], for a picture with words over it: it fades into the scrim those words are read
 * on rather than into the page, so they only get easier to read.
 */
internal fun Modifier.dimmedUnderWords(away: Boolean): Modifier =
    if (away) background(Immersive.Scrim).alpha(AWAY_ART_ALPHA) else this

/** How much of a picture is left when what it opens needs a connection. */
internal const val AWAY_ART_ALPHA = 0.45f
