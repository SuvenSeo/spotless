/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Selects the newer optical treatment, independently of the saved Glass/Frosted/Solid choice. */
internal object AdaptiveLiquidGlassPref {
    const val KEY = "adaptive_liquid_glass"
    private fun store(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var on by mutableStateOf(true)
        private set

    internal fun read(context: Context): Boolean = store(context).all[KEY] != false

    fun init(context: Context) { on = read(context) }

    fun set(context: Context, enabled: Boolean) {
        store(context).edit().putBoolean(KEY, enabled).apply()
        on = enabled
    }
}
