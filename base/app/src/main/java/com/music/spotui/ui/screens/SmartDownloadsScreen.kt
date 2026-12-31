package com.music.spotui.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.offline.DownloadFailure
import com.music.spotui.data.offline.OfflineDownloader
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.offline.RuleBlock
import com.music.spotui.data.offline.SmartDownloadRules
import com.music.spotui.data.offline.SmartDownloads
import com.music.spotui.data.preferences.SmartDownloadPref
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import java.util.Locale

/**
 * Settings > Smart downloads: the rules that keep songs on this phone without a tap (see
 * [SmartDownloadRules]), when they may run, the ceiling on what they take, and a card saying what
 * the downloader is doing — queued, downloading, failed and why, and what the ceiling dropped.
 */
@Composable
fun SmartDownloadsScreen(navController: NavController) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(AppBackground).safeTopPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clickable { navController.popBackStack() }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.accessibility_navigate_back), tint = AppText)
            }
            Text(stringResource(R.string.settings_smart_downloads_title), color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item { SmartDownloadStatusCard(navController) }

            item { Section(R.string.smart_downloads_section_rules) }
            item {
                OptionRow(
                    stringResource(R.string.smart_downloads_liked),
                    stringResource(R.string.smart_downloads_liked_detail),
                    SmartDownloadPref.liked,
                ) { SmartDownloadPref.setLiked(context, it) }
            }
            item {
                OptionRow(
                    stringResource(R.string.smart_downloads_top, SmartDownloadPref.topCount),
                    stringResource(R.string.smart_downloads_top_detail),
                    SmartDownloadPref.top,
                ) { SmartDownloadPref.setTop(context, it) }
            }
            if (SmartDownloadPref.top) item {
                Chips(
                    choice = SmartDownloadPref.topCount,
                    options = SmartDownloadPref.TOP_COUNTS,
                    label = { it.toString() },
                ) { SmartDownloadPref.setTopCount(context, it) }
            }
            item {
                OptionRow(
                    stringResource(R.string.smart_downloads_new),
                    stringResource(R.string.smart_downloads_new_detail),
                    SmartDownloadPref.newThisWeek,
                ) { SmartDownloadPref.setNewThisWeek(context, it) }
            }

            item { Section(R.string.smart_downloads_section_when) }
            item {
                OptionRow(
                    stringResource(R.string.smart_downloads_wifi),
                    stringResource(R.string.smart_downloads_wifi_detail),
                    SmartDownloadPref.wifiOnly,
                ) { SmartDownloadPref.setWifiOnly(context, it) }
            }
            item {
                OptionRow(
                    stringResource(R.string.smart_downloads_charging),
                    stringResource(R.string.smart_downloads_charging_detail),
                    SmartDownloadPref.chargingOnly,
                ) { SmartDownloadPref.setChargingOnly(context, it) }
            }
            item { WindowRows() }

            item { Section(R.string.smart_downloads_section_ceiling) }
            item { CeilingRows() }

            item { RunNowRow() }
        }
    }
}

/** Queued, downloading, failed (with the reason) and what the ceiling dropped, over the rules. */
@Composable
private fun SmartDownloadStatusCard(navController: NavController) {
    val context = LocalContext.current
    val statuses by remember { derivedStateOf { OfflineStore.status.toMap() } }
    val queued by remember { derivedStateOf { statuses.count { it.value == OfflineStatus.Queued } } }
    val running by remember { derivedStateOf { statuses.count { it.value is OfflineStatus.Downloading } } }
    val failed by remember {
        derivedStateOf {
            statuses.filter { (id, s) ->
                SmartDownloadRules.failureOf(s, OfflineStore.notAnswering[id], OfflineStore.needsSpace[id]) != null
            }
        }
    }
    val evicted by remember { derivedStateOf { SmartDownloads.evicted.toList() } }
    val block = SmartDownloads.block
    val reading = SmartDownloads.waitingForLibrary

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(12.dp)).background(tone(0xFF242424)).padding(14.dp),
    ) {
        Text(stringResource(R.string.smart_downloads_status_title), color = AppText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        val counts = when {
            queued + running > 0 -> listOf(
                stringResource(R.string.smart_downloads_status_running, running),
                stringResource(R.string.smart_downloads_status_queued, queued),
            ).joinToString(" · ")
            SmartDownloadPref.rules().anyRule && block != RuleBlock.None -> stringResource(blockLine(block))
            reading -> stringResource(R.string.smart_downloads_reading)
            else -> stringResource(R.string.smart_downloads_status_idle)
        }
        Text(counts, color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        if (!com.music.spotui.extensions.Extensions.hasDownloadSource()) Text(
            stringResource(R.string.downloads_need_source), color = AppText, fontSize = 12.sp,
            modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .background(tone(0xFF2A2A2A))
                .pressable(0.98f) { navController.navigate(com.music.spotui.ui.navigation.Routes.Extensions.route) }
                .padding(10.dp),
        )
        for ((id, status) in failed.entries.take(5)) {
            val failure = SmartDownloadRules.failureOf(status, OfflineStore.notAnswering[id], OfflineStore.needsSpace[id]) ?: continue
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        OfflineDownloader.requests[id]?.title.orEmpty().ifBlank { id },
                        color = AppText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(failureLine(context, failure, id), color = AppMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.smart_downloads_retry), color = AppAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).pressable(0.94f) { OfflineDownloader.retry(id) }.padding(8.dp),
                )
            }
        }
        if (failed.size > 5) Text(
            stringResource(R.string.smart_downloads_failed_more, failed.size - 5),
            color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
        )
        if (evicted.isNotEmpty()) {
            Text(
                stringResource(R.string.smart_downloads_evicted_title, evicted.size, Formatter.formatShortFileSize(context, evicted.sumOf { it.bytes })),
                color = AppText, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp),
            )
            for (e in evicted.take(5)) Text(
                e.title.ifBlank { e.trackId }, color = AppMuted, fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (queued + running == 0 && failed.isEmpty() && evicted.isEmpty() && !reading) Text(
            stringResource(R.string.smart_downloads_status_empty),
            color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
        )
    }
}

