/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A presentation overlay, not a new Look or a migration of the Home and player settings. */
internal object StudioLayoutPref {
    const val KEY = "spotless_studio_layout"
    private fun store(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var requested by mutableStateOf(false)
        private set

    fun init(context: Context) {
        requested = try {
            store(context).getBoolean(KEY, false)
        } catch (_: ClassCastException) {
            false
        }
    }

    fun set(context: Context, enabled: Boolean) {
        store(context).edit().putBoolean(KEY, enabled).apply()
        requested = enabled
    }
}
