/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

/**
 * Main-thread only. Consent to a backup, not a source override: every new occurrence is
 * still looked up normally. Never written to settings, queue snapshots or account data.
 */
internal class LosslessFallbackSession {
    var granted = false
        private set
    var revision = 0L
        private set

    fun grant() { granted = true; revision++ }
    fun clear() { granted = false; revision++ }

    fun allows(preferFlac: Boolean, flacOnly: Boolean, canPlayHere: Boolean): Boolean =
        granted && preferFlac && !flacOnly && canPlayHere

    companion object {
        // One foreground lookup window after opting in. A hung provider must not hold up
        // the next item for the full patient FLAC-only timeout (or a second retry).
        const val START_BUDGET_MS = 12_000L
    }
}
