/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import androidx.media3.common.Player

/**
 * A queue advance is not a request to replace the song the user tapped. Keep occurrence
 * identity (not URI) across Media3's synchronous SEEK callback for Next and our own skips.
 * Used on Main. A successful start or an explicit transport action ends the chain.
 */
internal class FlacQueueSkip<T : Any> {
    private var expected: T? = null
    private var queued: T? = null
    private var stopped: T? = null
    private var skips = 0

    fun reset() {
        expected = null
        queued = null
        stopped = null
        skips = 0
    }

    /** Only an error pause, never a user's pause, permits Next to restart the player. */
    fun stoppedOn(item: T) {
        reset()
        stopped = item
    }

    fun resumeOnNext(item: T?): Boolean = item != null && item === stopped

    fun expectNext(item: T) {
        queued = null
        stopped = null
        expected = item
    }

    fun transition(item: T?, reason: Int, enabled: Boolean) {
        val advance = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
            (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && item === expected)
        if (!enabled || item == null || !advance) return reset()
        expected = null
        stopped = null
        queued = item
    }

    /** Once per occurrence, after normal recovery has finished. Never override repeat-song. */
    fun claim(item: T, next: T?, repeat: Int, playing: Boolean): Boolean {
        if (item !== queued || !playing || next == null || next === item ||
            repeat == LocalRepeat.ONE || repeat == LocalRepeat.ONCE || skips >= StreamErrors.MAX_SKIPS) return false
        skips++
        expectNext(next)
        return true
    }
}
