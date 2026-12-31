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

    fun set(context: Context, enabled: Boolean) {
        store(context).edit().putBoolean(KEY, enabled).apply()
        on = enabled
    }
}
