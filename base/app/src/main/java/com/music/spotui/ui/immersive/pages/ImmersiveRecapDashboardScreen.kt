/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.LocalFireDepartment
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.Memory
import com.music.spotui.data.local.RecapPeriod
import com.music.spotui.data.local.RecapStats
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.MonthPoster
import com.music.spotui.ui.components.RecapMedia
import com.music.spotui.ui.components.ShareCard
import com.music.spotui.ui.components.safeTopPadding
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveCircleButton
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton
import com.music.spotui.ui.immersive.screens.toHomeSong
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.screens.RecapReel
import com.music.spotui.ui.screens.milestoneLabel
import com.music.spotui.ui.screens.monthName
import com.music.spotui.ui.screens.num
import com.music.spotui.ui.screens.rememberCovers
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The period's figures, the whole record's, and the songs behind the ranked rows (by title and artist). */
private class RecapPage(val stats: RecapStats, val all: RecapStats, val songs: Map<Pair<String, String>, SongsModel>, val withImported: Boolean)

/**
 * Recap 2.0 in the Immersive look: the month (or one gone by), the year and everything kept on this
 * phone, with the reel and the poster. The figures are the Classic page's ([RecapStats]); what is
 * ranked can be opened, and the reel and poster are layers of their own that Back closes first.
 */
@Composable
internal fun ImmersiveRecapDashboardScreen(navController: NavController) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var monthsBack by rememberSaveable { mutableIntStateOf(0) }
    var reel by rememberSaveable { mutableStateOf(false) }
    var poster by rememberSaveable { mutableStateOf(false) }
    val period = when (tab) {
        1 -> RecapPeriod.YEAR
        2 -> RecapPeriod.ALL
        else -> RecapPeriod.MONTH
    }
    // The last figures stay up while another month is counted, so stepping back does not blank the page.
    val page by produceState<RecapPage?>(null, period, monthsBack) {
        value = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val listens = ListenHistory.all()
            val stats = RecapStats.build(listens, period, now, monthsBack)
            val wanted = (stats.topTracks + stats.memories.mapNotNull { it.top }).mapTo(HashSet()) { it.name to it.subtitle }
            val songs = HashMap<Pair<String, String>, SongsModel>()
            for (l in listens) {
                val key = l.title to l.artist
                if (key in wanted && key !in songs) l.toHomeSong()?.let { songs[key] = it }
            }
            RecapPage(stats, if (period == RecapPeriod.ALL) stats else RecapStats.build(listens, RecapPeriod.ALL, now), songs, listens.any { it.imported })
        }
    }
    val stats = page?.stats
    val playTrack: (ListenHistory.Ranked) -> (() -> Unit)? = { r ->
        page?.songs?.get(r.name to r.subtitle)?.let { song ->
            {
                SongPlayer.playSong(song.url, context, songs = listOf(song), alone = true)
                Graph.currentSongState.updateSongState(song.coverUri, song.title, song.singer, true, song.id, 0, song.album)
            }
        }
    }

    ImmersivePage(
        title = stringResource(R.string.recap2_title),
        subtitle = stringResource(R.string.recap2_subtitle),
        onBack = { navController.popBackStack() },
    ) {
        item(key = "recap:period") {
            ImmersiveSegmentedControl(
                options = listOf(
                    stringResource(R.string.recap2_period_month), stringResource(R.string.recap2_period_year), stringResource(R.string.recap2_period_all),
                ),
                selectedIndex = tab,
                onSelect = { tab = it; if (it != 0) monthsBack = 0 },
                modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp),
            )
        }
        if (period == RecapPeriod.MONTH) item(key = "recap:month") { MonthStepper(monthsBack) { monthsBack = it } }
        val now = page
        if (now == null) {
            immersiveSongListSkeleton(count = 6, keyPrefix = "skeleton:recap")
            return@ImmersivePage
        }
        val s = now.stats
        if (now.all.listens == 0) {
            // Nobody's first look should be a page of zeros.
            item(key = "recap:start") {
                ImmersiveMessageState(
                    stringResource(R.string.browse_recap_start),
                    actionLabel = stringResource(R.string.library_empty_find_music),
                    onAction = { navController.navigate(Routes.Search.route) { launchSingleTop = true } },
                )
            }
            immersiveGroup("recap:import") {
                row {
                    ImmersiveGroupRow(
                        title = stringResource(R.string.history_import_title), detail = stringResource(R.string.history_import_detail),
                        chevron = true, onClick = { navController.navigate(com.music.spotui.ui.navigation.YourHistoryRoute.route) },
                    )
                }
            }
            return@ImmersivePage
        }
        item(key = "recap:totals") { Totals(s) }
        item(key = "recap:streak") { StreakCard(s) }
        if (s.listens > 0) immersiveGroup("recap:share") {
            row {
                ImmersiveGroupRow(
                    title = stringResource(R.string.recap2_open_reel), detail = stringResource(R.string.recap2_open_reel_detail),
                    icon = Icons.Rounded.AutoAwesome, chevron = true, onClick = { reel = true },
                )
            }
            if (s.period == RecapPeriod.MONTH) row {
                ImmersiveGroupRow(
                    title = stringResource(R.string.recap2_open_poster), detail = stringResource(R.string.recap2_open_poster_detail),
                    icon = Icons.Rounded.Image, chevron = true, onClick = { poster = true },
                )
            }
        } else item(key = "recap:empty") { ImmersiveMessageState(stringResource(R.string.recap2_empty)) }
        ranked("tracks", s.topTracks, R.string.recap2_top_tracks, round = false, open = playTrack)
        ranked("artists", s.topArtists, R.string.recap2_top_artists, round = true) { r -> { navController.navigate(artistRoute(r.name, "")) } }
        ranked("albums", s.topAlbums, R.string.recap2_top_albums, round = false) { r -> { navController.navigate(albumRoute(r.name, r.subtitle, "")) } }
        if (s.memories.isNotEmpty()) {
            item(key = "recap:memories") { SectionHeader(stringResource(R.string.recap2_on_this_day)) }
            items(s.memories, key = { "recap:memory:${it.monthsAgo}" }) { m -> MemoryRow(m, m.top?.let(playTrack)) }
        }
        item(key = "recap:note") { About(s, now.all, now.withImported) }
        if (!now.withImported) immersiveGroup("recap:import") {
            row {
                ImmersiveGroupRow(
                    title = stringResource(R.string.history_import_title), detail = stringResource(R.string.history_import_detail),
                    chevron = true, onClick = { navController.navigate(com.music.spotui.ui.navigation.YourHistoryRoute.route) },
                )
            }
        }
    }

    if (reel && stats != null && stats.listens > 0) FullScreenLayer(onClose = { reel = false }) {
        RecapReel(stats, rememberCovers(stats), onClose = { reel = false }, story = true)
    }
    if (poster && stats != null && stats.period == RecapPeriod.MONTH) FullScreenLayer(onClose = { poster = false }) {
        PosterLayer(stats) { poster = false }
    }
}

