/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

/** A paused playback choice, independent of any Activity, appearance or feedback timeout. */
internal class PlaybackDecision(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }) {
    enum class Action { RETRY, SPOTIFY, NEXT, STAY_PAUSED }

    class Choice(
        val message: String,
        val isCurrent: () -> Boolean,
        private val retry: () -> Unit,
        private val next: (() -> Unit)?,
        private val mayUseSpotify: () -> Boolean = { false },
        private val useSpotify: (() -> Unit)? = null,
        private val automaticReady: () -> Boolean = { false },
        private val useSpotifyAutomatically: (() -> Unit)? = null,
        private val stayPaused: (() -> Unit)? = null,
        val automaticStateChanged: () -> Unit = {},
    ) {
        val allowsSpotify: Boolean get() = useSpotify != null && mayUseSpotify()
        val hasNext: Boolean get() = next != null

        fun canStartAutomatically(): Boolean = useSpotifyAutomatically != null && allowsSpotify && automaticReady()

        fun automaticAction(): (() -> Unit)? =
            useSpotifyAutomatically?.takeIf { isCurrent() && canStartAutomatically() }

        fun tryAction(action: Action): (() -> Unit)? = if (!isCurrent()) null else when (action) {
            Action.RETRY -> retry
            Action.NEXT -> next
            Action.SPOTIFY -> useSpotify?.takeIf { mayUseSpotify() }
            Action.STAY_PAUSED -> stayPaused
        }
    }

    var current: Choice? = null
        private set

    private var automaticDeadline: Long? = null

    fun offer(choice: Choice) {
        if (current === choice) return // An Activity recreation cannot restart a countdown.
        current = choice
        automaticDeadline = if (choice.isCurrent() && choice.canStartAutomatically()) nowMs() + AUTO_BACKUP_MS else null
    }

    fun clear() {
        current = null
        automaticDeadline = null
    }

    fun remainingAutomaticMs(): Long? = automaticDeadline?.let { (it - nowMs()).coerceAtLeast(0L) }

    /** Invoked by the playback process, not by the Activity. Eligibility is checked while
     * waiting and at dispatch. A lost connection/route retires auto-start, not the manual choices. */
    fun tick(choice: Choice): (() -> Unit)? {
        if (current !== choice || automaticDeadline == null) return null
        if (!choice.isCurrent()) { clear(); return null }
        val command = choice.automaticAction()
        if (command == null) {
            automaticDeadline = null
            return null
        }
        if (checkNotNull(remainingAutomaticMs()) > 0L) return null
        clear() // A simultaneous manual tap and timer yield at most one command.
        return command
    }

    /** Ownership is the exact choice, even if successive queue entries share a recording id. */
    fun take(choice: Choice, action: Action): (() -> Unit)? {
        if (current !== choice) return null
        if (!choice.isCurrent()) { clear(); return null }
        val command = choice.tryAction(action) ?: return null
        clear() // Consume before any command runs (click burst, recomposition, re-entry).
        return command
    }
    companion object { const val AUTO_BACKUP_MS = 10_000L }
}
