/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import kotlin.math.abs

/** Where the player can come to rest: the whole screen, half of it over the queue, or the mini player. */
internal enum class PlayerStop { FULL, HALF, MINI }

/** How far down the screen the half stop's top edge rests. */
private const val HALF_TOP_SHARE = 0.42f

/** A release faster than this (the way between open and mini, a second) skips the half stop. */
private const val STOP_FLICK = 0.9f

/** A pull this short (a share of the way) is a slip of the finger: the player stays where it was. */
private const val STOP_SLIP = 0.035f

/** How far ahead a slow release is read, as for the other pulls of the player. */
private const val STOP_AHEAD = 0.14f

/** The half stop's top edge (px), or 0 when there is no room for one above the mini player at [rest]. */
internal fun playerHalfTop(height: Float, rest: Float): Float {
    if (!height.isFinite() || !rest.isFinite() || height <= 0f) return 0f
    val top = height * HALF_TOP_SHARE
    return if (rest >= top * 1.35f) top else 0f
}

/**
 * Where a pull lets go: [top] is the player's top edge (px down), [rest] its place as the mini
 * player and [half] its half stop. A flick goes all the way in its direction, a slow release goes
 * to the stop it is nearest to, and a slip stays at [from].
 */
internal fun playerStopFor(from: PlayerStop, top: Float, velocity: Float, rest: Float, half: Float): PlayerStop {
    if (!top.isFinite() || !velocity.isFinite() || !rest.isFinite() || !half.isFinite() || half <= 0f || rest <= half) return from
    val place = (top / rest).coerceIn(0f, 1f)
    val middle = half / rest
    val home = when (from) {
        PlayerStop.FULL -> 0f
        PlayerStop.HALF -> middle
        PlayerStop.MINI -> 1f
    }
    if (abs(place - home) < STOP_SLIP) return from
    val speed = (velocity / rest).coerceIn(-3f, 3f)
    if (speed <= -STOP_FLICK) return PlayerStop.FULL
    if (speed >= STOP_FLICK) return PlayerStop.MINI
    val goal = place + speed * STOP_AHEAD
    return when {
        goal < middle * 0.55f -> PlayerStop.FULL
        goal > middle + (1f - middle) * 0.45f -> PlayerStop.MINI
        else -> PlayerStop.HALF
    }
}

/**
 * How much of the half stop's card is seen with the player [open] (0 the mini, 1 the whole screen)
 * and the stop itself at [stop]: all of it there, none at either end.
 */
internal fun halfCardShare(open: Float, stop: Float): Float =
    if (!hasHalfStop(stop)) 0f
    else halfFrameShare(open, stop) * (1f - playerBlend(open, stop + (1f - stop) * 0.10f, stop + (1f - stop) * 0.70f))

/** How far the player's edge has opened from the capsule's shape to the card's; it stays open on the way up. */
internal fun halfFrameShare(open: Float, stop: Float): Float =
    if (!hasHalfStop(stop)) 0f else playerBlend(open, 0.08f, stop * 0.85f)

/** How dark the page above the card is: with the card, and gone when the player covers the page. */
internal fun halfScrimShare(open: Float, stop: Float): Float =
    if (!hasHalfStop(stop)) 0f else halfFrameShare(open, stop) * (1f - playerBlend(open, stop, 1f))

private fun hasHalfStop(stop: Float): Boolean = stop.isFinite() && stop > 0.12f && stop < 0.95f
