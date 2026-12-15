/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class HapticMode(val key: String) {
    OFF("off"), SUBTLE("subtle"), CRISP("crisp"),
}

internal object HapticModePref {
    const val KEY = "haptic_mode"
    private fun store(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var mode by mutableStateOf(HapticMode.SUBTLE)
        private set

    internal fun read(context: Context): HapticMode {
        val values = store(context).all
        // Leave an explicit previous off choice off; absent or malformed values use Subtle.
        return HapticMode.entries.firstOrNull { it.key == values[KEY] } ?: when {
            values[KEY] == false || values["haptics"] == false -> HapticMode.OFF
            else -> HapticMode.SUBTLE
        }
    }

    fun init(context: Context) {
        mode = read(context)
    }

    fun set(context: Context, choice: HapticMode) {
        store(context).edit().putString(KEY, choice.key).apply()
        mode = choice
    }
}
