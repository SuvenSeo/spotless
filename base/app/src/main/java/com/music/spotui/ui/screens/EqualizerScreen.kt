package com.music.spotui.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.EqPreset
import com.music.spotui.data.preferences.EqualizerPref
import com.music.spotui.di.Crossfeed
import com.music.spotui.di.EqBands
import com.music.spotui.di.Loudness
import com.music.spotui.di.Spatial
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone

/**
 * Settings > Playback > Equalizer (Classic): the local player's equalizer (on/off, a preset, ten
 * bands and the preamp), its spatial audio, loudness and speed, and silence skipping (see
 * [EqualizerPref]). Says first what it applies to: never Spotify's own songs, whose sound the app
 * does not get.
 */
@Composable
fun EqualizerScreen(navController: NavController) {
    val ctx = LocalContext.current
    val pref = EqualizerPref
    val target = androidx.compose.runtime.remember(navController.currentBackStackEntry) {
        navController.previousBackStackEntry?.savedStateHandle?.remove<String>(SettingsSearchGroupKey)
    }
    val request = androidx.compose.runtime.remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.runtime.LaunchedEffect(target) {
        if (target != null) {
            androidx.compose.runtime.withFrameNanos { }
            request.bringIntoView()
        }
    }
    var showAutoEq by remember { mutableStateOf(false) }
    if (showAutoEq) { com.music.spotui.ui.components.AutoEqSheet(onDismiss = { showAutoEq = false }); return }
    Column(Modifier.fillMaxSize().background(AppBackground).statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.accessibility_navigate_back), tint = AppText)
            }
            Text(stringResource(R.string.equalizer_title), color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Text(stringResource(R.string.equalizer_scope), color = AppMuted, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            OptionRow(
                label = stringResource(R.string.equalizer_enable),
                detail = stringResource(R.string.equalizer_enable_detail),
                checked = pref.enabled,
                onChecked = { pref.setEnabled(ctx, it) },
            )
            Section(R.string.equalizer_preset)
            Chips(EqPreset.entries.filter { it != EqPreset.CUSTOM || pref.preset == EqPreset.CUSTOM }, { it == pref.preset },
                { stringResource(eqPresetLabel(it)) }, enabled = pref.enabled) { pref.setPreset(ctx, it) }
            Section(R.string.equalizer_bands)
            val gains = pref.gains
            for (band in 0 until EqBands.COUNT) {
                DbSlider(eqBandLabel(band), gains[band], EqBands.MIN_DB..EqBands.MAX_DB, pref.enabled,
                    onChange = { pref.setGain(ctx, band, it, save = false) }, onDone = { pref.save(ctx) })
            }
            DbSlider(stringResource(R.string.equalizer_preamp), pref.preamp, EqBands.PREAMP_MIN_DB..EqBands.PREAMP_MAX_DB, pref.enabled,
                onChange = { pref.setPreamp(ctx, it, save = false) }, onDone = { pref.save(ctx) })
            Text(stringResource(R.string.equalizer_preamp_detail), color = AppMuted, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp))
            // A boost the preamp does not offset clips: say it, and offer the preamp that fixes it.
            if (pref.enabled && com.music.spotui.data.preferences.AutoEq.clips(pref.gains, pref.preamp)) {
                val fixed = com.music.spotui.data.preferences.AutoEq.headroomFor(pref.gains)
                Text(stringResource(R.string.eq_clip_warning, dbText(pref.gains.maxOrNull() ?: 0f), dbText(pref.preamp)), color = AppMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                Text(stringResource(R.string.eq_clip_fix, dbText(fixed)), color = AppAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(50))
                        .clickable { pref.setPreamp(ctx, fixed) }.padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Section(R.string.eq_autoeq_row)
            com.music.spotui.ui.components.AutoEqRow { showAutoEq = true }
            Text(stringResource(R.string.equalizer_reset), color = if (pref.enabled) AppAccent else AppMuted, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(50))
                    .clickable(enabled = pref.enabled) { pref.setPreset(ctx, EqPreset.FLAT) }.padding(horizontal = 12.dp, vertical = 8.dp))

            Section(R.string.spatial_title)
            OptionRow(
                label = stringResource(R.string.spatial_enable),
                detail = stringResource(R.string.spatial_detail),
                checked = pref.spatial,
                onChecked = { pref.setSpatial(ctx, it) },
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Text(stringResource(R.string.spatial_width), color = if (pref.spatial) AppText else AppMuted, fontSize = 13.sp, modifier = Modifier.width(64.dp))
                Slider(
                    value = pref.spatialWidth, onValueChange = { pref.setSpatialWidth(ctx, widthStep(it), save = false) },
                    onValueChangeFinished = { pref.setSpatialWidth(ctx, pref.spatialWidth) },
                    valueRange = Spatial.MIN_WIDTH..Spatial.MAX_WIDTH, enabled = pref.spatial, modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = AppAccent, activeTrackColor = AppAccent, inactiveTrackColor = tone(0xFF3A3A3A)),
                )
                Text(widthText(pref.spatialWidth), color = AppMuted, fontSize = 12.sp,
                    modifier = Modifier.width(64.dp).padding(start = 8.dp))
            }

            Section(R.string.crossfeed_title)
            OptionRow(
                label = stringResource(R.string.crossfeed_enable),
                detail = stringResource(R.string.crossfeed_detail),
                checked = pref.crossfeed,
                onChecked = { pref.setCrossfeed(ctx, it) },
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Text(stringResource(R.string.crossfeed_strength), color = if (pref.crossfeed) AppText else AppMuted, fontSize = 13.sp, modifier = Modifier.width(64.dp))
                Slider(
                    value = pref.crossfeedStrength, onValueChange = { pref.setCrossfeedStrength(ctx, crossfeedStep(it), save = false) },
                    onValueChangeFinished = { pref.setCrossfeedStrength(ctx, pref.crossfeedStrength) },
                    valueRange = Crossfeed.MIN_STRENGTH..Crossfeed.MAX_STRENGTH, enabled = pref.crossfeed, modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = AppAccent, activeTrackColor = AppAccent, inactiveTrackColor = tone(0xFF3A3A3A)),
                )
                Text(widthText(pref.crossfeedStrength), color = AppMuted, fontSize = 12.sp,
                    modifier = Modifier.width(64.dp).padding(start = 8.dp))
            }

            Section(R.string.loudness_title)
            OptionRow(
                label = stringResource(R.string.loudness_enable),
                detail = stringResource(R.string.loudness_detail),
                checked = pref.loudness,
                onChecked = { pref.setLoudness(ctx, it) },
            )
            Section(R.string.loudness_level)
            Chips(Loudness.Level.entries, { it == pref.loudnessLevel }, { stringResource(loudnessLevelLabel(it)) },
                enabled = pref.loudness) { pref.setLoudnessLevel(ctx, it) }

            Section(R.string.equalizer_section_playback)
            Column(Modifier.fillMaxWidth().then(if (target == "speed") Modifier.bringIntoViewRequester(request) else Modifier)
                .padding(horizontal = 20.dp, vertical = 6.dp)) {
                Text(stringResource(R.string.equalizer_speed), color = AppText, fontSize = 16.sp)
                Text(stringResource(R.string.equalizer_speed_detail), color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                if (target == "speed") Text(stringResource(R.string.settings_pitch_info), color = AppMuted, fontSize = 12.sp)
            }
            Chips(EqualizerPref.SPEEDS, { it == pref.speed }, { speedText(it) }) { pref.setSpeed(ctx, it) }
            Box(if (target == "compatible_output") Modifier.bringIntoViewRequester(request) else Modifier) {
                OptionRow(
                    label = stringResource(R.string.equalizer_compatible_output),
                    detail = com.music.spotui.ui.components.CompatibleOutputDetail(),
                    checked = pref.compatibleOutput,
                    onChecked = { pref.setCompatibleOutput(ctx, it) },
                )
            }
            Box(if (target == "silences") Modifier.bringIntoViewRequester(request) else Modifier) {
                OptionRow(
                    label = stringResource(R.string.equalizer_skip_silence),
                    detail = stringResource(R.string.equalizer_skip_silence_detail),
                    checked = pref.skipSilence,
                    onChecked = { pref.setSkipSilence(ctx, it) },
                )
            }
        }
    }
}

