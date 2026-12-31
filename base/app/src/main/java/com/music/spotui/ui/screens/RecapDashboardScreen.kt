package com.music.spotui.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.RecapPeriod
import com.music.spotui.data.local.RecapStats
import com.music.spotui.ui.components.MonthPoster
import com.music.spotui.ui.components.RecapMedia
import com.music.spotui.ui.components.ShareCard
import com.music.spotui.ui.components.wideClickable
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Recap 2.0: the month (or a month gone by), the year and everything kept on this phone, each with
 * its own figures — the minutes, the streak and its forgiven day, the round numbers reached, what
 * was playing a year ago — and the two things worth sending to someone: the reel and the poster.
 *
 * Everything here is counted from [ListenHistory] alone. Spotify is never asked, and the page says
 * in one line where its numbers stop.
 */
@Composable
fun RecapDashboardScreen(navController: NavController) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var monthsBack by rememberSaveable { mutableIntStateOf(0) }
    var reel by remember { mutableStateOf(false) }
    var poster by remember { mutableStateOf(false) }
    val period = when (tab) {
        1 -> RecapPeriod.YEAR
        2 -> RecapPeriod.ALL
        else -> RecapPeriod.MONTH
    }
    val loaded by produceState<Loaded?>(null, period, monthsBack) {
        value = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val listens = ListenHistory.all()
            Loaded(
                RecapStats.build(listens, period, now, monthsBack),
                if (period == RecapPeriod.ALL) null else RecapStats.build(listens, RecapPeriod.ALL, now),
            )
        }
    }
    val stats = loaded?.stats
    Column(Modifier.fillMaxSize().background(AppBackground).safeTopPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(8.dp, 12.dp, 16.dp, 4.dp)) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.accessibility_navigate_back),
                tint = AppText,
                modifier = Modifier.wideClickable(horizontal = 8.dp, vertical = 10.dp) { navController.popBackStack() }.size(40.dp).padding(8.dp),
            )
            Column(Modifier.padding(start = 6.dp)) {
                Text(stringResource(R.string.recap2_title), fontWeight = FontWeight.Bold, color = AppText, fontSize = 22.sp, maxLines = 1)
                Text(stringResource(R.string.recap2_subtitle), color = AppMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.recap2_period_month, R.string.recap2_period_year, R.string.recap2_period_all).forEachIndexed { i, label ->
                StatsChip(stringResource(label), i == tab) {
                    tab = i
                    if (i != 0) monthsBack = 0
                }
            }
        }
        if (period == RecapPeriod.MONTH) MonthStepper(monthsBack) { monthsBack = it }
        LazyColumn(contentPadding = PaddingValues(bottom = com.music.spotui.ui.components.bottomBarsSpace())) {
            when (val s = stats) {
                null -> item { com.music.spotui.ui.components.SkeletonList(count = 5) }
                else -> {
                    item { Totals(s) }
                    item { StreakCard(s) }
                    if (s.milestone != null) item { MilestoneRow(s) }
                    item {
                        ReelEntry(stringResource(R.string.recap2_open_reel), stringResource(R.string.recap2_open_reel_detail), Icons.Filled.Movie) {
                            reel = true
                        }
                    }
                    if (s.period == RecapPeriod.MONTH) item {
                        ReelEntry(stringResource(R.string.recap2_open_poster), stringResource(R.string.recap2_open_poster_detail), Icons.Filled.Image) {
                            poster = true
                        }
                    }
                    if (s.listens == 0) item {
                        Text(stringResource(R.string.recap2_empty), color = AppMuted, fontSize = 14.sp, modifier = Modifier.padding(16.dp, 8.dp))
                    }
                    ranked(s.topTracks, R.string.recap2_top_tracks)
                    ranked(s.topArtists, R.string.recap2_top_artists)
                    ranked(s.topAlbums, R.string.recap2_top_albums)
                    if (s.memories.isNotEmpty()) {
                        item { Section(stringResource(R.string.recap2_on_this_day), Icons.Filled.History) }
                        items(s.memories, key = { "memory:${it.monthsAgo}" }) { MemoryRow(it) }
                    }
                    loaded?.all?.let { all -> item { AllTimeStrip(all) } }
                    item { Honest(s) }
                }
            }
        }
    }
    if (reel && stats != null) {
        val covers = rememberCovers(stats)
        RecapReel(stats, covers, onClose = { reel = false })
    }
    if (poster && stats != null) PosterSheet(stats) { poster = false }
}

