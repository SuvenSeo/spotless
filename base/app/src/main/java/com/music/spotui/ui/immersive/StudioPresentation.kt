/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import com.music.spotui.data.preferences.LookPref
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.windowSize

/** Whether the phone can show Studio's Home on this window. The setting remains searchable. */
@Composable
internal fun studioHomeActive(): Boolean {
    if (!StudioLayout.current.selected) return false
    val size = windowSize()
    return StudioLayout.current.route(LookPref.look, size.widthDp, size.heightDp, musicTrack = false).home
}

/** Mini and expanded players intentionally share this exact policy, including offline songs. */
@Composable
internal fun studioMusicPlayerActive(): Boolean {
    if (!studioHomeActive()) return false
    return remember {
        derivedStateOf {
            val uri = SongPlayer.nowPlaying.value.uri
            val local = LocalPlayer.active.value
            val item = if (local) LocalPlayer.current() else null
            studioMusicTrack(uri, SongPlayer.adPlaying, local, item?.let { !it.speech && !it.isRadio } == true)
        }
    }.value
}
