/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Only the optional Spotless artwork laid over the first Immersive Home. */
internal object LaunchAnimationPref {
    const val KEY = "spotless_launch_animation"
    private fun store(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var on by mutableStateOf(true)
        private set

    fun init(context: Context) {
        // No migration required. Missing or malformed values preserve the existing intro.
        on = store(context).all[KEY] as? Boolean ?: true
    }

    private const val PLAYED_KEY = "spotless_launch_animation_version"

    /** The version the artwork last played for: 0 before the first time. */
    fun playedFor(context: Context): Int = store(context).all[PLAYED_KEY] as? Int ?: 0

    fun setPlayedFor(context: Context, version: Int) = store(context).edit().putInt(PLAYED_KEY, version).apply()

    fun set(context: Context, enabled: Boolean) {
        store(context).edit().putBoolean(KEY, enabled).apply()
        on = enabled
    }
}
