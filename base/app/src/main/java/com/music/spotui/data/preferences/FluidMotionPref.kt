/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A presentation policy, on unless it was turned off; not a playback, Home layout or navigation preference. */
internal object FluidMotionPref {
    private const val KEY = "fluid_motion"
    private fun store(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var on by mutableStateOf(true)
        private set

    // Absent or malformed settings (including on upgrade/import) get the shipped motion; only a stored "off" turns it off.
    internal fun read(context: Context): Boolean = store(context).all[KEY] != false

    fun init(context: Context) {
        on = read(context)
    }

    fun set(context: Context, enabled: Boolean) {
        store(context).edit().putBoolean(KEY, enabled).apply()
        on = enabled
    }
}
