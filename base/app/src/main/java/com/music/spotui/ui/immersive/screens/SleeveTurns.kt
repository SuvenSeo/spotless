package com.music.spotui.ui.immersive.screens

import kotlinx.coroutines.channels.Channel
import kotlin.math.abs

/** Preserve one latest intent through an intro/turn, never a queue of stale animations. */
internal class SleeveTurns {
    private val pending = Channel<Int>(Channel.CONFLATED)

    fun offer(direction: Int) {
        if (direction != 0) pending.trySend(direction)
    }

    suspend fun nextAfter(ready: suspend () -> Unit): Int {
        val first = pending.receive()
        ready()
        return pending.tryReceive().getOrNull() ?: first
    }
}

internal fun sleeveSwipe(distance: Float, velocity: Float, limit: Float): Int {
    if (limit <= 0f) return 0
    val deliberate = abs(distance) >= limit * .56f ||
        (abs(distance) >= limit * .22f && abs(velocity) > limit * 9f && distance * velocity > 0f)
    return if (!deliberate) 0 else if (distance < 0f) 1 else -1
}