/** A row of choices as the crossfade's, scrolling sideways when they do not fit. */
@Composable
private fun <T> Chips(items: List<T>, selected: (T) -> Boolean, label: @Composable (T) -> String, enabled: Boolean = true, onPick: (T) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        for (item in items) {
            val on = selected(item)
            Text(
                label(item),
                color = if (on) Color.Black else if (enabled) AppText else AppMuted, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (on && enabled) AppAccent else if (on) AppMuted else tone(0xFF2A2A2A))
                    .clickable(enabled = enabled) { onPick(item) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** One band (or the preamp): its name, a slider in 0.5 dB steps and its gain. */
@Composable
private fun DbSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean,
    onChange: (Float) -> Unit, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text(label, color = if (enabled) AppText else AppMuted, fontSize = 13.sp, modifier = Modifier.width(64.dp))
        Slider(
            value = value, onValueChange = { onChange((it * 2).let(Math::round) / 2f) }, onValueChangeFinished = onDone,
            valueRange = range, enabled = enabled, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = AppAccent, activeTrackColor = AppAccent, inactiveTrackColor = tone(0xFF3A3A3A)),
        )
        Text(stringResource(R.string.equalizer_db, dbText(value)), color = AppMuted, fontSize = 12.sp,
            modifier = Modifier.width(64.dp).padding(start = 8.dp))
    }
}

