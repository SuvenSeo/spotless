/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.di.Graph

/** Independent of Home layout and top-bar style; new installs and upgrades start enabled. */
internal object HideHomeBarPref {
    private const val KEY = "hide_home_bar_on_scroll"
    private fun prefs(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var on by mutableStateOf(read(Graph.app))
        private set

    internal fun read(context: Context): Boolean = try {
        prefs(context).getBoolean(KEY, true)
    } catch (_: ClassCastException) {
        true
    }

    fun set(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY, enabled).apply()
        on = enabled
    }
}
