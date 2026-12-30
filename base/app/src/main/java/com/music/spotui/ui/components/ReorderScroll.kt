/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.first

/** No frame loop when resting inside the list or against a hard stop. All inputs are snapshot state. */
internal suspend fun scrollWhileHeld(
    active: () -> Boolean, speed: () -> Float, scroll: suspend (Float) -> Unit,
) {
    while (active()) {
        snapshotFlow { if (active()) speed() else null }.first { it == null || it != 0f } ?: return
        var last = withFrameNanos { it }
        while (active()) {
            val now = withFrameNanos { it }
            if (!active()) return
            val rate = speed()
            if (rate == 0f) break
            val step = reorderStep(rate, now - last)
            last = now
            if (step != 0f) scroll(step)
        }
    }
}