/** The page's figures, twice over: the period's, and the whole record's for the strip at the end. */
private data class Loaded(val stats: RecapStats, val all: RecapStats?)

@Composable
private fun MonthStepper(monthsBack: Int, onStep: (Int) -> Unit) {
    val local = java.util.Calendar.getInstance()
    val label = statsLabel(monthsBack, local)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)) {
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = stringResource(R.string.recap2_previous_month),
            tint = AppText,
            modifier = Modifier.size(40.dp).clip(CircleShape).clickable { onStep(monthsBack - 1) }.padding(8.dp),
        )
        Text(label, color = AppText, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = stringResource(R.string.recap2_next_month),
            tint = if (monthsBack < 0) AppText else AppMuted.copy(alpha = 0.35f),
            modifier = Modifier.size(40.dp).clip(CircleShape)
                .clickable(enabled = monthsBack < 0) { onStep((monthsBack + 1).coerceAtMost(0)) }.padding(8.dp),
        )
    }
}

private fun statsLabel(monthsBack: Int, calendar: java.util.Calendar): String {
    val cal = (calendar.clone() as java.util.Calendar).apply { add(java.util.Calendar.MONTH, monthsBack) }
    val month = SimpleDateFormat("LLLL", Locale.getDefault()).format(Date(cal.timeInMillis))
    return "$month ${cal.get(java.util.Calendar.YEAR)}"
}

