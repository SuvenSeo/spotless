/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import app.myspoti.api.ItemKind
import app.myspoti.api.NowPlaying
import app.myspoti.api.PlayerState
import app.myspoti.api.Repeat

/** A missing engine item or a paused clock alone is never proof that a recording finished. */
internal object FallbackQueueEnd {
    fun completed(sample: PlayerState, fromUri: String, durationMs: Long, clockMs: Long, played: NowPlaying? = null): Boolean {
        if (!sample.isPaused || sample.isBuffering || sample.repeat == Repeat.TRACK || sample.next != null) return false
        val ended = sample.item ?: sample.previous ?: return false
        if (ended.kind != ItemKind.TRACK || ended.uri != fromUri || ended.durationMs != durationMs) return false
        if (played != null && (played.uri != fromUri || (!played.uid.isNullOrBlank() && ended.uid != played.uid))) return false
        // Do not advance from a wall timer, a stale previous recording, a near-end Pause, or a seek.
        return durationMs > 0 && sample.positionMs == durationMs &&
            clockMs in (durationMs - 1_000L).coerceAtLeast(0L)..durationMs
    }
}
