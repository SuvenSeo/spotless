package com.music.spotui.ui.immersive.motion

import androidx.compose.ui.unit.dp

/** Per-card token keeps two visible copies of the same album from matching one another. */
internal data class AlbumArtworkKey(val albumUri: String, val homeEntry: String, val cardToken: String)

internal data class AlbumArtworkVisit(
    val key: AlbumArtworkKey,
    val coverUrl: String,
    val albumEntry: String,
    /** The corners of the card it left. */
    val corners: CoverCorners = CoverCorners(10.dp),
) {
    fun matches(albumUri: String?, entry: String): Boolean =
        albumUri != null && albumUri == key.albumUri && albumEntry == entry
}

internal fun albumArtworkUri(albumId: String?): String? {
    val id = albumId?.trim()?.removePrefix("spotify:album:") ?: return null
    if (id.isEmpty() || id.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' }) return null
    return "spotify:album:$id"
}
