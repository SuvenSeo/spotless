package com.music.spotui.ui.immersive.pages

import android.text.format.Formatter
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.offline.OfflineDownloader
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.offline.RuleBlock
import com.music.spotui.data.offline.SmartDownloadRules
import com.music.spotui.data.offline.SmartDownloads
import com.music.spotui.data.preferences.SmartDownloadPref
import com.music.spotui.ui.components.PhoneDates
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveCircleButton
import com.music.spotui.ui.immersive.screens.ImmersiveChip
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.blockLine
import com.music.spotui.ui.screens.failureLine

/**
 * Smart downloads in the Immersive look: the same rules, gates, ceiling and status as the Classic
 * page, as inset groups. The status comes first, since it answers "is it working?".
 */
@Composable
fun ImmersiveSmartDownloadsScreen(navController: NavController) {
    val context = LocalContext.current
    val statuses by remember { derivedStateOf { OfflineStore.status.toMap() } }
    val queued by remember { derivedStateOf { statuses.count { it.value == OfflineStatus.Queued } } }
    val running by remember { derivedStateOf { statuses.count { it.value is OfflineStatus.Downloading } } }
    val failed by remember {
        derivedStateOf {
            statuses.mapNotNull { (id, status) ->
                SmartDownloadRules.failureOf(status, OfflineStore.notAnswering[id], OfflineStore.needsSpace[id])?.let { id to it }
            }
        }
    }
    val evicted by remember { derivedStateOf { SmartDownloads.evicted.toList() } }
    val block = SmartDownloads.block
    val reading = SmartDownloads.waitingForLibrary
    val needsSource = !com.music.spotui.extensions.Extensions.hasDownloadSource()

    ImmersivePage(
        title = stringResource(R.string.settings_smart_downloads_title),
        onBack = { navController.navigateUp() },
    ) {
        immersiveGroup("smart:status", headerRes = R.string.smart_downloads_status_title) {
            row {
                val line = when {
                    queued + running > 0 -> stringResource(R.string.smart_downloads_status_running, running) + " · " +
                        stringResource(R.string.smart_downloads_status_queued, queued)
                    SmartDownloadPref.rules().anyRule && block != RuleBlock.None -> stringResource(blockLine(block))
                    reading -> stringResource(R.string.smart_downloads_reading)
                    else -> stringResource(R.string.smart_downloads_status_idle)
                }
                ImmersiveGroupRow(
                    title = line,
                    detail = if (queued + running == 0 && failed.isEmpty() && evicted.isEmpty() && !reading) {
                        stringResource(R.string.smart_downloads_status_empty)
                    } else null,
                )
            }
            if (needsSource) row {
                ImmersiveGroupRow(
                    title = stringResource(R.string.downloads_need_source), chevron = true,
                    onClick = { navController.navigate(Routes.Extensions.route) },
                )
            }
            for ((id, failure) in failed.take(SHOWN)) row {
                ImmersiveGroupRow(
                    title = OfflineDownloader.requests[id]?.title.orEmpty().ifBlank { id },
                    detail = failureLine(context, failure, id),
                    icon = Icons.Rounded.ErrorOutline,
                    trailing = {
                        ImmersiveButton(
                            text = stringResource(R.string.smart_downloads_retry), filled = false,
                            onClick = { OfflineDownloader.retry(id) },
                        )
                    },
                )
            }
            if (failed.size > SHOWN) row {
                ImmersiveGroupRow(title = stringResource(R.string.smart_downloads_failed_more, failed.size - SHOWN))
            }
            if (evicted.isNotEmpty()) row {
                ImmersiveGroupRow(
                    title = stringResource(
                        R.string.smart_downloads_evicted_title, evicted.size,
                        Formatter.formatShortFileSize(context, evicted.sumOf { it.bytes }),
                    ),
                    detail = evicted.take(SHOWN).joinToString(", ") { it.title.ifBlank { it.trackId } },
                )
            }
        }

        immersiveGroup("smart:rules", headerRes = R.string.smart_downloads_section_rules) {
            row {
                ImmersiveSwitchRow(
                    title = stringResource(R.string.smart_downloads_liked),
                    detail = stringResource(R.string.smart_downloads_liked_detail),
                    checked = SmartDownloadPref.liked, onChecked = { SmartDownloadPref.setLiked(context, it) },
                )
            }
            row {
                ImmersiveSwitchRow(
                    title = stringResource(R.string.smart_downloads_top, SmartDownloadPref.topCount),
                    detail = stringResource(R.string.smart_downloads_top_detail),
                    checked = SmartDownloadPref.top, onChecked = { SmartDownloadPref.setTop(context, it) },
                )
            }
            if (SmartDownloadPref.top) row {
                Choices(SmartDownloadPref.TOP_COUNTS, SmartDownloadPref.topCount, { it.toString() }) {
                    SmartDownloadPref.setTopCount(context, it)
                }
            }
            row {
                ImmersiveSwitchRow(
                    title = stringResource(R.string.smart_downloads_new),
                    detail = stringResource(R.string.smart_downloads_new_detail),
                    checked = SmartDownloadPref.newThisWeek, onChecked = { SmartDownloadPref.setNewThisWeek(context, it) },
                )
            }
        }

        immersiveGroup("smart:when", headerRes = R.string.smart_downloads_section_when) {
            row {
                ImmersiveSwitchRow(
                    title = stringResource(R.string.smart_downloads_wifi),
                    detail = stringResource(R.string.smart_downloads_wifi_detail),
                    checked = SmartDownloadPref.wifiOnly, onChecked = { SmartDownloadPref.setWifiOnly(context, it) },
                )
            }
            row {
                ImmersiveSwitchRow(
                    title = stringResource(R.string.smart_downloads_charging),
                    detail = stringResource(R.string.smart_downloads_charging_detail),
                    checked = SmartDownloadPref.chargingOnly, onChecked = { SmartDownloadPref.setChargingOnly(context, it) },
                )
            }
            row {
                val start = SmartDownloadPref.windowStartMin
                val end = SmartDownloadPref.windowEndMin
                ImmersiveGroupRow(
                    title = stringResource(R.string.smart_downloads_window),
                    detail = if (start == end) stringResource(R.string.smart_downloads_window_detail_any)
                    else stringResource(
                        R.string.smart_downloads_window_detail,
                        PhoneDates.clock(context, start), PhoneDates.clock(context, end),
                    ),
                )
            }
            row {
                TimeRow(stringResource(R.string.browse_window_start), stringResource(R.string.smart_downloads_window_start), SmartDownloadPref.windowStartMin) {
                    SmartDownloadPref.setWindow(context, it, SmartDownloadPref.windowEndMin)
                }
            }
            row {
                TimeRow(stringResource(R.string.browse_window_end), stringResource(R.string.smart_downloads_window_end), SmartDownloadPref.windowEndMin) {
                    SmartDownloadPref.setWindow(context, SmartDownloadPref.windowStartMin, it)
                }
            }
        }

        immersiveGroup("smart:ceiling", headerRes = R.string.smart_downloads_section_ceiling) {
            row {
                ImmersiveGroupRow(
                    title = stringResource(R.string.smart_downloads_ceiling),
                    detail = stringResource(
                        R.string.smart_downloads_ceiling_detail, Formatter.formatShortFileSize(context, OfflineStore.totalBytes()),
                    ),
                )
            }
            row {
                Choices(
                    SmartDownloadPref.CEILINGS_GB, SmartDownloadPref.ceilingGb,
                    { if (it == 0) stringResource(R.string.smart_downloads_ceiling_none) else "$it GB" },
                ) { SmartDownloadPref.setCeilingGb(context, it); SmartDownloads.sweepNow() }
            }
        }

        immersiveBlock("smart:run") { Column {
            ImmersiveButton(
                text = stringResource(R.string.smart_downloads_run), filled = true,
                onClick = { SmartDownloads.runNow() }, modifier = Modifier.fillMaxWidth(),
            )
            Text(
                when {
                    SmartDownloads.lastRunAt <= 0L -> stringResource(R.string.smart_downloads_run_detail)
                    SmartDownloads.lastQueued > 0 ->
                        pluralStringResource(R.plurals.browse_smart_queued, SmartDownloads.lastQueued, SmartDownloads.lastQueued)
                    else -> stringResource(R.string.smart_downloads_run_nothing)
                },
                style = Immersive.Caption.copy(color = Immersive.TextSecondary),
                modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp),
            )
        } }
    }
}

private const val SHOWN = 5

/** One end of the nightly window: its time, moved half an hour at a time by two full-size buttons. */
@Composable
private fun TimeRow(title: String, spoken: String, minutes: Int, onChange: (Int) -> Unit) {
    val context = LocalContext.current
    ImmersiveGroupRow(
        title = title,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ImmersiveCircleButton(
                    Icons.Rounded.Remove, stringResource(R.string.smart_downloads_half_hour_earlier, spoken),
                    onClick = { onChange(minutes - 30) }, size = 48.dp,
                )
                Text(
                    PhoneDates.clock(context, minutes), style = Immersive.Body, textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.widthIn(min = 80.dp).padding(horizontal = 4.dp),
                )
                ImmersiveCircleButton(
                    Icons.Rounded.Add, stringResource(R.string.smart_downloads_half_hour_later, spoken),
                    onClick = { onChange(minutes + 30) }, size = 48.dp,
                )
            }
        },
    )
}

@Composable
private fun <T> Choices(options: List<T>, chosen: T, label: @Composable (T) -> String, onChoose: (T) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        for (option in options) ImmersiveChip(label(option), selected = option == chosen) { onChoose(option) }
    }
}
