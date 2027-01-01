package com.music.spotui.ui.immersive.pages

import com.music.spotui.ui.immersive.components.rememberKept
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.navigation.NavController
import app.myspoti.api.TopContent
import app.myspoti.api.best
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.api.TopStats
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.PhoneDates
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.ImmersiveShelfCard
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.motion.immersiveItemPlacement
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.screens.ReleaseTile
import com.music.spotui.ui.screens.route
import com.music.spotui.ui.screens.rangeLabels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The pages of the Discover group in the Immersive look: new releases, saved episodes and the
// listening recap. They read the same sources as the Classic ones in DiscoverScreens.kt and
// StatsScreens.kt (the web API's what's-new, the saved episodes, ListenHistory, TopStats).

/** "New releases": what the followed artists just released, then the latest albums Spotify features. */
@Composable
fun ImmersiveNewReleasesScreen(navController: NavController) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val offline = com.music.spotui.data.Connection.offline
    var attempt by remember { mutableIntStateOf(0) }
    // A page that could not be read says so, with a Retry; it is not a page with nothing new.
    // What was read is kept while the page is on the back stack, for its rows and its place on Back.
    var followedFailed by remember { mutableStateOf(false) }
    var latestFailed by remember { mutableStateOf(false) }
    val followedKept = rememberKept("releases:followed") { mutableStateOf<List<ReleaseTile>?>(null) }
    val followed by produceState(followedKept.value, attempt, offline) {
        if (value.isNullOrEmpty()) value = null
        val read = runCatching {
            MyspotiRuntime.api.home.whatsNew(0, 50).items.map { a ->
                ReleaseTile(a.uri.substringAfterLast(':'), a.name, a.artists.joinToString(", ") { it.name },
                    a.images.best(300)?.url.orEmpty(), listOfNotNull(releaseType(context, a.type), a.releaseDate?.take(10)?.let(PhoneDates::release)).joinToString(" • "),
                    a.uri.split(':').getOrElse(1) { "album" })
            }
        }
        followedFailed = read.isFailure && value.isNullOrEmpty()
        value = read.getOrNull() ?: value ?: emptyList()
        followedKept.value = value
    }
    val latestKept = rememberKept("releases:latest") { mutableStateOf<List<ReleaseTile>?>(null) }
    val latest by produceState(latestKept.value, attempt, offline) {
        if (value.isNullOrEmpty()) value = null
        val read = runCatching {
            Graph.api.newReleases().map { ReleaseTile(it.spotifyId, it.name, it.artists, it.coverUri, it.artists) }
        }
        latestFailed = read.isFailure && value.isNullOrEmpty()
        value = read.getOrNull() ?: value ?: emptyList()
        latestKept.value = value
    }
    // Large windows: more releases per row (two on phones).
    val cols = com.music.spotui.ui.components.windowSize().columns(2, 220.dp)
    ImmersivePage(title = stringResource(R.string.browse_new_releases), onBack = { navController.popBackStack() }) {
        fun section(key: String, title: Int, list: List<ReleaseTile>?, failed: Boolean) {
            item(key = "$key:header") { SectionHeader(stringResource(title)) }
            when {
                list == null -> immersiveSongListSkeleton(count = 4, keyPrefix = "$key:skeleton")
                failed -> item(key = "$key:failed") {
                    ImmersiveMessageState(
                        stringResource(R.string.browse_load_failed),
                        actionLabel = stringResource(R.string.home_retry), onAction = { attempt++ },
                    )
                }
                list.isEmpty() -> item(key = "$key:empty") {
                    Text(stringResource(R.string.nothing_here), style = Immersive.Subhead, modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 4.dp))
                }
                else -> items(list.chunked(cols), key = { row -> "$key:" + row.first().id }) { pair ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(bottom = 18.dp),
                    ) {
                        pair.forEach { t ->
                            ImmersiveShelfCard(
                                title = t.name, subtitle = t.detail.ifBlank { t.artists }, imageUrl = t.cover,
                                onClick = { navController.navigate(t.route()) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(cols - pair.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        section("followed", R.string.new_releases_followed, followed, followedFailed)
        section("latest", R.string.new_releases_latest, latest, latestFailed)
    }
}

/** "Your Episodes": saved podcast episodes, newest first, playable in place. */
@Composable
fun ImmersiveEpisodesScreen(navController: NavController) {
    val episodes by produceState<List<com.music.spotui.data.entity.SongsModel>?>(null) { value = Graph.api.getSavedEpisodes() }
    var filter by remember { mutableStateOf(com.music.spotui.data.preferences.PodcastPrefs.libraryFilter()) }
    ImmersivePage(title = stringResource(R.string.your_episodes_title), onBack = { navController.popBackStack() }) {
        val list = episodes
        when {
            list == null -> immersiveSongListSkeleton(count = 7)
            list.isEmpty() -> item(key = "empty") { ImmersiveMessageState(stringResource(R.string.your_episodes_empty)) }
            else -> {
                item(key = "filter") {
                    Text(
                        text = stringResource(com.music.spotui.ui.components.episodeFilterLabel(filter)),
                        style = Immersive.Subhead.copy(
                            color = if (filter == com.music.spotui.data.preferences.EpisodeFilter.ALL) Immersive.TextSecondary else Immersive.AccentInk,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        ),
                        modifier = Modifier
                            .immersiveClickable(onClick = {
                                filter = filter.next()
                                com.music.spotui.data.preferences.PodcastPrefs.setLibraryFilter(filter)
                            }, pressedScale = 0.96f)
                            .padding(horizontal = Immersive.Gutter, vertical = 12.dp),
                    )
                }
                val shown = filter.apply(list) { it.played }
                if (shown.isEmpty()) item(key = "all-played") { ImmersiveMessageState(stringResource(R.string.show_filter_all_played)) }
                items(shown, key = { it.url }) { e ->
                Column(immersiveItemPlacement()) {
                    ImmersiveListRow(
                        title = e.title,
                        subtitle = e.singer + " • " + PhoneDates.duration(e.durationMs / 60_000L) +
                            if (!e.played && e.playedPositionMs > 0) " • " + stringResource(R.string.episode_remaining, com.music.spotui.ui.components.episodeClock(e.durationMs - e.playedPositionMs)) else "",
                        imageUrl = e.coverUri,
                        round = false,
                        trailing = if (e.played) ({
                            androidx.compose.material3.Icon(
                                androidx.compose.material.icons.Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.episode_marked_played),
                                tint = Immersive.AccentInk,
                                modifier = Modifier.size(20.dp),
                            )
                        }) else null,
                        onClick = {
                            SongPlayer.registerContext(list.map { it.url }, "spotify:collection:your-episodes")
                            SongPlayer.playSong(e.url)
                        },
                    )
                }
                }
            }
        }
    }
}

/** "New episodes": the episodes not played yet of the followed shows, newest first; a tap opens the episode. */
@Composable
fun ImmersiveNewEpisodesScreen(navController: NavController) {
    val offline = com.music.spotui.data.Connection.offline
    var attempt by remember { mutableIntStateOf(0) }
    val kept = rememberKept("new-episodes") { mutableStateOf<List<com.music.spotui.data.entity.SongsModel>?>(null) }
    val episodes by produceState(kept.value, attempt, offline) {
        if (value.isNullOrEmpty()) { value = null; value = Graph.api.getNewEpisodes(); kept.value = value }
    }
    ImmersivePage(title = stringResource(R.string.new_episodes_title), onBack = { navController.popBackStack() }) {
        val list = episodes
        when {
            list == null -> immersiveSongListSkeleton(count = 7)
            list.isEmpty() && offline -> item(key = "failed") {
                ImmersiveMessageState(
                    stringResource(R.string.browse_load_failed),
                    actionLabel = stringResource(R.string.home_retry), onAction = { attempt++ },
                )
            }
            list.isEmpty() -> item(key = "empty") { ImmersiveMessageState(stringResource(R.string.new_episodes_empty)) }
            else -> items(list, key = { it.url }) { e ->
                Column(immersiveItemPlacement()) {
                    ImmersiveListRow(
                        title = e.title,
                        subtitle = e.singer + " • " + PhoneDates.release(e.releaseDate.take(10)),
                        imageUrl = e.coverUri,
                        round = false,
                        onClick = { navController.navigate(com.music.spotui.ui.navigation.episodeRoute(e.url.removePrefix("episode:"), e.title)) },
                    )
                }
            }
        }
    }
}

/** Album, Single, EP or Compilation in the app's language; the catalogue's own word for any other. */
private fun releaseType(context: android.content.Context, type: String): String = when (type.lowercase()) {
    "album" -> context.getString(R.string.album_type_album)
    "single" -> context.getString(R.string.album_type_single)
    "ep" -> context.getString(R.string.album_type_ep)
    "compilation" -> context.getString(R.string.album_type_compilation)
    else -> type.lowercase().replaceFirstChar { it.uppercase() }
}

/**
 * The in-app recap: Spotify's ranking of the account first, then what was played on this phone
 * (Spotify, downloads and local files). Same counters as the Classic `RecapScreen`.
 */
@Composable
fun ImmersiveRecapScreen(navController: NavController) {
    val periods = listOf(R.string.recap_month to 30L, R.string.recap_year to 365L, R.string.recap_all to 36_500L)
    var period by rememberSaveable { mutableIntStateOf(1) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Off the main thread: the history file grows with every listen.
    val loaded by produceState<ListenHistory.Recap?>(null, period) {
        value = withContext(Dispatchers.IO) { ListenHistory.recap(System.currentTimeMillis() - periods[period].second * 86_400_000L) }
    }
    val recap = loaded ?: ListenHistory.Recap(0, 0, emptyMap(), emptyList(), emptyList(), emptyList())
    ImmersivePage(title = stringResource(R.string.recap_title), onBack = { navController.popBackStack() }) {
        // Above both sets of tabs: the deck is about the year, not about the period picked below it.
        item(key = "year-deck") { ImmersiveYearDeckCard { navController.navigate(Routes.YearDeck.route) } }
        item(key = "recap2") { ImmersiveRecap2Card { navController.navigate(Routes.RecapDashboard.route) } }
        item(key = "tabs") {
            ImmersiveSegmentedControl(
                options = listOf(stringResource(R.string.stats_tab_spotify), stringResource(R.string.stats_tab_phone)),
                selectedIndex = tab, onSelect = { tab = it },
                modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp),
            )
        }
        if (tab == 0) spotifyStats(navController) else phoneStats(navController, recap, periods.map { it.first }, period) { period = it }
    }
}

/** The entry to Recap 2.0: the month, the year and all time, with the reel and the poster. */
@Composable
private fun ImmersiveRecap2Card(onOpen: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Immersive.Gutter)
            .padding(top = 2.dp, bottom = 2.dp)
            .clip(Immersive.Card)
            .background(Immersive.Raised)
            .immersiveClickable(onClick = onOpen, pressedScale = 0.98f)
            .padding(14.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(Immersive.Accent.copy(alpha = 0.18f))) {
            Icon(Icons.Rounded.Insights, contentDescription = null, tint = Immersive.AccentInk, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(stringResource(R.string.recap2_entry_title), style = Immersive.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.recap2_entry_detail), style = Immersive.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Immersive.TextTertiary, modifier = Modifier.size(22.dp))
    }
}

/**
 * The year's deck, one tap above the stats a user already opens: the entry to "Your year, actually".
 * A raised card in the page's own language, not another figure: the year in the display face, what
 * the deck is, and a chevron into it.
 */
@Composable
private fun ImmersiveYearDeckCard(onOpen: () -> Unit) {
    // The deck is the year being lived (YearDeckScreen.yearNow), so the card reads the clock too:
    // a year written into the card would be wrong the first January anyone saw it.
    val year = remember { java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Immersive.Gutter)
            .padding(top = 6.dp, bottom = 2.dp)
            .clip(Immersive.Card)
            .background(Immersive.Raised)
            .immersiveClickable(onClick = onOpen, pressedScale = 0.98f)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Immersive.Accent.copy(alpha = 0.18f))) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Immersive.AccentInk, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.year_deck_title), style = Immersive.BodyStrong,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Immersive.TextTertiary, modifier = Modifier.size(22.dp))
        }
        Text(year.toString(), style = Immersive.LargeTitle, modifier = Modifier.padding(top = 12.dp))
        Text(stringResource(R.string.year_deck_immersive_detail), style = Immersive.Subhead,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.spotifyStats(navController: NavController) {
    item(key = "spotify") { SpotifyStatsBlock(navController) }
}

@Composable
private fun SpotifyStatsBlock(navController: NavController) {
    var range by rememberSaveable { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    val timeRange = rangeLabels[range].first
    val state by produceState<Result<TopContent>?>(TopStats.cached(timeRange)?.let { Result.success(it) }, timeRange, attempt) {
        value = runCatching { TopStats.get(timeRange, force = attempt > 0) }
    }
    val top = state?.getOrNull()
    Column {
        ImmersiveSegmentedControl(
            options = rangeLabels.map { stringResource(it.second) },
            selectedIndex = range, onSelect = { range = it },
            modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp),
        )
        when {
            state == null -> repeat(5) { com.music.spotui.ui.immersive.components.ImmersiveSongRowSkeleton(index = it) }
            top == null -> ImmersiveMessageState(stringResource(R.string.stats_failed), actionLabel = stringResource(R.string.retry_button), onAction = { attempt++ })
            top.artists.isEmpty() && top.tracks.isEmpty() -> ImmersiveMessageState(stringResource(R.string.stats_empty))
            else -> {
                top.artistTotal?.takeIf { it > 0 }?.let { total ->
                    Text(stringResource(R.string.stats_artists_ranked, total), style = Immersive.Subhead,
                        modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 10.dp))
                }
                if (top.artists.isNotEmpty()) {
                    SectionHeader(stringResource(R.string.recap_top_artists))
                    LazyRow(contentPadding = PaddingValues(horizontal = Immersive.Gutter), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(top.artists, key = { _, a -> a.uri }) { i, a ->
                            ImmersiveShelfCard(
                                title = "${i + 1}. ${a.name}", subtitle = null,
                                imageUrl = spotifyImageUrl(a.images.best(300)?.url), round = true,
                                onClick = { navController.navigate(artistRoute(a.name, a.uri.substringAfterLast(':'))) },
                                modifier = Modifier.width(120.dp),
                            )
                        }
                    }
                }
                if (top.tracks.isNotEmpty()) {
                    SectionHeader(stringResource(R.string.recap_top_tracks))
                    top.tracks.forEachIndexed { i, t ->
                        ImmersiveListRow(
                            title = "${i + 1}  ${t.name}",
                            subtitle = t.artists.joinToString(", ") { it.name },
                            imageUrl = spotifyImageUrl(t.album?.images?.best(160)?.url),
                            round = false,
                            onClick = { SongPlayer.playSong(t.uri) },
                        )
                    }
                }
            }
        }
        Text(stringResource(R.string.stats_spotify_note), style = Immersive.Caption.copy(color = Immersive.TextTertiary),
            modifier = Modifier.padding(Immersive.Gutter, 24.dp))
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.phoneStats(
    navController: NavController,
    recap: ListenHistory.Recap,
    periodLabels: List<Int>,
    period: Int,
    onPeriod: (Int) -> Unit,
) {
    item(key = "period") {
        ImmersiveSegmentedControl(
            options = periodLabels.map { stringResource(it) },
            selectedIndex = period, onSelect = onPeriod,
            modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp),
        )
    }
    item(key = "totals") {
        Column(Modifier.padding(horizontal = Immersive.Gutter, vertical = 16.dp)) {
            Text(pluralStringResource(R.plurals.browse_minutes, recap.minutes.toInt(), recap.minutes.toInt()), style = Immersive.LargeTitle)
            Text(pluralStringResource(R.plurals.browse_listens, recap.listens, recap.listens), style = Immersive.Subhead)
            val src = recap.bySource
            Text(
                stringResource(R.string.recap_sources, src[ListenHistory.Source.SPOTIFY] ?: 0, src[ListenHistory.Source.DOWNLOAD] ?: 0, src[ListenHistory.Source.LOCAL] ?: 0),
                style = Immersive.Caption, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
    item(key = "weekly") { ImmersiveWeeklyChart() }
    if (recap.listens == 0) item(key = "empty") { ImmersiveMessageState(stringResource(R.string.recap_empty)) }
    fun ranked(key: String, title: Int, list: List<ListenHistory.Ranked>, round: Boolean = false, open: ((ListenHistory.Ranked) -> Unit)? = null) {
        if (list.isEmpty()) return
        item(key = "$key:header") { SectionHeader(stringResource(title)) }
        itemsIndexed(list, key = { i, _ -> "$key:$i" }) { i, r ->
            val name = "${i + 1}  ${r.name}"
            val under = listOf(r.subtitle, pluralStringResource(R.plurals.browse_plays, r.count, r.count)).filter { it.isNotBlank() }.joinToString(" • ")
            if (open != null) ImmersiveListRow(title = name, subtitle = under, imageUrl = r.cover, round = round, onClick = { open(r) })
            else ReadOnlyRow(name, under, r.cover, round)
        }
    }
    ranked("tracks", R.string.recap_top_tracks, recap.topTracks)
    ranked("artists", R.string.recap_top_artists, recap.topArtists, round = true) { navController.navigate(artistRoute(it.name)) }
    ranked("albums", R.string.recap_top_albums, recap.topAlbums) { navController.navigate(com.music.spotui.ui.navigation.albumRoute(it.name, it.subtitle)) }
    item(key = "note") {
        Text(stringResource(R.string.recap_private_note), style = Immersive.Caption.copy(color = Immersive.TextTertiary),
            modifier = Modifier.padding(Immersive.Gutter, 24.dp))
    }
}

/** Minutes played per calendar week on this phone, the current week last and in the accent. */
@Composable
private fun ImmersiveWeeklyChart() {
    val weeks by produceState<List<ListenHistory.Week>?>(null) { value = withContext(Dispatchers.IO) { ListenHistory.weekly(8) } }
    val w = weeks ?: return
    if (w.all { it.minutes == 0L }) return
    val max = w.maxOf { it.minutes }.coerceAtLeast(1)
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "dMMM")
    val format = remember(pattern) { java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()) }
    Column(Modifier.padding(horizontal = Immersive.Gutter, vertical = 8.dp).clip(Immersive.Card).background(Immersive.Raised).padding(16.dp)) {
        Text(stringResource(R.string.stats_weekly_minutes), style = Immersive.Headline)
        Text(stringResource(R.string.stats_this_week, w.last().minutes), style = Immersive.Caption, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
        Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            w.forEachIndexed { i, week ->
                // One spoken line per week rather than loose numbers, then loose dates.
                val spoken = format.format(java.util.Date(week.startMs)) + ", " +
                    pluralStringResource(R.plurals.browse_minutes, week.minutes.toInt(), week.minutes.toInt())
                Column(Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics { contentDescription = spoken }, verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (week.minutes > 0) Text("${week.minutes}", style = Immersive.Caption, maxLines = 1)
                    Box(
                        Modifier.fillMaxWidth()
                            .height((96f * week.minutes / max).coerceAtLeast(2f).dp)
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            .background(if (i == w.lastIndex) Immersive.Accent else Immersive.Text.copy(alpha = 0.22f)),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            w.forEach { week ->
                Text(format.format(java.util.Date(week.startMs)), style = Immersive.Caption.copy(color = Immersive.TextTertiary), maxLines = 1,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
    }
}
