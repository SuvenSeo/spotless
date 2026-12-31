/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.handoff.ContinueOnPref
import com.music.spotui.ui.navigation.LiveRunRoute
import com.music.spotui.ui.navigation.QuickActionsRoute
import com.music.spotui.ui.navigation.TasteMatchRoute

/** Settings > Playback: what reaches outside the app itself. */
internal fun LazyListScope.outsideSettingsGroup(navController: NavController) {
    immersiveGroup("outside", headerRes = R.string.outside_settings_header) {
        row {
            ImmersiveGroupRow(
                stringResource(R.string.outside_taste_title),
                detail = stringResource(R.string.outside_taste_detail),
                chevron = true,
                onClick = { navController.navigate(TasteMatchRoute.route) },
            )
        }
        row {
            ImmersiveGroupRow(
                stringResource(R.string.outside_actions_title),
                detail = stringResource(R.string.outside_actions_detail),
                chevron = true,
                onClick = { navController.navigate(QuickActionsRoute.route) },
            )
        }
        row {
            ImmersiveGroupRow(
                stringResource(R.string.outside_run_title),
                detail = stringResource(R.string.outside_run_detail),
                chevron = true,
                onClick = { navController.navigate(LiveRunRoute.route) },
            )
        }
        if (ContinueOnPref.available) row {
            val context = LocalContext.current
            ImmersiveSwitchRow(
                stringResource(R.string.outside_continue_setting),
                checked = ContinueOnPref.on,
                onChecked = { ContinueOnPref.set(context, it) },
                detail = stringResource(R.string.outside_continue_setting_detail),
            )
        }
    }
}