internal fun blockLine(block: RuleBlock): Int = when (block) {
    RuleBlock.Wifi -> R.string.smart_downloads_block_wifi
    RuleBlock.Charging -> R.string.smart_downloads_block_charging
    RuleBlock.Window -> R.string.smart_downloads_block_window
    RuleBlock.None -> R.string.smart_downloads_status_idle
}

/** The failure in a line: what went wrong, as the downloader recorded it. */
internal fun failureLine(context: android.content.Context, failure: DownloadFailure, id: String): String = when (failure) {
    DownloadFailure.Unavailable -> context.getString(R.string.smart_downloads_failure_unavailable)
    DownloadFailure.NotAnswering -> context.getString(
        R.string.smart_downloads_failure_source, OfflineStore.notAnswering[id].orEmpty(),
    )
    DownloadFailure.NeedsRoom -> context.getString(
        R.string.download_needs_space, Formatter.formatShortFileSize(context, OfflineStore.needsSpace[id] ?: 0L),
    )
    DownloadFailure.Error -> context.getString(R.string.smart_downloads_failure_error)
}

/** The nightly window: two ends, moved half an hour at a time (crossing midnight is allowed). */
@Composable
private fun WindowRows() {
    val context = LocalContext.current
    val start = SmartDownloadPref.windowStartMin
    val end = SmartDownloadPref.windowEndMin
    val any = start == end
    val detail = if (any) stringResource(R.string.smart_downloads_window_detail_any)
    else stringResource(R.string.smart_downloads_window_detail, clock(start), clock(end))
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(stringResource(R.string.smart_downloads_window), color = AppText, fontSize = 16.sp)
        Text(detail, color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            TimeStepper(stringResource(R.string.smart_downloads_window_start), start) {
                SmartDownloadPref.setWindow(context, it, end)
            }
            TimeStepper(stringResource(R.string.smart_downloads_window_end), end) {
                SmartDownloadPref.setWindow(context, start, it)
            }
        }
    }
}

@Composable
private fun TimeStepper(label: String, minutes: Int, onChange: (Int) -> Unit) {
    val step = 30
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(tone(0xFF2A2A2A)).padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Box(Modifier.size(34.dp).pressable(0.9f) { onChange(minutes - step) }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Remove, stringResource(R.string.smart_downloads_half_hour_earlier, label), tint = AppText, modifier = Modifier.size(16.dp))
        }
        Text(clock(minutes), color = AppText, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 2.dp))
        Box(Modifier.size(34.dp).pressable(0.9f) { onChange(minutes + step) }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Add, stringResource(R.string.smart_downloads_half_hour_later, label), tint = AppText, modifier = Modifier.size(16.dp))
        }
    }
}

private fun clock(minutes: Int): String {
    val m = ((minutes % (24 * 60)) + 24 * 60) % (24 * 60)
    return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
}

@Composable
private fun CeilingRows() {
    val context = LocalContext.current
    val used = OfflineStore.totalBytes()
    val chosen = SmartDownloadPref.ceilingGb
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(stringResource(R.string.smart_downloads_ceiling), color = AppText, fontSize = 16.sp)
        Text(
            stringResource(R.string.smart_downloads_ceiling_detail, Formatter.formatShortFileSize(context, used)),
            color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
        )
        Chips(
            choice = chosen,
            options = SmartDownloadPref.CEILINGS_GB,
            label = { if (it == 0) stringResource(R.string.smart_downloads_ceiling_none) else "$it GB" },
        ) { SmartDownloadPref.setCeilingGb(context, it); SmartDownloads.sweepNow() }
    }
}

@Composable
private fun RunNowRow() {
    val at = SmartDownloads.lastRunAt
    val queued = SmartDownloads.lastQueued
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(
            stringResource(R.string.smart_downloads_run), color = AppText, fontSize = 16.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(tone(0xFF2A2A2A))
                .pressable(0.96f) { SmartDownloads.runNow() }
                .padding(horizontal = 14.dp, vertical = 12.dp).fillMaxWidth(),
        )
        Text(stringResource(R.string.smart_downloads_run_detail), color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        if (at > 0L) Text(
            if (queued > 0) stringResource(R.string.smart_downloads_run_queued, queued) else stringResource(R.string.smart_downloads_run_nothing),
            color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** One row of choices, the chosen one in the accent colour. */
@Composable
private fun <T> Chips(choice: T, options: List<T>, label: @Composable (T) -> String, onChoose: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp)) {
        for (option in options) {
            val selected = option == choice
            Text(
                label(option), color = if (selected) Color.Black else AppText, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(50))
                    .background(if (selected) AppAccent else tone(0xFF2A2A2A))
                    .pressable(0.95f) { onChoose(option) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}
