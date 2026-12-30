/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel

/** A cached header alone says nothing about the queue underneath it. In particular, comparing
 * sets of track IDs would miss reorders, repeated occurrences and a partial page. */
internal fun warmHomePlaylist(
    uri: String, generation: Long, page: ContextPageModel?, freshRows: List<SongsModel>?,
): ContextPageModel? = page?.takeIf {
    it.type == "playlist" && it.uri == uri && it.complete && it.freshForSync && it.syncSession == generation &&
        !freshRows.isNullOrEmpty() && it.tracks == freshRows
}

/** Choose a starting track from the playable occurrences, never replace the actual queue with
 * this selection. The caller runs the scan and any local download checks on an IO dispatcher. */
internal fun homeStartCandidates(
    page: ContextPageModel, offline: Boolean, downloaded: (String) -> Boolean,
): List<SongsModel> = page.tracks.filter { song ->
    song.playable && song.spotifyTrackId.isNotBlank() && (!offline || downloaded(song.spotifyTrackId))
}
