/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.di.Graph

/** An opt-in presentation policy, not a playback, Home layout or navigation preference. */
internal object FluidMotionPref {
    private const val KEY = "fluid_motion"
    private fun store(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var on by mutableStateOf(read(Graph.app))
        private set

    // Absent or malformed settings (including on upgrade/import) leave the shipped experience alone.
    internal fun read(context: Context): Boolean = store(context).all[KEY] == true

    fun set(context: Context, enabled: Boolean) {
        store(context).edit().putBoolean(KEY, enabled).apply()
        on = enabled
    }
}
