/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.sheets

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.history.DontCount
import com.music.spotui.data.history.DontCountRules
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable

private const val HOUR_MS = 3_600_000L

/** When "Don't count this" ends, in words ("On until 14:05"); null while it is off. */
@Composable
internal fun dontCountUntil(): String? {
    val on = DontCount.shown() ?: return null
    val until = on.untilMs ?: return stringResource(R.string.history_quiet_on)
    val context = LocalContext.current
    val time = remember(until) {
        val day = if (DateUtils.isToday(until)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
        DateUtils.formatDateTime(context, until, DateUtils.FORMAT_SHOW_TIME or day)
    }
    return stringResource(R.string.history_quiet_on_until, time)
}

/** "Don't count this": how long, and the way back. Opened from the player's menu, the mark by a title, and Your history. */
@Composable
internal fun DontCountSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val on = DontCount.shown()
    fun start(untilMs: Long?) {
        DontCount.turnOn(untilMs)
        Feedback.show(context, resources.getString(R.string.history_quiet_started))
        onDismiss()
    }
    ImmersiveSheet(onDismiss = onDismiss) {
        ImmersiveSheetTitle(stringResource(R.string.history_quiet_title), subtitle = dontCountUntil())
        ImmersiveSheetNote(stringResource(R.string.history_quiet_note))
        ImmersiveSheetOption(stringResource(R.string.history_quiet_1_hour), selected = false) { start(System.currentTimeMillis() + HOUR_MS) }
        ImmersiveSheetOption(stringResource(R.string.history_quiet_3_hours), selected = false) { start(System.currentTimeMillis() + 3 * HOUR_MS) }
        ImmersiveSheetOption(
            stringResource(R.string.history_quiet_tomorrow), selected = false, detail = stringResource(R.string.history_quiet_tomorrow_detail),
        ) { start(DontCountRules.tomorrow(System.currentTimeMillis())) }
        ImmersiveSheetOption(stringResource(R.string.history_quiet_open), selected = on != null && on.untilMs == null) { start(null) }
        if (on != null) ImmersiveSheetOption(stringResource(R.string.history_quiet_stop), selected = false, danger = true) {
            DontCount.turnOff()
            Feedback.show(context, resources.getString(R.string.history_quiet_stopped))
            onDismiss()
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** Beside a page's title for as long as plays are not counted; a tap opens the switch. Takes no space otherwise. */
@Composable
internal fun DontCountMark(modifier: Modifier = Modifier) {
    val label = dontCountUntil() ?: return
    var open by remember { mutableStateOf(false) }
    Box(modifier.size(44.dp).immersiveClickable(onClick = { open = true }), contentAlignment = Alignment.Center) {
        Icon(
            Icons.Rounded.VisibilityOff,
            contentDescription = stringResource(R.string.history_quiet_mark, label),
            tint = Immersive.AccentInk,
            modifier = Modifier.size(20.dp),
        )
    }
    if (open) DontCountSheet(onDismiss = { open = false })
}
