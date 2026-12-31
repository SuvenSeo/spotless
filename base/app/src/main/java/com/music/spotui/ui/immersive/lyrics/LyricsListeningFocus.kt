/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.lyrics

/** An edition-only presentation policy. It neither changes the playhead nor edits the lyric timing. */
internal object LyricsListeningFocus {
    fun applies(edition: Boolean, synced: Boolean, browsing: Boolean): Boolean =
        edition && synced && !browsing

    fun scrollTarget(active: Int, upcoming: Int, reduceMotion: Boolean): Int =
        if (reduceMotion || upcoming < 0) active else upcoming

    /**
     * The line being sung is the brightest from its first word; a line about to be sung stays easier
     * to read than a similarly distant line left behind.
     */
    fun rowAlpha(activeRow: Int, index: Int, selected: Boolean): Float = when {
        selected || activeRow < 0 || activeRow == index -> 1f
        index - activeRow == 1 -> 0.82f
        index - activeRow == 2 -> 0.77f
        index > activeRow -> 0.72f
        else -> 0.62f
    }

    /** The words of a timed line not sung yet: with the line's own [rowAlpha], the line being sung stays the brightest. */
    const val ACTIVE_UNSUNG = 0.78f
    const val WAITING_UNSUNG = 0.80f
}


/** One index per presentation, not one reverse scan per frame. Equal times keep provider order. */
internal class LyricTimeline(private val starts: LongArray) {
    private val ordered = (1 until starts.size).all { starts[it - 1] <= starts[it] }

    fun indexAt(now: Long): Int {
        // Preserve the original line association even for malformed provider data.
        if (!ordered) return starts.indexOfLast { it <= now }
        var low = 0
        var high = starts.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (starts[mid] <= now) low = mid + 1 else high = mid
        }
        return low - 1
    }

    /** Keep line-only text responsive to seeks; wake early for both scroll and audible onset. */
    fun nextSampleMs(index: Int, now: Long, lead: Long): Long {
        if (!ordered) return 0L
        val untilLine = (starts.getOrNull(index + 1) ?: return 60L) - now
        val upcoming = if (lead > 0L) indexAt(now + lead) + 1 else index + 1
        val untilScroll = starts.getOrNull(upcoming)?.let { it - now - lead } ?: untilLine
        return minOf(untilLine, untilScroll).coerceIn(0L, 60L)
    }
}
