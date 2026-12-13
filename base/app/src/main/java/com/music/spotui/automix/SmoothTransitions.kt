/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.automix

/**
 * The single-switch policy. Analysis can move the point in A where the volume fade starts,
 * never the starting position, pitch, tempo, bass or treble of B. Without a safe overlap the
 * existing player simply keeps its queue. Times here are milliseconds of unmodified audio.
 */
internal object SmoothTransitions {
    const val PLAIN_MS = 1_200L
    const val MAX_MS = 2_400L
    const val PREPARE_MS = 8_000L
    const val MIN_MS = 650L
    const val MIN_TRACK_MS = 10_000L
    const val RESERVE_MS = 500L

    /**
     * Media3 assigns a player its audio session asynchronously. If the sink has already accepted
     * PCM, setting a different session flushes the buffered intro even though position is still
     * zero. Prepare only after the first valid session, and abandon a changed one before play.
     * This is per speculative deck: the normal player and its queue never wait on this signal.
     */
    class WarmupSession {
        enum class Action { WAIT, PREPARE, DISCARD }
        private var preparedFor = 0

        fun observe(id: Int): Action = when {
            preparedFor > 0 && id != preparedFor -> Action.DISCARD
            id <= 0 || preparedFor > 0 -> Action.WAIT
            else -> {
                preparedFor = id
                Action.PREPARE
            }
        }

        fun matches(id: Int) = preparedFor > 0 && id == preparedFor
    }

    /** Both old opt-ins count. A missing/zero length and AutoMix off remain off. */
    fun enabled(autoMix: Boolean, seconds: Int) = autoMix || seconds > 0

    /** Only silence measurements from the same duration are safe to use to time a transition. */
    fun silenceMs(durationMs: Long, analysedSeconds: Double?, silenceSeconds: Double?): Long? {
        if (analysedSeconds == null || silenceSeconds == null || !analysedSeconds.isFinite() ||
            !silenceSeconds.isFinite() || silenceSeconds !in 0.0..analysedSeconds ||
            kotlin.math.abs(analysedSeconds * 1000 - durationMs) > 500) return null
        return (silenceSeconds * 1000).toLong()
    }

    /**
     * Preserve continuous joins. Otherwise aim for 0.8 s of audible overlap, including both
     * songs' measured quiet edges in the window. A long silent lead is NOT a cue to seek past it.
     */
    fun overlapMs(tailMs: Long?, headMs: Long?): Long {
        if (tailMs == null || headMs == null) return PLAIN_MS
        if (tailMs <= 300 && headMs <= 300) return 0
        return (800L + tailMs.coerceIn(0, MAX_MS) + headMs.coerceIn(0, MAX_MS)).coerceAtMost(MAX_MS)
    }

    /** Don't turn network delay into a quiet opening. Never play the deck just to test readiness. */
    fun ready(
        remainingMs: Long,
        outgoingBufferedMs: Long,
        incomingBufferedMs: Long,
        incomingPositionMs: Long,
        incomingDurationMs: Long,
        readyAtRest: Boolean,
    ): Boolean =
        readyAtRest && incomingPositionMs == 0L && incomingDurationMs >= MIN_TRACK_MS &&
            remainingMs in MIN_MS..MAX_MS && outgoingBufferedMs >= remainingMs - 50 &&
            incomingBufferedMs >= remainingMs + RESERVE_MS

    fun compatible(rateA: Int, channelsA: Int, rateB: Int, channelsB: Int): Boolean =
        rateA > 0 && rateA == rateB && channelsA in 1..2 && channelsA == channelsB

    fun verifiedCodec(mime: String?, requiresFlac: Boolean): Boolean =
        !mime.isNullOrBlank() && (!requiresFlac || mime.equals("audio/flac", true) || mime.equals("audio/x-flac", true))

    /**
     * An audible first sample, rather than starting muted and hoping the first timer tick arrives
     * in time. Smooth, complementary gains also bound the sum for fully correlated peaks.
     */
    fun incomingGain(progress: Double): Float {
        val t = progress.coerceIn(0.0, 1.0)
        return (0.15 + 0.85 * t * t * (3.0 - 2.0 * t)).toFloat()
    }
}