/** "+3", "0", "-1.5": a gain as both looks show it. */
internal fun dbText(db: Float): String {
    val v = Math.round(db * 2) / 2f
    val s = if (v == Math.floor(v.toDouble()).toFloat()) v.toInt().toString() else String.format(java.util.Locale.getDefault(), "%.1f", v)
    return if (v > 0) "+$s" else s
}

/** The spatial width in steps of 5 %. */
internal fun widthStep(width: Float): Float = Math.round(width * 20) / 20f

/** The crossfeed strength in steps of 5 %. */
internal fun crossfeedStep(strength: Float): Float = Math.round(strength * 20) / 20f

/** "160 %", "160%": the spatial width as a percentage, in the phone's language. */
internal fun widthText(width: Float): String =
    java.text.NumberFormat.getPercentInstance(java.util.Locale.getDefault()).format(widthStep(width).toDouble())

/** "1×", "1,25×" in the phone's language. */
internal fun speedText(speed: Float): String = com.music.spotui.ui.components.speedLabel(speed.toDouble()) + "×"

/** "31 Hz", "1 kHz", "16 kHz". */
@Composable
internal fun eqBandLabel(band: Int): String {
    val hz = EqBands.FREQUENCIES[band]
    return if (hz >= 1000f) stringResource(R.string.equalizer_khz, com.music.spotui.ui.components.speedLabel(hz / 1000.0))
    else stringResource(R.string.equalizer_hz, hz.toInt().toString())
}

internal fun loudnessLevelLabel(level: Loudness.Level): Int = when (level) {
    Loudness.Level.LOUD -> R.string.loudness_level_loud
    Loudness.Level.NORMAL -> R.string.loudness_level_normal
    Loudness.Level.QUIET -> R.string.loudness_level_quiet
}

internal fun eqPresetLabel(p: EqPreset): Int = when (p) {
    EqPreset.FLAT -> R.string.eq_preset_flat
    EqPreset.BASS_BOOST -> R.string.eq_preset_bass_boost
    EqPreset.BASS_CUT -> R.string.eq_preset_bass_cut
    EqPreset.TREBLE_BOOST -> R.string.eq_preset_treble_boost
    EqPreset.TREBLE_CUT -> R.string.eq_preset_treble_cut
    EqPreset.VOCAL -> R.string.eq_preset_vocal
    EqPreset.ROCK -> R.string.eq_preset_rock
    EqPreset.POP -> R.string.eq_preset_pop
    EqPreset.JAZZ -> R.string.eq_preset_jazz
    EqPreset.CLASSICAL -> R.string.eq_preset_classical
    EqPreset.ELECTRONIC -> R.string.eq_preset_electronic
    EqPreset.HIP_HOP -> R.string.eq_preset_hip_hop
    EqPreset.ACOUSTIC -> R.string.eq_preset_acoustic
    EqPreset.SPOKEN_WORD -> R.string.eq_preset_spoken_word
    EqPreset.CUSTOM -> R.string.eq_preset_custom
}
