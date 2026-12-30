/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.look

import androidx.compose.runtime.Composable
import com.music.spotui.data.preferences.FluidMotionPref
import com.music.spotui.data.preferences.Look
import com.music.spotui.data.preferences.LookPref

/** New enhanced animations yield to Android's Remove animations setting, without changing the saved choice. */
@Composable
internal fun rememberFluidMotion(): Boolean =
    FluidMotionPref.on && LookPref.look == Look.IMMERSIVE && !rememberReduceMotion()
