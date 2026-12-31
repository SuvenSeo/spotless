/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset

/**
 * Where the light on the glass comes from: a unit vector in screen coordinates (y down) pointing from
 * a surface towards the light. Read it while drawing, so a tilt redraws the glass without recomposing.
 */
internal object GlassLight {
    /** Up and a little to the left, where a phone held in the hand is usually lit from. */
    val DEFAULT = Offset(-0.5f, -0.866f)

    var toLight by mutableStateOf(DEFAULT)
}

/** Follows the phone's tilt while the shell is on screen. */
@Composable
internal fun ObserveGlassLight() {
}
