/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

/** A paused playback choice, independent of any Activity, appearance or feedback timeout. */
internal class PlaybackDecision {
    enum class Action { RETRY, SPOTIFY, NEXT }

    class Choice(
        val message: String,
        val isCurrent: () -> Boolean,
        private val retry: () -> Unit,
        private val next: (() -> Unit)?,
        private val mayUseSpotify: () -> Boolean = { false },
        private val useSpotify: (() -> Unit)? = null,
    ) {
        val allowsSpotify: Boolean get() = useSpotify != null && mayUseSpotify()
        val hasNext: Boolean get() = next != null

        fun tryAction(action: Action): (() -> Unit)? = if (!isCurrent()) null else when (action) {
            Action.RETRY -> retry
            Action.NEXT -> next
            Action.SPOTIFY -> useSpotify?.takeIf { mayUseSpotify() }
        }
    }

    var current: Choice? = null
        private set

    fun offer(choice: Choice) { current = choice }
    fun clear() { current = null }

    /** Ownership is the exact choice, even if successive queue entries share a recording id. */
    fun take(choice: Choice, action: Action): (() -> Unit)? {
        if (current !== choice) return null
        if (!choice.isCurrent()) { clear(); return null }
        val command = choice.tryAction(action) ?: return null
        clear() // Consume before any command runs (click burst, recomposition, re-entry).
        return command
    }
}
