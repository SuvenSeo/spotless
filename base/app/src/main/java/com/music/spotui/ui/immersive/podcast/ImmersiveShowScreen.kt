package com.music.spotui.ui.immersive.podcast

import androidx.compose.runtime.saveable.rememberSaveable
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.SongPlayer
import com.music.spotui.data.preferences.EpisodeFilter
import com.music.spotui.ui.components.EpisodeOptionsSheet
import com.music.spotui.ui.components.episodeFilterLabel
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton
import com.music.spotui.ui.immersive.screens.ImmersiveAboutText
import com.music.spotui.ui.immersive.screens.ImmersiveChip
import com.music.spotui.ui.immersive.screens.ImmersiveChipRow
import com.music.spotui.ui.immersive.screens.rememberPageLight
import com.music.spotui.ui.immersive.sheets.LocalSheetPageColour
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.immersive.motion.CoverCorners
import com.music.spotui.ui.immersive.motion.rememberImmersiveDestinationCover
import com.music.spotui.ui.navigation.LocalPageSettled
import com.music.spotui.ui.navigation.episodeRoute
import com.music.spotui.ui.viewmodel.ShowViewModel

private val ShowCover = 208.dp

/**
 * A show (or audiobook) page in the Immersive look: the cover on a wash of its own colour, the
 * name, who makes it, the rating and Follow; then Episodes (or Chapters) and About as pills, the
 * sort order, and the episodes with their own play, download and menu controls. Same
 * [ShowViewModel] and actions as the Classic show page.
 */
@Composable
fun ImmersiveShowScreen(navController: NavController, showId: String, showName: String = "") {
    val vm: ShowViewModel = viewModel()
    val context = LocalContext.current
    LaunchedEffect(showId) { vm.loadShow(showId) }

    val pageState by vm.page.collectAsState()
    val page = (pageState as? Response.Success)?.data
    val show = page?.show
    val audiobook = page?.audiobook == true
    val items = page?.items.orEmpty()
    val displayName = show?.name?.takeIf { it.isNotBlank() } ?: showName
    // The card's own picture until the page has come to rest, then the page's.
    val shared = rememberImmersiveDestinationCover()
    val settled by LocalPageSettled.current
    val cover = if (shared != null && !settled) shared.coverUrl
        else page?.coverUri.orEmpty().ifBlank { shared?.coverUrl.orEmpty() }

    // Saved: Back from an episode returns to the same tab, in the same order, at the same place.
    var tab by rememberSaveable { mutableStateOf(0) }
    var oldestFirst by rememberSaveable { mutableStateOf(false) }
    var menuSong by remember { mutableStateOf<SongsModel?>(null) }
    val listState = rememberLazyListState()

    fun playAt(index: Int) {
        val song = items.getOrNull(index) ?: return
        vm.updateQueue(items)
        SongPlayer.playSong(song.url, context, contextUri = "spotify:show:$showId")
        vm.updateSongState(song.coverUri, song.title, song.singer, true, song.id, index, song.album)
    }

    val filter = vm.filter.value
    val rows by remember(items, oldestFirst, filter) {
        derivedStateOf { filter.apply(if (oldestFirst) items.reversed() else items) { vm.isFinished(it) } }
    }

    // The episode's menu carries a light tint of the colour the show's header glows in.
    val pageColour = rememberPageLight(cover).palette.ground.takeIf { cover.isNotBlank() }
    menuSong?.let { sel ->
        CompositionLocalProvider(LocalSheetPageColour provides pageColour) { EpisodeOptionsSheet(
            song = sel,
            finished = vm.isFinished(sel),
            onPlay = {
                val index = items.indexOfFirst { it.url == sel.url }
                if (index >= 0) playAt(index)
            },
            onMarkFinished = { vm.setFinished(sel, it) },
            onOpen = { navController.navigate(episodeRoute(sel.url.removePrefix("episode:"), sel.title)) },
            onDismiss = { menuSong = null },
        ) }
    }

    ImmersiveOverscrollHost {
        Box(Modifier.fillMaxSize().background(Immersive.Page)) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = Immersive.BottomChrome),
                modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
            ) {
                item(key = "header") {
                    ShowHeader(
                        show = show,
                        name = displayName,
                        cover = cover,
                        previewCover = shared?.coverUrl,
                        coverModifier = shared?.artworkModifier(CoverCorners(14.dp)) ?: Modifier,
                        following = vm.following.value,
                        onFollow = { on ->
                            vm.setFollow(showId, on)
                        },
                    )
                }
                item(key = "tabs") {
                    ImmersiveChipRow {
                        ImmersiveChip(
                            label = stringResource(if (audiobook) R.string.show_tab_chapters else R.string.show_tab_episodes),
                            selected = tab == 0,
                            onClick = { tab = 0 },
                        )
                        ImmersiveChip(stringResource(R.string.show_tab_about), selected = tab == 1, onClick = { tab = 1 })
                    }
                }
                if (tab == 0 && items.isNotEmpty()) item(key = "sort") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .immersiveClickable(onClick = { oldestFirst = !oldestFirst }, pressedScale = 0.96f)
                                .padding(vertical = 12.dp),
                        ) {
                            Icon(Icons.Rounded.SwapVert, contentDescription = null, tint = Immersive.AccentInk, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    when {
                                        audiobook && oldestFirst -> R.string.show_sort_chapters_oldest
                                        audiobook -> R.string.show_sort_chapters_newest
                                        oldestFirst -> R.string.show_sort_oldest
                                        else -> R.string.show_sort_newest
                                    },
                                ),
                                style = Immersive.Subhead.copy(color = Immersive.AccentInk, fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = stringResource(episodeFilterLabel(filter)),
                            style = Immersive.Subhead.copy(
                                color = if (filter == EpisodeFilter.ALL) Immersive.TextSecondary else Immersive.AccentInk,
                                fontWeight = FontWeight.Medium,
                            ),
                            maxLines = 1,
                            modifier = Modifier
                                .immersiveClickable(onClick = { vm.setFilter(showId, filter.next()) }, pressedScale = 0.96f)
                                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
                        )
                    }
                }
                if (tab == 0 && items.isNotEmpty() && rows.isEmpty()) item(key = "all-played") {
                    ImmersiveMessageState(stringResource(R.string.show_filter_all_played))
                }
                if (pageState is Response.Loading && page == null) immersiveSongListSkeleton(count = 5, keyPrefix = "skeleton:show", alpha = 0.5f)
                if (pageState is Response.Error && items.isEmpty()) item(key = "error") {
                    ImmersiveMessageState(
                        message = com.music.spotui.ui.immersive.components.ErrorCopy.of((pageState as Response.Error).error),
                        actionLabel = stringResource(R.string.retry_button),
                        onAction = { vm.loadShow(showId) },
                    )
                }
                if (tab == 1) item(key = "about") { About(show) }
                if (tab == 0 && page != null && items.isEmpty() && pageState !is Response.Loading) item(key = "empty") {
                    ImmersiveMessageState(stringResource(R.string.show_empty))
                }
                if (tab == 0) items(rows, key = { it.url }, contentType = { "episode" }) { ep ->
                    // The player, read in the row that shows it: a track change redraws one row.
                    val current = SongPlayer.nowPlaying.value.uri == "spotify:episode:${ep.url.removePrefix("episode:")}"
                    val playing = current && SongPlayer.isPlaying()
                    ImmersiveEpisodeRow(
                        episode = ep,
                        playing = playing,
                        finished = vm.isFinished(ep),
                        isNew = vm.isNew(ep),
                        onPlay = {
                            when {
                                playing -> SongPlayer.pause()
                                // Paused here: it goes on from where it stopped.
                                current -> SongPlayer.play()
                                else -> items.indexOfFirst { it.url == ep.url }.let { if (it >= 0) playAt(it) }
                            }
                        },
                        onOpen = { navController.navigate(episodeRoute(ep.url.removePrefix("episode:"), ep.title)) },
                        onMenu = { menuSong = ep },
                        modifier = rowPlacement(),
                    )
                }
            }
            ImmersiveTopBar(
                title = displayName,
                collapse = rememberHeaderCollapse(listState),
                onBack = { navController.navigateUp() },
            )
        }
    }
}

