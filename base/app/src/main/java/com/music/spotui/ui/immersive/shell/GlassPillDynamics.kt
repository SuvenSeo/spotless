/* SPDX-License-Identifier: GPL-3.0-only
 * Adapted from the BitChord port of liquid_glass_easy by Ahmed Gamil (MIT).
 * See GlassSelectionPill.kt for the original attribution. */
package com.music.spotui.ui.immersive.shell

import kotlin.math.abs

/** One scratch register per pill, reused across its four springs. Results are read
 * immediately on the UI thread; ordinary frames keep the original 240 Hz tuning. */
internal class PillSpringStep {
    var position = 0.0
        private set
    var velocity = 0.0
        private set

    fun advance(
        x: Double, vel: Double, target: Double, dt: Double, stiffness: Double, damping: Double,
    ): PillSpringStep {
        if (dt > MAX_GAP_SECONDS) {
            position = target
            velocity = 0.0
            return this
        }
        var time = dt
        var px = x
        var pv = vel
        while (time > 0.0) {
            val step = minOf(time, 1.0 / 240.0)
            pv += (-stiffness * (px - target) - damping * pv) * step
            px += pv * step
            time -= step
        }
        position = px
        velocity = pv
        return this
    }

    fun lift(
        x: Double, vel: Double, target: Double, dt: Double, stiffness: Double, damping: Double,
    ): PillSpringStep {
        advance(x, vel, target, dt, stiffness, damping)
        if (abs(position - target) < .0008 && abs(velocity) < .01) {
            position = target
            velocity = 0.0
        }
        return this
    }

    companion object {
        const val MAX_GAP_SECONDS = .25
    }
}

/** Keep a bounded 300ms history even above 240Hz. Compute adjacent velocities in
 * one pass, without a list of boxed value/time pairs or a scratch list per frame. */
internal class PillSquashModel {
    private val positions = DoubleArray(CAPACITY)
    private val times = DoubleArray(CAPACITY)
    private var first = 0
    private var count = 0
    var isTracking = false
        private set
    private var value = 0.0

    fun start() {
        stop()
        isTracking = true
    }

    fun stop() {
        isTracking = false
        first = 0
        count = 0
        value = 0.0
    }

    fun track(x: Double, now: Double, dt: Double): Double {
        if (!isTracking) return value
        while (count > 0 && (count == CAPACITY || times[first] < now - .3)) {
            first = (first + 1) % CAPACITY
            count--
        }
        val next = (first + count) % CAPACITY
        positions[next] = x
        times[next] = now
        count++
        val raw = (averageAcceleration() * .00007).coerceIn(-.12, .12)
        value += (raw - value) * (dt / .18).coerceIn(0.0, 1.0)
        return value
    }

    private fun averageAcceleration(): Double {
        if (count < 3) return 0.0
        var total = 0.0
        var samples = 0
        var previousVelocity = 0.0
        var previousTime = 0.0
        var hasPrevious = false
        for (i in 1 until count) {
            val a = (first + i - 1) % CAPACITY
            val b = (first + i) % CAPACITY
            val delta = times[b] - times[a]
            if (delta <= 0.0) continue
            val velocity = (positions[b] - positions[a]) / delta
            val time = (times[b] + times[a]) / 2.0
            if (hasPrevious && time > previousTime) {
                total += (velocity - previousVelocity) / (time - previousTime)
                samples++
            }
            previousVelocity = velocity
            previousTime = time
            hasPrevious = true
        }
        return if (samples == 0) 0.0 else total / samples
    }

    private companion object { const val CAPACITY = 128 }
}
