/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

private fun shellPrefs(c: Context) = c.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

/**
 * "Keep tabs visible" (Settings > Display, Immersive look): the tab bar stays whole while a page
 * scrolls instead of folding to one pill, so changing section is always one tap. Off by default.
 */
object KeepTabsPref {
    private const val KEY = "immersive_keep_tabs"

    var on by mutableStateOf(shellPrefs(com.music.spotui.di.Graph.app).getBoolean(KEY, false))
        private set

    fun set(c: Context, value: Boolean) {
        on = value
        shellPrefs(c).edit().putBoolean(KEY, value).apply()
    }
}

/** The pane beside the pages on a wide window: open until it is closed there, on the queue or the lyrics, both remembered. */
object SidePanePref {
    private const val KEY = "immersive_side_pane"
    private const val KEY_LYRICS = "immersive_side_pane_lyrics"

    var open by mutableStateOf(shellPrefs(com.music.spotui.di.Graph.app).getBoolean(KEY, true))
        private set

    fun set(c: Context, value: Boolean) {
        open = value
        shellPrefs(c).edit().putBoolean(KEY, value).apply()
    }

    /** The pane shows the synced lyrics rather than the queue. */
    var lyrics by mutableStateOf(shellPrefs(com.music.spotui.di.Graph.app).getBoolean(KEY_LYRICS, false))
        private set

    fun showLyrics(c: Context, value: Boolean) {
        lyrics = value
        shellPrefs(c).edit().putBoolean(KEY_LYRICS, value).apply()
    }
}
