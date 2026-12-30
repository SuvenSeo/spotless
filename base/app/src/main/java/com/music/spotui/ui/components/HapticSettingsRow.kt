/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.HapticMode
import com.music.spotui.data.preferences.HapticModePref
import com.music.spotui.di.Haptics
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText

@Composable
internal fun HapticSettingsRow(immersive: Boolean) {
    val context = LocalContext.current
    val active = HapticModePref.mode
    val ink = if (immersive) Immersive.Text else AppText
    val muted = if (immersive) Immersive.TextSecondary else AppMuted
    val panel = if (immersive) Immersive.Separator else ink.copy(alpha = 0.08f)
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = if (immersive) 16.dp else 20.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.settings_haptics_title), color = ink, fontSize = 16.sp)
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp).selectableGroup().clip(shape).background(panel),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            HapticMode.entries.forEach { mode ->
                val selected = mode == active
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                        .background(if (selected) ink.copy(alpha = 0.16f) else Color.Transparent)
                        .selectable(selected, role = Role.RadioButton) {
                            if (mode != HapticModePref.mode) {
                                HapticModePref.set(context, mode)
                                Haptics.click() // Immediate sample of the chosen mode; Off stays silent.
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(when (mode) {
                            HapticMode.OFF -> R.string.settings_crossfade_off
                            HapticMode.SUBTLE -> R.string.settings_haptics_subtle
                            HapticMode.CRISP -> R.string.settings_haptics_crisp
                        }),
                        color = if (selected) ink else muted,
                        fontSize = 14.sp,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.settings_haptics_detail), color = muted, fontSize = 12.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
