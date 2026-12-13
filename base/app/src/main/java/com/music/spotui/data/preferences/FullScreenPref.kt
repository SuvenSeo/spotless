/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.di.Graph

/** A device display choice; new installs and upgrades both start with the status bar hidden. */
internal object FullScreenPref {
    private const val KEY = "full_screen"
    private fun prefs(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var on by mutableStateOf(read(Graph.app))
        private set

    // A malformed entry in an imported settings backup must not prevent the app from opening.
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
