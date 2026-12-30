/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import com.music.spotui.ui.immersive.lyrics.QueueDragMath

/** A single live move, not a copy of the collection for each crossed row. */
private class MovedRows<T>(
    val source: List<T>, val origin: Int, val slot: Int,
) : AbstractList<T>(), RandomAccess {
    override val size: Int get() = source.size
    override fun get(index: Int): T = source[when {
        index == slot -> origin
        origin < slot && index >= origin && index < slot -> index + 1
        origin > slot && index > slot && index <= origin -> index - 1
        else -> index
    }]
}

/** Continue the same drag in constant space, including a return to its original slot. */
internal fun <T> movePreview(rows: List<T>, from: Int, to: Int): List<T> {
    if (from == to || from !in rows.indices || to !in rows.indices) return rows
    if (rows is MovedRows<T> && rows.slot == from) {
        return if (rows.origin == to) rows.source else MovedRows(rows.source, rows.origin, to)
    }
    return MovedRows(rows, from, to)
}

/** Both edges use the queue's quadratic ramp and a cap of 360 dp/s, regardless of screen Hz. */
internal fun reorderSpeed(
    density: Float, top: Float, size: Int, start: Int, end: Int,
    canGoBack: Boolean, canGoForward: Boolean,
): Float {
    val speed = QueueDragMath.edgeSpeed(
        top, top + size, start.toFloat(), end.toFloat(), 72f * density, 360f * density,
    )
    return if ((speed > 0 && canGoForward) || (speed < 0 && canGoBack)) speed else 0f
}

/** Do not pay back a frame stall as a jump. */
internal fun reorderStep(speed: Float, elapsedNanos: Long): Float =
    speed * (elapsedNanos / 1_000_000_000f).coerceIn(0f, 1f / 30f)
