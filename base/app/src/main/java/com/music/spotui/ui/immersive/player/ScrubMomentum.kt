/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.music.spotui.ui.look.rememberReduceMotion
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/** Slower than this (bar widths a second) a release was aimed: the handle stays under the finger. */
private const val COAST_LEAST = 0.6f

/** However hard the flick, the handle leaves no faster than this. */
private const val COAST_MOST = 3.5f

/** How quickly the coasting handle loses its speed (seconds). */
private const val COAST_FADE = 0.30f

/** The steady drag under that, which brings the handle to a real stop instead of a creep. */
private const val COAST_GRIP = 1f

/** A flick never runs into the next song: it stops this far from the end. */
private const val COAST_END_MARGIN_MS = 3_000L

/** One tick for this much of the bar, and no closer together than [TICK_GAP_MS]. */
private const val TICK_SHARE = 0.02f
private const val TICK_GAP_MS = 50L

/**
 * The way a flicked handle runs on, in fractions of the bar and seconds: it leaves at the finger's
 * own speed, slows down evenly, and stops dead at an end of the bar.
 */
internal class ScrubCoast(private val from: Float, velocity: Float, end: Float) {
    private val speed = if (velocity.isFinite()) abs(velocity).coerceAtMost(COAST_MOST) else 0f
    private val forward = velocity > 0f
    private val room = (if (forward) end - from else from).coerceAtLeast(0f)
    private val free = if (speed < COAST_LEAST) 0f else COAST_FADE * ln(1f + speed / COAST_GRIP)

    /** It runs into the end of the bar rather than out of speed. */
    val hitsEnd: Boolean = free > 0f && room > 0f && way(free) >= room

    /** How long it runs; 0 when it stays where it was let go. */
    val seconds: Float = when {
        free == 0f || room == 0f -> 0f
        !hitsEnd -> free
        else -> {
            var low = 0f
            var high = free
            repeat(20) {
                val middle = (low + high) / 2f
                if (way(middle) < room) low = middle else high = middle
            }
            high
        }
    }

    private fun way(t: Float): Float = (speed + COAST_GRIP) * COAST_FADE * (1f - exp(-t / COAST_FADE)) - COAST_GRIP * t

    fun at(t: Float): Float {
        if (seconds == 0f) return from
        val moved = way(t.coerceIn(0f, seconds)).coerceIn(0f, room)
        return if (forward) from + moved else from - moved
    }
}

/** How far along the bar a flick may run in a song this long. */
internal fun scrubCoastEnd(from: Float, durationMs: Long): Float =
    if (durationMs <= COAST_END_MARGIN_MS) from else maxOf(from, 1f - COAST_END_MARGIN_MS.toFloat() / durationMs)

/** The light ticks of a coasting handle, thinned out while it is fast. */
internal class ScrubTicks(start: Float, private var atMs: Long) {
    private var step = (start / TICK_SHARE).toInt()

    fun crossed(value: Float, nowMs: Long): Boolean {
        val next = (value / TICK_SHARE).toInt()
        if (next == step || nowMs - atMs < TICK_GAP_MS) return false
        step = next
        atMs = nowMs
        return true
    }
}

/** What a seek bar does with the ends of a touch: catches a handle that still runs, and lets one run on. */
@Stable
internal class ScrubFlick(
    /** A finger is down: where the coasting handle was stopped, or null when it was at rest. */
    val grab: () -> Float?,
    /** Let go of at this speed (bar widths a second). */
    val fling: (Float) -> Unit,
)

/**
 * The momentum of [scrub]'s bar. [settle] makes the seek, once, where the handle comes to rest;
 * with "reduce motion" that is always where it was let go. A song change drops a handle still
 * running, and its seek with it.
 */
@Composable
internal fun rememberScrubFlick(scrub: PlayerScrub, durationMs: Long, settle: () -> Unit): ScrubFlick {
    val scope = rememberCoroutineScope()
    val still by rememberUpdatedState(rememberReduceMotion())
    val length by rememberUpdatedState(durationMs)
    val done by rememberUpdatedState(settle)
    DisposableEffect(scrub) { onDispose { scrub.drop() } }
    return remember(scrub, scope) {
        ScrubFlick(
            grab = scrub::catchCoast,
            fling = { speed ->
                val run = ScrubCoast(scrub.value, if (still) 0f else speed, scrubCoastEnd(scrub.value, length))
                if (run.seconds == 0f) done() else scrub.coast(scope, run) { done() }
            },
        )
    }
}
