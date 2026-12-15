/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive

import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.StudioLayoutPref

/** The mini and expanded player must always agree. Leave every other surface to the existing look. */
internal enum class StudioRoute(val home: Boolean, val musicPlayer: Boolean) {
    EXISTING(false, false),
    HOME_ONLY(true, false),
    HOME_AND_MUSIC_PLAYER(true, true),
}

/**
 * One gate for Display, search and all three renderers. Never let a restored opt-in expose
 * half an experiment. Existing means the exact old resolver (including Spotless 13), not
 * a forced layout. A podcast, ad, radio stream or empty session keeps its own player.
 */
internal class StudioLayout(homeReady: Boolean, miniReady: Boolean, playerReady: Boolean) {
    val available = homeReady && miniReady && playerReady
    val selected get() = available && StudioLayoutPref.requested

    fun route(look: Look, widthDp: Int, heightDp: Int, musicTrack: Boolean): StudioRoute = when {
        !selected || look != Look.IMMERSIVE -> StudioRoute.EXISTING
        widthDp !in 320..599 || heightDp < 480 || heightDp <= widthDp -> StudioRoute.EXISTING
        !musicTrack -> StudioRoute.HOME_ONLY
        else -> StudioRoute.HOME_AND_MUSIC_PLAYER
    }

    companion object {
        // Both Home and the two music-player surfaces must be wired before exposing the switch.
        val current = StudioLayout(homeReady = true, miniReady = true, playerReady = true)
    }
}

internal fun studioMusicTrack(uri: String, ad: Boolean, local: Boolean, localMusic: Boolean): Boolean {
    if (ad || uri.isBlank() || uri.startsWith("spotify:episode:")) return false
    if (local) return localMusic
    return uri.startsWith("spotify:track:") && uri.length > "spotify:track:".length
}
