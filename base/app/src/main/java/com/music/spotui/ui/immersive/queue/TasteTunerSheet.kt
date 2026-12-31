/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.queue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.AutoplayPref
import com.music.spotui.di.CollectionQueue
import com.music.spotui.di.SongPlayer
import com.music.spotui.queue.TasteRules
import com.music.spotui.queue.TasteTuner
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveSongRow
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.pages.EqualizerSlider
import com.music.spotui.ui.immersive.pages.ImmersiveSwitchRow
import com.music.spotui.ui.immersive.screens.ImmersiveChip
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetNote
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle
import kotlin.math.roundToInt

private const val COMING_SHOWN = 20

@Composable
internal fun tasteReachText(reach: TasteRules.Reach): String = stringResource(when (reach) {
    TasteRules.Reach.FAMILIAR -> R.string.queue_tuner_reach_familiar
    TasteRules.Reach.MOSTLY_FAMILIAR -> R.string.queue_tuner_reach_mostly_familiar
    TasteRules.Reach.AS_IT_COMES -> R.string.queue_tuner_reach_plain
    TasteRules.Reach.MOSTLY_NEW -> R.string.queue_tuner_reach_mostly_new
    TasteRules.Reach.NEW -> R.string.queue_tuner_reach_new
})

/** The taste tuner: familiar to new, the genres left out, and what is coming, to take songs out of. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TasteTunerSheet(onDismiss: () -> Unit) {
    val settings = TasteTuner.settings
    val seed = TasteTuner.seed()
    // Read so the list follows the queue.
    val queue = SongPlayer.engineQueue.value
    val coming = remember(queue, SongPlayer.nowPlaying.value.contextUri) { TasteTuner.coming() }
    var known by remember { mutableStateOf<TasteTuner.Known?>(null) }
    LaunchedEffect(Unit) { known = TasteTuner.known() }
    ImmersiveSheet(onDismiss = onDismiss) {
        ImmersiveSheetTitle(stringResource(R.string.queue_tuner_title), subtitle = stringResource(R.string.queue_tuner_on_detail))
        ImmersiveSwitchRow(
            stringResource(R.string.queue_tuner_on), checked = settings.on,
            onChecked = { TasteTuner.change(settings.copy(on = it)) },
        )
        ReachSlider(settings)
        Heading(stringResource(R.string.queue_tuner_genres))
        val facts = known
        val switches = remember(facts, coming, settings.offGenres, seed) {
            if (facts == null) emptyList()
            else TasteRules.switches(coming.map { facts.fact(it.song) } + listOfNotNull(seed?.let(facts::fact)), settings.offGenres)
        }
        if (switches.isEmpty()) ImmersiveSheetNote(stringResource(R.string.queue_tuner_genres_none))
        else FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            switches.forEach { genre ->
                val on = genre !in settings.offGenres
                ImmersiveChip(genre, selected = on, onClick = {
                    TasteTuner.change(settings.copy(on = true, offGenres = if (on) settings.offGenres + genre else settings.offGenres - genre))
                })
            }
        }
        if (seed != null) ImmersiveButton(
            text = if (TasteTuner.building) stringResource(R.string.queue_commute_building) else stringResource(R.string.queue_tuner_start, seed.title),
            icon = Icons.Rounded.PlayArrow,
            enabled = !TasteTuner.building,
            onClick = { TasteTuner.startRadio(seed) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp),
        )
        Heading(stringResource(R.string.queue_tuner_coming))
        when {
            coming.isNotEmpty() -> coming.take(COMING_SHOWN).forEach { item ->
                ImmersiveSongRow(
                    song = item.song, playing = false, onMore = null, onClick = { SongPlayer.skipTo(item) },
                    trailing = {
                        androidx.compose.foundation.layout.Box(
                            Modifier.size(48.dp).immersiveClickable(onClick = { CollectionQueue.removeAll(listOf(item)) }),
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Close, contentDescription = stringResource(R.string.queue_tuner_remove, item.song.title),
                                tint = Immersive.TextSecondary, modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                )
            }
            !AutoplayPref.on -> ImmersiveSheetNote(stringResource(R.string.queue_tuner_autoplay_off))
            else -> ImmersiveSheetNote(stringResource(R.string.queue_tuner_coming_none))
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Heading(text: String) = Text(
    text, style = Immersive.BodyStrong,
    modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 2.dp).semantics { heading() },
)

@Composable
private fun ReachSlider(settings: TasteRules.Settings) {
    val stops = TasteRules.Reach.entries
    // Follows the finger; the setting takes the nearest stop when it is let go.
    var at by remember(settings.reach) { mutableFloatStateOf(settings.reach.ordinal.toFloat()) }
    val shown = stops[at.roundToInt().coerceIn(0, stops.lastIndex)]
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
        Text(tasteReachText(shown), style = Immersive.Body)
        EqualizerSlider(
            name = stringResource(R.string.queue_tuner_slider),
            valueText = tasteReachText(shown),
            value = at, min = 0f, max = stops.lastIndex.toFloat(), step = 1f, enabled = true,
            onChange = { at = it },
            onDone = {
                val reach = stops[at.roundToInt().coerceIn(0, stops.lastIndex)]
                at = reach.ordinal.toFloat()
                // Moving the slider is asking for it to count.
                TasteTuner.change(TasteTuner.settings.copy(on = true, reach = reach))
            },
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.queue_tuner_familiar), style = Immersive.Caption)
            Text(stringResource(R.string.queue_tuner_new), style = Immersive.Caption)
        }
    }
}
