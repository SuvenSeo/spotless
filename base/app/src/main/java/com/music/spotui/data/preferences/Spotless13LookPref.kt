/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** An Immersive presentation override, never a migration of the user's saved display choices. */
internal object Spotless13LookPref {
    private const val KEY = "spotless_13_look"
    private fun store(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var on by mutableStateOf(false)
        private set

    internal fun read(context: Context): Boolean = store(context).all[KEY] == true

    fun init(context: Context) {
        on = read(context)
    }

    fun set(context: Context, enabled: Boolean) {
        store(context).edit().putBoolean(KEY, enabled).apply()
        on = enabled
    }

    fun homeLayout(saved: HomeLayout): HomeLayout = if (on) HomeLayout.PREVIOUS else saved
}
