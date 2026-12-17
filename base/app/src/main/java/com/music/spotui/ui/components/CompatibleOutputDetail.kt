/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.music.spotui.data.preferences.EqualizerPref
import app.myspoti.engine.R

/** The toggle saves a preference; it cannot alter a live audio sink without rebuilding it. */
@Composable
internal fun CompatibleOutputDetail(): String {
    val active = EqualizerPref.compatibleOutputForSession
    val mode = stringResource(if (active) R.string.playback_output_compatible_active else R.string.playback_output_standard_active)
    val detail = stringResource(R.string.equalizer_compatible_output_detail)
    val pending = if (EqualizerPref.compatibleOutput != active) stringResource(R.string.playback_output_pending) else ""
    return listOf(mode, pending, detail).filter { it.isNotBlank() }.joinToString("\n")
}
