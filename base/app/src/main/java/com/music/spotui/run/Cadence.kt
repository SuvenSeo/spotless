/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.run

import kotlin.math.abs
import kotlin.math.roundToInt

/** The middle value of a list that is not empty: one stray beat or step does not move it. */
private fun List<Long>.median(): Double {
    val s = sorted()
    return if (s.size % 2 == 1) s[s.size / 2].toDouble() else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
}

/**
 * Steps per minute from the times of single steps, over the last ten seconds. Null until there are
 * enough steps to tell, and again soon after they stop. Times are milliseconds on one clock.
 */
class CadenceTracker {
    private val steps = ArrayDeque<Long>()
    var lastStepMs: Long? = null
        private set

    fun step(atMs: Long) {
        // The sensor may hand over a few steps late and at once: one out of order is dropped.
        if (lastStepMs?.let { atMs <= it } == true) return
        lastStepMs = atMs
        steps.addLast(atMs)
        while (steps.size > MAX_STEPS) steps.removeFirst()
    }

    fun cadence(nowMs: Long): Int? {
        while (steps.isNotEmpty() && nowMs - steps.first() > WINDOW_MS) steps.removeFirst()
        if (steps.size < MIN_STEPS || nowMs - steps.last() > STOPPED_MS) return null
        val gap = steps.toList().zipWithNext { a, b -> b - a }.median()
        return (60_000.0 / gap).roundToInt().takeIf { it in SLOWEST..FASTEST }
    }

    private companion object {
        const val WINDOW_MS = 10_000L
        const val STOPPED_MS = 3_500L
        const val MIN_STEPS = 8
        const val MAX_STEPS = 64
        const val SLOWEST = 60
        const val FASTEST = 230
    }
}

/** A song's tempo from taps on its beat. A pause starts the count again. */
class TapTempo {
    private val taps = ArrayDeque<Long>()
    val count: Int get() = taps.size

    fun tap(atMs: Long) {
        if (taps.isNotEmpty() && atMs - taps.last() > PAUSE_MS) taps.clear()
        taps.addLast(atMs)
        while (taps.size > KEPT) taps.removeFirst()
    }

    /** The tempo so far, or null before [ENOUGH] taps or outside what music has. */
    fun bpm(): Int? {
        if (taps.size < ENOUGH) return null
        val gap = taps.toList().zipWithNext { a, b -> b - a }.average()
        return (60_000.0 / gap).roundToInt().takeIf { it in Tempo.RANGE }
    }

    fun clear() = taps.clear()

    companion object {
        const val ENOUGH = 8
        private const val KEPT = 24
        private const val PAUSE_MS = 2_500L
    }
}

object Tempo {
    /** Beats per minute a tag or a tap may claim. */
    val RANGE = 40..240
}

/** A song whose tempo is known: from a tag in the person's own file, or tapped in by them. */
data class RunSong(val key: String, val title: String, val artist: String, val bpm: Double, val tapped: Boolean)

/** Chooses the next song for a pace. */
object RunPicker {
    /** Fewer songs than this repeat within a short run, and the page says so. */
    const val ENOUGH_SONGS = 12
    /** How far a song's beat may be from the steps: five beats in a hundred still falls underfoot. */
    private const val TOLERANCE = 0.05

    /** The song's beat as steps feel it: every beat, every half beat, or every other one. */
    fun feltTempo(bpm: Double, cadence: Int): Double = listOf(bpm, bpm * 2, bpm / 2).minBy { abs(it - cadence) }

    /**
     * The song whose beat is closest to [cadence], within the tolerance, or null when none is.
     * [played] holds the keys already played, oldest first: a song not in it comes first, then the one
     * heard longest ago; the last one never plays twice in a row.
     */
    fun pick(cadence: Int, songs: List<RunSong>, played: List<String>): RunSong? {
        fun off(song: RunSong) = abs(feltTempo(song.bpm, cadence) - cadence) / cadence
        return songs.filter { off(it) <= TOLERANCE && it.key != played.lastOrNull() }
            .minWithOrNull(compareBy<RunSong> { played.lastIndexOf(it.key) }.thenBy { off(it) })
    }
}
