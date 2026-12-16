/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.myspoti.engine.R
import com.music.spotui.data.preferences.AdaptiveLiquidGlassPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.immersive.shell.LiquidGlassAvailability
import com.music.spotui.ui.immersive.shell.liquidGlassAvailability

internal enum class AdaptiveGlassSetting { READY, NEEDS_GLASS, LEGACY_LOOK, UNSUPPORTED, REDUCED }

internal fun adaptiveGlassSetting(
    material: Transparency,
    legacyLook: Boolean,
    availability: LiquidGlassAvailability,
    sdk: Int,
): AdaptiveGlassSetting = when {
    sdk < Build.VERSION_CODES.TIRAMISU || availability == LiquidGlassAvailability.UNSUPPORTED ->
        AdaptiveGlassSetting.UNSUPPORTED
    availability == LiquidGlassAvailability.REDUCED -> AdaptiveGlassSetting.REDUCED
    legacyLook -> AdaptiveGlassSetting.LEGACY_LOOK
    material != Transparency.GLASS -> AdaptiveGlassSetting.NEEDS_GLASS
    else -> AdaptiveGlassSetting.READY
}

/** The style picker selects a material; this switch tweaks only Glass when it is in use. */
@Composable
internal fun AdaptiveLiquidGlassRow() {
    val ctx = LocalContext.current
    val status = adaptiveGlassSetting(
        TransparencyPref.current, Spotless13LookPref.on, liquidGlassAvailability(), Build.VERSION.SDK_INT,
    )
    ImmersiveSwitchRow(
        title = stringResource(R.string.settings_adaptive_liquid_glass_title),
        checked = AdaptiveLiquidGlassPref.on,
        enabled = status == AdaptiveGlassSetting.READY,
        onChecked = { AdaptiveLiquidGlassPref.set(ctx, it) },
        detail = stringResource(when (status) {
            AdaptiveGlassSetting.READY -> R.string.settings_adaptive_liquid_glass_detail
            AdaptiveGlassSetting.NEEDS_GLASS -> R.string.settings_adaptive_liquid_glass_needs_glass
            AdaptiveGlassSetting.LEGACY_LOOK -> R.string.settings_adaptive_liquid_glass_legacy_look
            AdaptiveGlassSetting.UNSUPPORTED -> R.string.settings_adaptive_liquid_glass_unsupported
            AdaptiveGlassSetting.REDUCED -> R.string.settings_liquid_glass_reduced
        }),
    )
}
