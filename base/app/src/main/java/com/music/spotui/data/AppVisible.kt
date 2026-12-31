/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether the app is on screen (between the activity's onStart and onStop). Compose state, so
 * work that is only useful while someone is looking — a network search, a prefetch — waits for
 * it instead of polling or running behind a dark screen.
 */
object AppVisible {
    var value by mutableStateOf(false)
        private set

    fun set(on: Boolean) {
        if (on != value) value = on
    }

    /** The last touch or key press in the app (elapsedRealtime): something that can wait, waits for a still moment. */
    @Volatile var lastTouchAt = 0L
}