@Composable
private fun ShowHeader(
    show: com.music.spotui.data.entity.PodcastModel?,
    name: String,
    cover: String,
    previewCover: String?,
    coverModifier: Modifier,
    following: Boolean,
    onFollow: (Boolean) -> Unit,
) {
    val glow = rememberHeaderGlow(cover)
    Box(Modifier.fillMaxWidth()) {
        CoverGlow(glow, height = 420.dp)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth().padding(top = immersiveTopContentPadding() + 8.dp, bottom = 8.dp),
        ) {
            ImmersiveCover(cover, Modifier.size(ShowCover).then(coverModifier), Immersive.CoverLarge, placeholderIcon = Icons.Rounded.Podcasts, previewUrl = previewCover, fade = true)
            Spacer(Modifier.height(20.dp))
            Text(
                text = name,
                style = Immersive.LargeTitle,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = Immersive.Gutter),
            )
            val authors = show?.authors.orEmpty().joinToString(", ")
            val narrators = show?.narrators.orEmpty().joinToString(", ")
            val byline = when {
                authors.isNotBlank() -> stringResource(R.string.show_authors, authors)
                show != null && show.publisher.isNotBlank() -> show.publisher
                else -> ""
            }
            if (byline.isNotBlank()) {
                Text(
                    text = byline,
                    style = Immersive.Subhead.copy(color = glow.accent),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(top = 4.dp),
                )
            }
            if (narrators.isNotBlank()) {
                Text(
                    text = stringResource(R.string.show_narrators, narrators),
                    style = Immersive.Caption.copy(color = glow.secondary),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(top = 2.dp),
                )
            }
            val rating = show?.rating ?: 0.0
            if (rating > 0.0) {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Star, contentDescription = null, tint = glow.secondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(String.format(java.util.Locale.getDefault(), "%.1f", rating), style = Immersive.Subhead.copy(color = glow.secondary))
                }
            }
            Spacer(Modifier.height(16.dp))
            ImmersiveButton(
                text = stringResource(if (following) R.string.show_following else R.string.show_follow),
                icon = if (following) Icons.Rounded.Check else Icons.Rounded.Add,
                filled = !following,
                modifier = Modifier.widthIn(min = 170.dp),
                onClick = { onFollow(!following) },
            )
        }
    }
}

@Composable
private fun About(show: com.music.spotui.data.entity.PodcastModel?) {
    val authors = show?.authors.orEmpty().joinToString(", ")
    val narrators = show?.narrators.orEmpty().joinToString(", ")
    Column(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 8.dp)) {
        if (!show?.description.isNullOrBlank()) ImmersiveAboutText(show?.description.orEmpty(), maxLines = 8)
        if (authors.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.show_authors, authors), style = Immersive.Subhead)
        }
        if (narrators.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.show_narrators, narrators), style = Immersive.Subhead)
        }
    }
}
