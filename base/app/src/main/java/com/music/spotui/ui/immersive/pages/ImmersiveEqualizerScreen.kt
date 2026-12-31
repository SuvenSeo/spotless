package com.music.spotui.ui.immersive.pages

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.EqPreset
import com.music.spotui.data.preferences.EqualizerPref
import com.music.spotui.di.Crossfeed
import com.music.spotui.di.EqBands
import com.music.spotui.di.Loudness
import com.music.spotui.di.Spatial
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.screens.crossfeedStep
import com.music.spotui.ui.screens.dbText
import com.music.spotui.ui.screens.eqBandLabel
import com.music.spotui.ui.screens.eqPresetLabel
import com.music.spotui.ui.screens.loudnessLevelLabel
import com.music.spotui.ui.screens.speedText
import com.music.spotui.ui.screens.widthStep
import com.music.spotui.ui.screens.widthText

/**
 * Settings > Playback > Equalizer (Immersive): the Classic page's settings (see EqualizerScreen)
 * in grouped cards; the preset opens its list as a page of its own.
 */
@Composable
fun ImmersiveEqualizerScreen(navController: NavController) {
    val ctx = LocalContext.current
    val pref = EqualizerPref
    val group = androidx.compose.runtime.remember(navController.currentBackStackEntry) {
        navController.previousBackStackEntry?.savedStateHandle
            ?.remove<String>(com.music.spotui.ui.screens.SettingsSearchGroupKey)
    }
    var presets by rememberSaveable { mutableStateOf(false) }
    var showAutoEq by rememberSaveable { mutableStateOf(false) }
    if (showAutoEq) {
        com.music.spotui.ui.components.AutoEqSheet(onDismiss = { showAutoEq = false })
        return
    }
    if (presets) {
        BackHandler { presets = false }
        ImmersivePage(title = stringResource(R.string.equalizer_preset), onBack = { presets = false }) {
            immersiveGroup("presets") {
                for (p in EqPreset.entries.filter { it != EqPreset.CUSTOM || pref.preset == EqPreset.CUSTOM }) row {
                    ImmersiveChoiceRow(stringResource(eqPresetLabel(p)), selected = pref.preset == p,
                        onClick = { pref.setPreset(ctx, p); presets = false })
                }
            }
        }
        return
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsFocusGroup provides group) {
    ImmersivePage(title = stringResource(R.string.equalizer_title), onBack = { navController.popBackStack() }) {
        immersiveBlock("scope") {
            Text(stringResource(R.string.equalizer_scope), style = Immersive.Caption, textAlign = TextAlign.Start)
        }
        immersiveGroup("eq", footerRes = R.string.equalizer_enable_detail) {
            row { ImmersiveSwitchRow(stringResource(R.string.equalizer_enable), checked = pref.enabled, onChecked = { pref.setEnabled(ctx, it) }) }
            row {
                ImmersiveGroupRow(stringResource(R.string.equalizer_preset), value = stringResource(eqPresetLabel(pref.preset)),
                    chevron = true, enabled = pref.enabled, onClick = { presets = true })
            }
        }
        immersiveGroup("bands", headerRes = R.string.equalizer_bands, footerRes = R.string.equalizer_preamp_detail) {
            val gains = pref.gains
            for (band in 0 until EqBands.COUNT) row {
                DbRow(eqBandLabel(band), gains[band], EqBands.MIN_DB, EqBands.MAX_DB, pref.enabled,
                    onChange = { pref.setGain(ctx, band, it, save = false) }, onDone = { pref.save(ctx) })
            }
            row {
                DbRow(stringResource(R.string.equalizer_preamp), pref.preamp, EqBands.PREAMP_MIN_DB, EqBands.PREAMP_MAX_DB, pref.enabled,
                    onChange = { pref.setPreamp(ctx, it, save = false) }, onDone = { pref.save(ctx) })
            }
            row {
                ImmersiveGroupRow(stringResource(R.string.equalizer_reset), enabled = pref.enabled,
                    onClick = { pref.setPreset(ctx, EqPreset.FLAT) })
            }
            // A boost the preamp does not offset clips: one tap sets the preamp that fixes it.
            if (pref.enabled && com.music.spotui.data.preferences.AutoEq.clips(pref.gains, pref.preamp)) {
                val fixed = com.music.spotui.data.preferences.AutoEq.headroomFor(pref.gains)
                row {
                    Text(stringResource(R.string.eq_clip_fix, dbText(fixed)), style = Immersive.Caption.copy(color = Immersive.AccentInk, fontWeight = FontWeight.Bold),
                        modifier = Modifier.fillMaxWidth().clickable { pref.setPreamp(ctx, fixed) }.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }
        }
        immersiveGroup("autoeq", headerRes = R.string.eq_autoeq_title, footerRes = R.string.eq_autoeq_row_detail) {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.eq_autoeq_row),
                    value = com.music.spotui.data.preferences.EqProfiles.currentModel.orEmpty(),
                    chevron = true, enabled = true, onClick = { showAutoEq = true },
                )
            }
        }
        immersiveGroup("spatial", headerRes = R.string.spatial_title, footerRes = R.string.spatial_detail) {
            row { ImmersiveSwitchRow(stringResource(R.string.spatial_enable), checked = pref.spatial, onChecked = { pref.setSpatial(ctx, it) }) }
            row {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp)) {
                    Text(stringResource(R.string.spatial_width), style = Immersive.Body.copy(color = if (pref.spatial) Immersive.Text else Immersive.TextTertiary),
                        modifier = Modifier.width(64.dp))
                    val min = Spatial.MIN_WIDTH
                    val max = Spatial.MAX_WIDTH
                    EqualizerSlider(
                        name = stringResource(R.string.spatial_width), valueText = widthText(pref.spatialWidth),
                        value = pref.spatialWidth, min = min, max = max, step = 0.05f, enabled = pref.spatial,
                        onChange = { pref.setSpatialWidth(ctx, widthStep(it), save = false) },
                        onDone = { pref.setSpatialWidth(ctx, pref.spatialWidth) },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(widthText(pref.spatialWidth), style = Immersive.Caption, modifier = Modifier.width(56.dp), textAlign = TextAlign.End)
                }
            }
        }
        immersiveGroup("crossfeed", headerRes = R.string.crossfeed_title, footerRes = R.string.crossfeed_detail) {
            row { ImmersiveSwitchRow(stringResource(R.string.crossfeed_enable), checked = pref.crossfeed, onChecked = { pref.setCrossfeed(ctx, it) }) }
            row {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp)) {
                    Text(stringResource(R.string.crossfeed_strength), style = Immersive.Body.copy(color = if (pref.crossfeed) Immersive.Text else Immersive.TextTertiary),
                        modifier = Modifier.width(64.dp))
                    val min = Crossfeed.MIN_STRENGTH
                    val max = Crossfeed.MAX_STRENGTH
                    EqualizerSlider(
                        name = stringResource(R.string.crossfeed_strength), valueText = widthText(pref.crossfeedStrength),
                        value = pref.crossfeedStrength, min = min, max = max, step = 0.05f, enabled = pref.crossfeed,
                        onChange = { pref.setCrossfeedStrength(ctx, crossfeedStep(it), save = false) },
                        onDone = { pref.setCrossfeedStrength(ctx, pref.crossfeedStrength) },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(widthText(pref.crossfeedStrength), style = Immersive.Caption, modifier = Modifier.width(56.dp), textAlign = TextAlign.End)
                }
            }
        }
        immersiveGroup("loudness", headerRes = R.string.loudness_title, footerRes = R.string.loudness_detail) {
            row { ImmersiveSwitchRow(stringResource(R.string.loudness_enable), checked = pref.loudness, onChecked = { pref.setLoudness(ctx, it) }) }
            row {
                Text(stringResource(R.string.loudness_level), style = Immersive.Body.copy(color = if (pref.loudness) Immersive.Text else Immersive.TextTertiary),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
            row {
                ImmersiveSegmentedControl(
                    options = Loudness.Level.entries.map { stringResource(loudnessLevelLabel(it)) },
                    selectedIndex = Loudness.Level.entries.indexOf(pref.loudnessLevel).coerceAtLeast(0),
                    onSelect = { pref.setLoudnessLevel(ctx, Loudness.Level.entries[it]) },
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        immersiveGroup("speed", headerRes = R.string.equalizer_speed, footerRes = R.string.equalizer_speed_detail) {
            if (group == "speed") row {
                Text(stringResource(R.string.settings_pitch_info), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = Immersive.Caption, color = Immersive.TextSecondary)
            }
            row {
                ImmersiveSegmentedControl(
                    options = EqualizerPref.SPEEDS.map(::speedText),
                    selectedIndex = EqualizerPref.SPEEDS.indexOf(pref.speed).coerceAtLeast(0),
                    onSelect = { pref.setSpeed(ctx, EqualizerPref.SPEEDS[it]) },
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        immersiveGroup("compatible_output") {
            row {
                ImmersiveSwitchRow(stringResource(R.string.equalizer_compatible_output), checked = pref.compatibleOutput,
                    onChecked = { pref.setCompatibleOutput(ctx, it) },
                    detail = com.music.spotui.ui.components.CompatibleOutputDetail())
            }
        }
        immersiveGroup("silences") {
            row {
                ImmersiveSwitchRow(stringResource(R.string.equalizer_skip_silence), checked = pref.skipSilence,
                    onChecked = { pref.setSkipSilence(ctx, it) }, detail = stringResource(R.string.equalizer_skip_silence_detail))
            }
        }
    }
    }
}

/** One band (or the preamp): its name, the look's thin slider in 0.5 dB steps, its gain. */
@Composable
private fun DbRow(label: String, value: Float, min: Float, max: Float, enabled: Boolean, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val shown = stringResource(R.string.equalizer_db, dbText(value))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp)) {
        Text(label, style = Immersive.Body.copy(color = if (enabled) Immersive.Text else Immersive.TextTertiary), modifier = Modifier.width(64.dp).semantics { hideFromAccessibility() })
        EqualizerSlider(
            name = label, valueText = shown, value = value, min = min, max = max, step = 0.5f, enabled = enabled,
            onChange = { onChange(Math.round(it * 2) / 2f) },
            onDone = onDone,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        Text(shown, style = Immersive.Caption, modifier = Modifier.width(56.dp).semantics { hideFromAccessibility() }, textAlign = TextAlign.End)
    }
}
