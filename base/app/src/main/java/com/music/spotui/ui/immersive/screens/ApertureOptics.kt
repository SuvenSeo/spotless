/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

/** Luminance-only protection for ink over the actual full-height Aperture sleeve. */
internal object ApertureOptics {
    const val VEIL_TAIL = .14f
    const val FOOT_START = .69f

    private fun smooth(value: Float): Float {
        val t = value.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Fade to the page before the physical square ends; do not crop a tall header. */
    fun footAlpha(fraction: Float): Float = smooth((fraction - FOOT_START) / (1f - FOOT_START))

    /**
     * Constant-width neutral luminance veil, not an artwork replica. It darkens
     * bright pixels in dark mode and lifts dark pixels in light mode, without any
     * pixel readback. The bottom of the measured header still supports dimmer
     * inactive tab ink, and the zero-slope tail returns to the unchanged print.
     */
    fun veilAlpha(y: Float, header: Float, tail: Float, light: Boolean): Float {
        if (header <= 0f || tail <= 0f) return 0f
        val start = if (light) .64f else .66f
        val tabs = if (light) .57f else .60f
        if (y <= header) return start + (tabs - start) * smooth(y / header)
        return tabs * (1f - smooth((y - header) / tail))
    }
}
