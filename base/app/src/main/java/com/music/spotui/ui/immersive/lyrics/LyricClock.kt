/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.lyrics

/**
 * Monotonic, steered frame-loop clock for synced lyrics (adapted in concept from
 * TeamBitChord/BitChord's LyricClock, GPL-3.0).
 *
 * Eliminates backward micro-wobble from jittery player position callbacks by:
 * 1. Stamping every observation with monotonic nanoseconds so stalled frames never skew timing.
 * 2. Rejecting isolated outliers until two consecutive readings agree or >2 readings disagree.
 * 3. Learning the effective playback rate across a sliding window (handles 1.25x speed and AutoMix ramps).
 * 4. Slewing gently (+25% / -50%) toward small corrections, smoothstep-gliding over 260 ms for <=2 s seeks,
 *    and snapping immediately only on explicit discontinuity (large seek, track change, offset change).
 */
class LyricClock(
    private val slewMaxUp: Double = 1.25,
    private val slewMaxDown: Double = 0.50,
    private val slewTauSec: Double = 0.60,
    private val glideMs: Long = 260L,
    private val glideThresholdMs: Double = 2_000.0,
    private val outlierMs: Double = 320.0,
) {
    private var playing = false
    private var clockMs = 0.0
    private var lastFrameNs = 0L
    private var hasFrame = false
    private var learnedRate = 1.0

    // Latest raw player reading
    private var targetMs = 0.0
    private var targetAtNs = 0L
    private var hasSample = false

    // Sliding rate anchor
    private var anchorMs = 0.0
    private var anchorNs = 0L
    private var hasAnchor = false

    // Outlier guard
    private var pendingOutlierMs: Double? = null
    private var rejectedCount = 0

    // Smoothstep seek glide
    private var glideActive = false
    private var glideFromMs = 0.0
    private var glideStartNs = 0L
    private var glideTargetMs = 0.0

    fun reset(positionMs: Long, isPlaying: Boolean, nowNs: Long, rate: Double = 1.0) {
        val pos = positionMs.coerceAtLeast(0L).toDouble()
        clockMs = pos
        targetMs = pos
        targetAtNs = nowNs
        lastFrameNs = nowNs
        hasFrame = true
        playing = isPlaying
        learnedRate = rate.coerceIn(0.25, 4.0)
        hasSample = true
        anchorMs = pos
        anchorNs = nowNs
        hasAnchor = true
        pendingOutlierMs = null
        rejectedCount = 0
        glideActive = false
    }

    fun observe(positionMs: Long, isPlaying: Boolean, nowNs: Long, discontinuity: Boolean = false) {
        val pos = positionMs.coerceAtLeast(0L).toDouble()
        if (!hasSample || discontinuity) {
            reset(positionMs, isPlaying, nowNs, learnedRate)
            return
        }
        val expected = projectedTarget(nowNs)
        val error = pos - expected
        if (playing && isPlaying && kotlin.math.abs(error) > outlierMs && kotlin.math.abs(error) <= glideThresholdMs) {
            val prev = pendingOutlierMs
            val agrees = prev != null && kotlin.math.abs(pos - prev) <= outlierMs * 0.6
            if (!agrees && rejectedCount < 2) {
                pendingOutlierMs = pos
                rejectedCount++
                return
            }
        }
        pendingOutlierMs = null
        rejectedCount = 0

        if (kotlin.math.abs(error) > glideThresholdMs) {
            // Large jump: snap immediately so lyrics never lag across a big seek.
            reset(positionMs, isPlaying, nowNs, learnedRate)
            return
        }
        if (kotlin.math.abs(error) > 220.0 && isPlaying) {
            glideActive = true
            glideFromMs = clockMs
            glideStartNs = nowNs
            glideTargetMs = pos
        }
        if (playing && isPlaying && hasAnchor) {
            val dtSec = (nowNs - anchorNs) / 1e9
            if (dtSec >= 0.9) {
                val measured = ((pos - anchorMs) / 1000.0) / dtSec
                if (measured in 0.25..4.0) {
                    learnedRate = learnedRate * 0.65 + measured * 0.35
                }
                if (dtSec >= 4.0) {
                    anchorMs = pos
                    anchorNs = nowNs
                }
            }
        } else {
            anchorMs = pos
            anchorNs = nowNs
            hasAnchor = true
        }
        targetMs = pos
        targetAtNs = nowNs
        playing = isPlaying
    }

    fun step(nowNs: Long): Long {
        if (!hasSample) return 0L
        if (!hasFrame || nowNs < lastFrameNs) {
            lastFrameNs = nowNs
            hasFrame = true
            return clockMs.toLong()
        }
        val dtSec = ((nowNs - lastFrameNs) / 1e9).coerceIn(0.0, 0.25)
        lastFrameNs = nowNs
        if (!playing) {
            clockMs = targetMs
            glideActive = false
            return clockMs.toLong().coerceAtLeast(0L)
        }
        val desired = projectedTarget(nowNs)
        if (glideActive) {
            val elapsedMs = (nowNs - glideStartNs) / 1e6
            val t = (elapsedMs / glideMs).coerceIn(0.0, 1.0)
            val smooth = t * t * (3.0 - 2.0 * t)
            val projectedEnd = glideTargetMs + ((nowNs - targetAtNs) / 1e6) * learnedRate
            clockMs = glideFromMs + (projectedEnd - glideFromMs) * smooth
            if (t >= 1.0) glideActive = false
            return clockMs.toLong().coerceAtLeast(0L)
        }
        val errorSec = (desired - clockMs) / 1000.0
        val minRate = learnedRate * slewMaxDown
        val maxRate = learnedRate * slewMaxUp
        val rate = (learnedRate + errorSec / slewTauSec).coerceIn(minRate, maxRate)
        // Never drift backward while actively playing forward unless correcting via an explicit seek/glide.
        val next = clockMs + rate * dtSec * 1000.0
        clockMs = if (next >= clockMs) next else clockMs
        return clockMs.toLong().coerceAtLeast(0L)
    }

    fun currentRate(): Double = learnedRate

    private fun projectedTarget(nowNs: Long): Double {
        if (!playing || !hasSample || nowNs <= targetAtNs) return targetMs
        return targetMs + ((nowNs - targetAtNs) / 1e6) * learnedRate
    }
}
