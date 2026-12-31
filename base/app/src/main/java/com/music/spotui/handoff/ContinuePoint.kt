/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.handoff

import com.music.spotui.taste.TasteCode

/**
 * Where to go on from on another device: a Spotify song or episode, the list it plays in and how far
 * in. [title] and [artist] are only words to show. It arrives with an intent any app could send, so
 * [of] takes only well-formed ids and a sane position.
 */
data class ContinuePoint(val uri: String, val contextUri: String, val positionMs: Long, val title: String, val artist: String) {
    /** The page a browser opens instead when the app is not on the other device. */
    val link: String get() = uri.split(':').let { "https://open.spotify.com/${it[1]}/${it[2]}" }

    /** The key the player starts it by. */
    val playKey: String get() = if (uri.startsWith(EPISODE)) "episode:" + uri.removePrefix(EPISODE) else uri

    companion object {
        private const val EPISODE = "spotify:episode:"
        private const val LONGEST_MS = 24 * 60 * 60_000L
        private val item = Regex("spotify:(track|episode):[A-Za-z0-9]{22}")
        private val list = Regex("spotify:(album|playlist|artist|show):[A-Za-z0-9]{22}")

        fun of(uri: String?, contextUri: String?, positionMs: Long, title: String?, artist: String?): ContinuePoint? {
            if (uri == null || !item.matches(uri)) return null
            return ContinuePoint(
                uri = uri,
                contextUri = contextUri?.takeIf { list.matches(it) }.orEmpty(),
                positionMs = positionMs.takeIf { it in 0..LONGEST_MS } ?: 0L,
                title = TasteCode.clean(title.orEmpty().take(200)),
                artist = TasteCode.clean(artist.orEmpty().take(200)),
            )
        }
    }
}