/** A window of its own over the page and the floating bars: Back (the gesture too) closes it, never the page. */
@Composable
private fun FullScreenLayer(onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize()) { content() }
    }
}

@Composable
private fun MonthStepper(monthsBack: Int, onStep: (Int) -> Unit) {
    val label = remember(monthsBack) {
        val cal = java.util.Calendar.getInstance().apply { set(java.util.Calendar.DAY_OF_MONTH, 1); add(java.util.Calendar.MONTH, monthsBack) }
        monthName(cal.timeInMillis) + " " + cal.get(java.util.Calendar.YEAR)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 4.dp)) {
        ImmersiveCircleButton(
            Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.recap2_previous_month),
            onClick = { onStep(monthsBack - 1) }, tint = Immersive.Text, size = 48.dp,
        )
        Text(label, style = Immersive.Headline, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        // Its place is kept on the current month, so the name does not move.
        if (monthsBack < 0) ImmersiveCircleButton(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.recap2_next_month),
            onClick = { onStep((monthsBack + 1).coerceAtMost(0)) }, tint = Immersive.Text, size = 48.dp,
        ) else Box(Modifier.size(48.dp))
    }
}

@Composable
private fun Totals(stats: RecapStats) {
    Column(Modifier.padding(horizontal = Immersive.Gutter).padding(top = 14.dp, bottom = 6.dp)) {
        Text(
            num(stats.minutes),
            style = Immersive.LargeTitle.copy(fontSize = 64.sp, lineHeight = 70.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(stringResource(R.string.recap2_minutes_unit), style = Immersive.Headline.copy(color = Immersive.AccentInk))
        Text(
            listOf(
                pluralStringResource(R.plurals.browse_listens, stats.listens, stats.listens),
                pluralStringResource(R.plurals.browse_days, stats.days, stats.days),
                pluralStringResource(R.plurals.browse_songs, stats.uniqueTracks, stats.uniqueTracks),
            ).joinToString(" · "),
            style = Immersive.Subhead, modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun StreakCard(stats: RecapStats) {
    val streak = stats.streak
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 8.dp)
            .clip(Immersive.Card).background(Immersive.Raised).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, tint = Immersive.AccentInk, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.recap2_streak), style = Immersive.Subhead, modifier = Modifier.padding(start = 8.dp))
        }
        Text(
            if (streak.current > 0) pluralStringResource(R.plurals.browse_streak_days, streak.current, streak.current)
            else stringResource(R.string.recap2_streak_none),
            style = Immersive.Headline, modifier = Modifier.padding(top = 8.dp),
        )
        if (streak.longest > 0) Text(
            pluralStringResource(R.plurals.browse_longest_run, streak.longest, streak.longest),
            style = Immersive.Subhead, modifier = Modifier.padding(top = 4.dp),
        )
        Text(stringResource(R.string.recap2_streak_freeze), style = Immersive.Caption, modifier = Modifier.padding(top = 6.dp))
        stats.milestone?.let { milestone ->
            Box(Modifier.padding(vertical = 14.dp).fillMaxWidth().height(0.5.dp).background(Immersive.Separator))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = Immersive.AccentInk, modifier = Modifier.size(20.dp))
                Column(Modifier.padding(start = 8.dp)) {
                    Text(milestoneLabel(milestone), style = Immersive.BodyStrong)
                    stats.nextMilestone?.let {
                        Text(stringResource(R.string.recap2_next_milestone, milestoneLabel(it)), style = Immersive.Caption)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.ranked(
    key: String,
    list: List<ListenHistory.Ranked>,
    title: Int,
    round: Boolean,
    /** What a row opens; a null answer leaves it to be read only (a local file has no page). */
    open: (ListenHistory.Ranked) -> (() -> Unit)?,
) {
    if (list.isEmpty()) return
    item(key = "recap:$key") { SectionHeader(stringResource(title)) }
    itemsIndexed(list, key = { i, _ -> "recap:$key:$i" }, contentType = { _, _ -> "ranked" }) { i, r ->
        RankedRow("${i + 1}  ${r.name}", listOf(r.subtitle, pluralStringResource(R.plurals.browse_plays, r.count, r.count)), r, round, open(r))
    }
}

@Composable
private fun RankedRow(title: String, under: List<String>, item: ListenHistory.Ranked, round: Boolean, onClick: (() -> Unit)?) {
    val minutes: @Composable () -> Unit = {
        Text(stringResource(R.string.recap2_minutes_short, num(item.minutes)), style = Immersive.Caption, modifier = Modifier.padding(start = 8.dp))
    }
    val subtitle = under.filter { it.isNotBlank() }.joinToString(" · ")
    if (onClick != null) ImmersiveListRow(title = title, subtitle = subtitle, imageUrl = item.cover, round = round, onClick = onClick, trailing = minutes)
    else ReadOnlyRow(title, subtitle, item.cover, round, minutes)
}

/** A row that opens nothing, and so does not press like one that does. */
@Composable
internal fun ReadOnlyRow(title: String, subtitle: String, cover: String, round: Boolean, trailing: (@Composable () -> Unit)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = Immersive.Gutter, vertical = 4.dp),
    ) {
        com.music.spotui.ui.immersive.components.ImmersiveCover(
            cover, Modifier.size(52.dp),
            if (round) androidx.compose.foundation.shape.CircleShape else Immersive.CoverSmall,
        )
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, style = Immersive.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, style = Immersive.Subhead, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

@Composable
private fun MemoryRow(memory: Memory, onClick: (() -> Unit)?) {
    val top = memory.top ?: return
    val whenLabel = stringResource(if (memory.monthsAgo >= 12) R.string.recap2_year_ago else R.string.recap2_month_ago)
    RankedRow(top.name, listOf(whenLabel, top.subtitle), top, round = false, onClick = onClick)
}

/** What these figures count, where they stop, and how far back the record goes. */
@Composable
private fun About(stats: RecapStats, all: RecapStats, withImported: Boolean) {
    Column(
        Modifier.padding(horizontal = Immersive.Gutter).padding(top = 22.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val note = Immersive.Caption.copy(color = Immersive.TextTertiary)
        Text(stringResource(R.string.recap2_account_title), style = Immersive.BodyStrong, modifier = Modifier.semantics { heading() })
        Text(stringResource(if (withImported) R.string.history_recap_note_imported else R.string.recap2_account_note), style = note)
        stats.firstListenMs?.let { first ->
            val date = remember(first) { android.text.format.DateFormat.getMediumDateFormat(Graph.app).format(Date(first)) }
            Text(stringResource(R.string.recap2_account_since, date), style = note)
        }
        if (stats.offlineListens > 0) Text(pluralStringResource(R.plurals.browse_offline_listens, stats.offlineListens, stats.offlineListens), style = note)
        if (stats.unknownNetwork > 0) Text(pluralStringResource(R.plurals.browse_unknown_listens, stats.unknownNetwork, stats.unknownNetwork), style = note)
        if (stats.period != RecapPeriod.ALL) Text(
            stringResource(R.string.recap2_all_time) + ": " + pluralStringResource(R.plurals.browse_listens, all.listens, all.listens) +
                " · " + stringResource(R.string.recap2_minutes_short, num(all.minutes)),
            style = note,
        )
    }
}

/** The month as a poster, at its own 4:5, with Save and Share. */
@Composable
private fun PosterLayer(stats: RecapStats, onClose: () -> Unit) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    val poster by produceState<Bitmap?>(null, stats) {
        value = withContext(Dispatchers.IO) { runCatching { MonthPoster.bitmap(stats) }.getOrNull() }
    }
    val name = "spotless_poster_${stats.year}_${(stats.month ?: 0).toString().padStart(2, '0')}.png"
    // The app's own message card is behind this window, so what happened is said here.
    var said by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().background(Immersive.Page).safeTopPadding().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 8.dp)) {
            Text(stringResource(R.string.recap2_open_poster), style = Immersive.Title, modifier = Modifier.weight(1f))
            ImmersiveCircleButton(Icons.Rounded.Close, stringResource(R.string.bottom_actions_close), onClick = onClose, tint = Immersive.Text, size = 48.dp)
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = Immersive.Gutter), contentAlignment = Alignment.Center) {
            val bitmap = poster
            if (bitmap == null) Text(stringResource(R.string.recap2_reel_preparing), style = Immersive.Subhead)
            else Image(
                bitmap = bitmap.asImageBitmap(), contentDescription = stringResource(R.string.recap2_open_poster),
                contentScale = ContentScale.Fit, modifier = Modifier.aspectRatio(4f / 5f).clip(Immersive.CoverLarge),
            )
        }
        said?.let {
            Text(stringResource(it), style = Immersive.Subhead, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(top = 10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 16.dp)) {
            ImmersiveButton(
                stringResource(R.string.recap2_reel_save_image), icon = Icons.Rounded.Download, enabled = poster != null, modifier = Modifier.weight(1f),
                onClick = {
                    poster?.let { bitmap ->
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { RecapMedia.saveImage(context, bitmap, name) }
                            said = if (ok) R.string.recap2_reel_saved else R.string.recap2_reel_save_failed
                        }
                    }
                },
            )
            ImmersiveButton(
                stringResource(R.string.recap2_reel_share), icon = Icons.Rounded.IosShare, filled = true, enabled = poster != null, modifier = Modifier.weight(1f),
                onClick = {
                    poster?.let { bitmap ->
                        scope.launch {
                            val file = withContext(Dispatchers.IO) { runCatching { ShareCard.write(context, bitmap, name) }.getOrNull() }
                            if (file == null) said = R.string.recap2_reel_share_failed
                            else ShareCard.handOff(context, file, resources.getString(R.string.recap2_poster_chooser))
                        }
                    }
                },
            )
        }
    }
}
