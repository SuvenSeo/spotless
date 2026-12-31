/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.GlassStrengthPref
import com.music.spotui.data.preferences.Transparency
import com.music.spotui.data.preferences.TransparencyPref
import com.music.spotui.ui.immersive.Immersive

/** Clear to Solid: how much body the glass has. The bars on this very page show it as it moves. */
@Composable
internal fun GlassStrengthRow() {
    val context = LocalContext.current
    val name = stringResource(R.string.settings_glass_strength_title)
    val value = GlassStrengthPref.value
    val percent = java.text.NumberFormat.getPercentInstance().format(value.toDouble())
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(name, style = Immersive.Body)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.settings_glass_clear), style = Immersive.Caption)
            EqualizerSlider(
                name = name, valueText = percent, value = value, min = 0f, max = 1f, step = 0.05f,
                enabled = TransparencyPref.current != Transparency.SOLID,
                onChange = { GlassStrengthPref.set(context, Math.round(it * 20) / 20f) },
                onDone = {},
                modifier = Modifier.weight(1f),
            )
            Text(stringResource(R.string.settings_transparency_solid), style = Immersive.Caption)
        }
        Text(stringResource(R.string.settings_glass_strength_detail), style = Immersive.Caption.copy(color = Immersive.TextTertiary))
    }
}
