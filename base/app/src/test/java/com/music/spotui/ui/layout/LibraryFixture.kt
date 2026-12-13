/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import android.content.Context
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.offline.OfflineAccounts
import com.music.spotui.data.preferences.cacheLibraryEntries
import com.music.spotui.data.preferences.getCachedLibraryEntries
import org.junit.Assert.assertEquals

/** An unowned cache write is intentionally ignored. Exercise the same confirmed-account
 * path that LibraryViewModel reads, and fail at setup if the fixture did not survive it. */
internal fun seedLibraryFixture(context: Context, entries: List<LibraryEntry>) {
    val owner = OfflineAccounts.keyOf("spotless-layout-fixture")
    LibraryIndex.confirm(context, "layout-fixture", owner)
    assertEquals(owner, LibraryIndex.ownerKey)
    cacheLibraryEntries(context, entries)
    assertEquals(entries.map { it.spotifyId to it.name }, getCachedLibraryEntries(context).map { it.spotifyId to it.name })
}

internal fun seedPlaylistFixture(context: Context, playlistId: String, playlistName: String) {
    seedLibraryFixture(
        context,
        listOf(
            LibraryEntry(playlistId, playlistName, "Myspoti", "", isPlaylist = true, uri = "spotify:playlist:$playlistId"),
            LibraryEntry("album1", "Currents", "Tame Impala", "", isPlaylist = false, uri = "spotify:album:album1"),
            LibraryEntry("album2", "AM", "Arctic Monkeys", "", isPlaylist = false, uri = "spotify:album:album2"),
            LibraryEntry("pl2", "Late Night", "Myspoti", "", isPlaylist = true, uri = "spotify:playlist:pl2"),
        ),
    )
}
