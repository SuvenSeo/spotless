/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.shortcuts.QuickAction
import com.music.spotui.shortcuts.QuickActions
import com.music.spotui.ui.feedback.Feedback

/** The one-tap actions: play one now, put one on the home screen, or say it to an assistant. */
@Composable
internal fun ImmersiveQuickActionsScreen(navController: NavController) {
    val context = LocalContext.current
    ImmersivePage(title = stringResource(R.string.outside_actions_title), onBack = { navController.navigateUp() }) {
        immersiveGroup("play", headerRes = R.string.outside_actions_play, footerRes = R.string.outside_actions_play_footer) {
            QuickAction.entries.forEach { action ->
                row {
                    ImmersiveGroupRow(stringResource(label(action)), detail = stringResource(detail(action)), icon = glyph(action),
                        onClick = { QuickActions.launch(action) })
                }
            }
        }
        immersiveGroup("pin", headerRes = R.string.outside_actions_pin, footerRes = R.string.outside_actions_voice) {
            QuickAction.entries.forEach { action ->
                row {
                    val name = stringResource(label(action))
                    ImmersiveGroupRow(name, icon = glyph(action), onClick = {
                        if (!QuickActions.pin(context, action, name)) Feedback.error(context, R.string.outside_actions_no_pin)
                    })
                }
            }
        }
    }
}

private fun label(action: QuickAction): Int = when (action) {
    QuickAction.LAST_NIGHT -> R.string.outside_action_last_night
    QuickAction.RANDOM_ALBUM -> R.string.outside_action_random_album
}

private fun detail(action: QuickAction): Int = when (action) {
    QuickAction.LAST_NIGHT -> R.string.outside_action_last_night_detail
    QuickAction.RANDOM_ALBUM -> R.string.outside_action_random_album_detail
}

private fun glyph(action: QuickAction) = when (action) {
    QuickAction.LAST_NIGHT -> Icons.Rounded.DarkMode
    QuickAction.RANDOM_ALBUM -> Icons.Rounded.Album
}
