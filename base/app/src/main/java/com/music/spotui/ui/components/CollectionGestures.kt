/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components


/** Pure math shared by the swipe row and its regression tests. Positive = logical start. */
internal class SwipeBounds(
    val threshold: Float,
    val startEnabled: Boolean,
    val endEnabled: Boolean,
    private val rtl: Boolean,
) {
    private val low = if (endEnabled) -threshold * 1.4f else 0f
    private val high = if (startEnabled) threshold * 1.4f else 0f

    fun travel(offset: Float, dx: Float): Float = (offset + if (rtl) -dx else dx).coerceIn(low, high)
    fun side(offset: Float) = when {
        startEnabled && offset >= threshold -> 1
        endEnabled && offset <= -threshold -> -1
        else -> 0
    }
}

/** Use fractions of the first and last visible rows. The two ends pin exactly, even with padding. */
internal fun thumbProgress(
    total: Int, first: Int, hiddenFirst: Float, last: Int, hiddenLast: Float,
    canGoBack: Boolean, canGoForward: Boolean,
): Float {
    if (!canGoBack || total <= 1) return 0f
    if (!canGoForward) return 1f
    val above = first + hiddenFirst.coerceIn(0f, 1f)
    val below = (total - last - 1).coerceAtLeast(0) + hiddenLast.coerceIn(0f, 1f)
    return (above / (above + below).coerceAtLeast(.001f)).coerceIn(0f, 1f)
}

/** Estimate the visible row span. All absolute requests still go through the list's own bounds. */
internal fun scrubPosition(total: Int, fraction: Float, visibleSpan: Float): Float {
    if (total <= 1 || fraction <= 0f) return 0f
    if (fraction >= 1f) return (total - 1).toFloat()
    val range = (total - visibleSpan.coerceIn(1f, total.toFloat())).coerceAtLeast(0f)
    return fraction * range
}