@Composable
private fun Totals(stats: RecapStats) {
    Column(Modifier.padding(16.dp, 10.dp, 16.dp, 4.dp)) {
        Text(num(stats.minutes), color = AppText, fontSize = 56.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(stringResource(R.string.recap2_minutes_unit), color = AppAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile(stringResource(R.string.recap2_listens, stats.listens), Modifier.weight(1f))
            StatTile(stringResource(R.string.recap2_days, stats.days), Modifier.weight(1f))
            StatTile(stringResource(R.string.recap2_tracks, stats.uniqueTracks), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatTile(text: String, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(tone(0xFF1C1C1C)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(text, color = AppText, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StreakCard(stats: RecapStats) {
    val streak = stats.streak
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(tone(0xFF1C1C1C)).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LocalFireDepartment, contentDescription = null, tint = AppAccent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.recap2_streak), color = AppMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (streak.current > 0) stringResource(R.string.recap2_streak_current, streak.current)
            else stringResource(R.string.recap2_streak_none),
            color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2,
        )
        if (streak.longest > 0) {
            Text(stringResource(R.string.recap2_streak_longest, streak.longest), color = AppMuted, fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp))
        }
        Text(stringResource(R.string.recap2_streak_freeze), color = AppMuted.copy(alpha = 0.8f), fontSize = 12.sp,
            modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun MilestoneRow(stats: RecapStats) {
    val milestone = stats.milestone ?: return
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(AppAccent.copy(alpha = 0.14f)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = AppAccent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(milestoneLabel(milestone), color = AppText, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        }
        stats.nextMilestone?.let {
            Text(stringResource(R.string.recap2_next_milestone, milestoneLabel(it)), color = AppMuted, fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp, start = 28.dp))
        }
    }
}

@Composable
private fun ReelEntry(title: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 6.dp).clip(RoundedCornerShape(12.dp))
            .background(tone(0xFF1E1E1E)).clickable(onClick = onClick).padding(14.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(AppAccent.copy(alpha = 0.16f))) {
            Icon(icon, contentDescription = null, tint = AppAccent, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, color = AppText, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(detail, color = AppMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AppMuted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Section(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 6.dp)) {
        Icon(icon, contentDescription = null, tint = AppAccent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.ranked(list: List<ListenHistory.Ranked>, title: Int) {
    if (list.isEmpty()) return
    item(key = "ranked:${title}") { Section(stringResource(title), Icons.Filled.Album) }
    itemsIndexed(list, key = { _, r -> "ranked:${title}:${r.name}" }) { i, r -> RankedRow(i, r) }
}

@Composable
private fun RankedRow(rank: Int, item: ListenHistory.Ranked) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("${rank + 1}", color = AppMuted, fontSize = 15.sp, modifier = Modifier.width(24.dp))
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(item.name, color = AppText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val under = listOf(item.subtitle, stringResource(R.string.recap2_plays, item.count)).filter { it.isNotBlank() }.joinToString(" · ")
            Text(under, color = AppMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        Text(stringResource(R.string.recap2_minutes_short, num(item.minutes)), color = AppMuted, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun MemoryRow(memory: com.music.spotui.data.local.Memory) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(if (memory.monthsAgo >= 12) R.string.recap2_year_ago else R.string.recap2_month_ago),
                color = AppAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            )
            Text(memory.top?.name ?: "", color = AppText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp))
            Text(memory.top?.subtitle ?: "", color = AppMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(stringResource(R.string.recap2_memory_detail, memory.minutes, memory.listens), color = AppMuted, fontSize = 12.sp, maxLines = 1)
    }
}

/** The whole record in one line, so a month is never read as if it were everything. */
@Composable
private fun AllTimeStrip(all: RecapStats) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(16.dp, 14.dp, 16.dp, 0.dp)) {
        Text(
            stringResource(R.string.recap2_listens, all.listens) + " · " + stringResource(R.string.recap2_minutes_short, num(all.minutes)),
            color = AppMuted, fontSize = 12.sp,
        )
    }
}

/**
 * The one honest line: what these figures count, where they stop, and how far back the record goes.
 * Nothing on this page can see a play made in someone else's app.
 */
@Composable
private fun Honest(stats: RecapStats) {
    Column(Modifier.padding(16.dp, 18.dp, 16.dp, 24.dp)) {
        Text(stringResource(R.string.recap2_account_title), color = AppText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.recap2_account_note), color = AppMuted, fontSize = 12.sp, lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp))
        stats.firstListenMs?.let {
            Text(stringResource(R.string.recap2_account_since, date(it)), color = AppMuted, fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp))
        }
        if (stats.offlineListens > 0) {
            Text(stringResource(R.string.recap2_account_offline, stats.offlineListens), color = AppMuted, fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp))
        }
        if (stats.unknownNetwork > 0) {
            Text(stringResource(R.string.recap2_account_unknown, stats.unknownNetwork), color = AppMuted, fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

private fun date(ms: Long): String =
    runCatching { android.text.format.DateFormat.getMediumDateFormat(com.music.spotui.di.Graph.app).format(Date(ms)) }.getOrDefault("")

/** The month as a poster, drawn on the phone: shown at its own 4:5 and handed out as an image. */
@Composable
private fun PosterSheet(stats: RecapStats, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val poster by produceState<Bitmap?>(null, stats) {
        value = withContext(Dispatchers.IO) { runCatching { MonthPoster.bitmap(stats) }.getOrNull() }
    }
    Column(Modifier.fillMaxSize().background(AppBackground).safeTopPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.recap2_reel_close), tint = AppText,
                modifier = Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose).padding(8.dp))
            Text(stringResource(R.string.recap2_open_poster), color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 8.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            val bitmap = poster
            if (bitmap == null) Text(stringResource(R.string.recap2_reel_preparing), color = AppMuted, fontSize = 14.sp)
            else Image(bitmap = bitmap.asImageBitmap(), contentDescription = stringResource(R.string.recap2_open_poster),
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().aspectRatio(4f / 5f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(18.dp)) {
            PosterAction(stringResource(R.string.recap2_reel_save_image), Icons.Filled.Download, Modifier.weight(1f)) {
                val bitmap = poster ?: return@PosterAction
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        RecapMedia.saveImage(context, bitmap, "spotless_poster_${stats.year}_${(stats.month ?: 0).toString().padStart(2, '0')}.png")
                    }
                    Toast.makeText(
                        context,
                        context.getString(if (ok) R.string.recap2_reel_saved else R.string.recap2_reel_save_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            PosterAction(stringResource(R.string.recap2_reel_share), Icons.Filled.Share, Modifier.weight(1f)) {
                val bitmap = poster ?: return@PosterAction
                scope.launch {
                    val file = withContext(Dispatchers.IO) {
                        runCatching { ShareCard.write(context, bitmap, "spotless_poster.png") }.getOrNull()
                    }
                    if (file == null) Toast.makeText(context, context.getString(R.string.recap2_reel_share_failed), Toast.LENGTH_SHORT).show()
                    else ShareCard.handOff(context, file, context.getString(R.string.recap2_poster_chooser))
                }
            }
        }
    }
}

@Composable
private fun PosterAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier.clip(RoundedCornerShape(50)).background(tone(0xFF2A2A2A)).clickable(onClick = onClick).padding(vertical = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = AppText, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = AppText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}
