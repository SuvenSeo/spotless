package com.music.spotui.ui.immersive.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.local.LocalPins
import com.music.spotui.data.preferences.SidePanePref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.lyrics.ImmersiveLyricsPanel
import com.music.spotui.ui.immersive.lyrics.ImmersiveQueuePanel
import com.music.spotui.ui.immersive.pages.ImmersiveSegmentedControl
import com.music.spotui.ui.immersive.player.LocalPlayerPanelActive
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.immersive.screens.openLibraryEntry
import com.music.spotui.ui.viewmodel.LibraryViewModel
import com.music.spotui.ui.viewmodel.PlayerViewModel

/**
 * Large windows in the Immersive look (tablets, unfolded foldables, desktop windows).
 *
 * From 600 dp the tabs move from the floating bar at the foot to a rail on the left edge, so the
 * pages keep their full height. From 840 dp the rail opens into a sidebar with the library under the
 * tabs, and while something is playing a pane on the right holds the queue or the synced
 * lyrics with the mini player at its foot. The pane can be closed ([SidePanePref]); with both open
 * the sidebar folds back to the rail until the page between them keeps a comfortable width.
 * Phones never get either: [com.music.spotui.ui.components.WindowSize.large] is false on them in
 * both orientations.
 */

/** The width the rail takes from the pages. */
val ImmersiveRailWidth = 80.dp

/** The width the sidebar takes from the pages. */
private val SidebarWidth = 248.dp

/** With the pane open, the sidebar needs a window this wide for the page to keep its room. */
private const val SIDEBAR_WITH_PANE_DP = 1080

/** The most library rows the sidebar lists; the Library tab has them all. */
private const val SIDEBAR_ROWS = 40

/** The width the now-playing pane takes from the pages. */
val ImmersiveSidePaneWidth = 360.dp

/** The tabs as a rail on the left edge: each tab's glyph over its short label, the chosen one on a soft plate. */
@Composable
fun ImmersiveNavRail(navController: NavController, modifier: Modifier = Modifier) {
    // The 13 layout hosts both tabs and the mini player in the bottom row instead.
    val tabs = rememberTabNavigation(navController)
    if (Spotless13LookPref.on) return
    if (immersiveSidebarShown(navController)) {
        ImmersiveSidebar(navController, tabs, modifier)
        return
    }
    Column(
        modifier
            .fillMaxHeight()
            .width(ImmersiveRailWidth)
            .background(Immersive.Page)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
            .padding(vertical = 12.dp)
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!tabs.fullScreen) tabItems().forEach { item ->
            RailTab(item, selected = tabs.selectedTab == item.route, onClick = { tabs.onTabClick(item) })
        }
        if (!tabs.fullScreen && paneToggleShown()) PaneToggle(labelled = false)
    }
}

/** Whether the tabs are in the wide sidebar rather than the rail. */
@Composable
private fun immersiveSidebarShown(navController: NavController): Boolean {
    val window = com.music.spotui.ui.components.windowSize()
    if (!window.expanded || Spotless13LookPref.on || rememberTabNavigation(navController).fullScreen) return false
    return window.widthDp >= SIDEBAR_WITH_PANE_DP || !immersiveSidePaneShown(navController)
}

/** The width the rail or the sidebar takes from the pages now. */
@Composable
internal fun immersiveRailWidth(navController: NavController): Dp =
    if (immersiveSidebarShown(navController)) SidebarWidth else ImmersiveRailWidth

/** The tabs with their full names, then the library: what is pinned first, Liked Songs above it. */
@Composable
private fun ImmersiveSidebar(navController: NavController, tabs: TabNavigation, modifier: Modifier) {
    val vm: LibraryViewModel = viewModel()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val pins = LocalPins.uris
    val likedName = stringResource(R.string.collection_liked_songs_title)
    val rows = remember(entries, pins, likedName) {
        sidebarRows((entries as? Response.Success)?.data.orEmpty(), pins, SIDEBAR_ROWS)
            .map { if (it.spotifyId == Api.HomeCache.LIKED_SONGS_ID) it.copy(name = likedName, subtitle = "") else it }
    }
    // Read here: the list's content below is not composable.
    val paneToggle = paneToggleShown()
    LazyColumn(
        modifier
            .fillMaxHeight()
            .width(SidebarWidth)
            .background(androidx.compose.ui.graphics.lerp(Immersive.Page, Immersive.GlassGround, 0.6f))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(tabItems(), key = { "tab:" + it.route }) { item ->
            val selected = tabs.selectedTab == item.route
            val tint = if (selected) Immersive.AccentInk else Immersive.Text
            SidebarRow(selected = selected, onClick = { tabs.onTabClick(item) }, role = Role.Tab) {
                Icon(painterResource(item.icon), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                Text(barLabel(item), style = Immersive.BodyStrong, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (paneToggle) item(key = "pane") { PaneToggle(labelled = true) }
        if (rows.isNotEmpty()) item(key = "library") {
            Text(
                stringResource(R.string.navigationbar_musicappitems_yourlibrary_title),
                style = Immersive.Subhead.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, top = 18.dp, bottom = 6.dp).semantics { heading() },
            )
        }
        items(rows, key = { "row:" + it.uri + it.folderUri + it.spotifyId }) { entry ->
            SidebarRow(selected = false, onClick = { openLibraryEntry(entry, navController) }) {
                ImmersiveCover(entry.coverUri, Modifier.size(36.dp), Immersive.CoverSmall)
                Column(Modifier.weight(1f)) {
                    Text(entry.name, style = Immersive.Body.copy(fontSize = 15.sp, lineHeight = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (entry.subtitle.isNotBlank()) {
                        Text(entry.subtitle, style = Immersive.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** The sidebar's library rows: Liked Songs, then what is pinned (on Spotify or on this phone), then the rest as listed. */
internal fun sidebarRows(entries: List<LibraryEntry>, pins: Set<String>, limit: Int): List<LibraryEntry> =
    entries.sortedBy {
        when {
            it.spotifyId == Api.HomeCache.LIKED_SONGS_ID -> 0
            it.pinned || (it.uri.isNotBlank() && it.uri in pins) -> 1
            else -> 2
        }
    }.distinctBy { it.uri + it.folderUri + it.spotifyId }.take(limit)

@Composable
private fun SidebarRow(selected: Boolean, onClick: () -> Unit, role: Role = Role.Button, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.glassRim(RoundedCornerShape(12.dp)) else Modifier)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Immersive.PressedFill else Color.Transparent)
            .immersiveClickable(onClick = onClick, role = role)
            .then(if (role == Role.Tab) Modifier.semantics { this.selected = selected } else Modifier)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** The pane can be opened here: a window with room for it, a song loaded, and the pane closed. */
@Composable
private fun paneToggleShown(): Boolean {
    if (SidePanePref.open || !com.music.spotui.ui.components.windowSize().expanded) return false
    val vm: PlayerViewModel = viewModel()
    return vm.currentSongTitle.value.isNotBlank()
}

/** Brings the closed pane back, on the queue or the lyrics it was closed on. */
@Composable
private fun PaneToggle(labelled: Boolean) {
    val context = LocalContext.current
    val lyrics = SidePanePref.lyrics
    val name = stringResource(if (lyrics) R.string.shell_show_lyrics else R.string.shell_show_queue)
    val icon = if (lyrics) Icons.Rounded.Lyrics else Icons.AutoMirrored.Rounded.QueueMusic
    val open = { SidePanePref.set(context, true) }
    if (labelled) SidebarRow(selected = false, onClick = open) {
        Icon(icon, contentDescription = null, tint = Immersive.Text, modifier = Modifier.size(24.dp))
        Text(name, style = Immersive.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else Box(
        Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).immersiveClickable(onClick = open),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = name, tint = Immersive.Text, modifier = Modifier.size(25.dp))
    }
}

@Composable
private fun RailTab(item: Routes, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) Immersive.AccentInk else Immersive.Text.copy(alpha = 0.65f)
    Column(
        Modifier
            .width(64.dp)
            .then(if (selected) Modifier.glassRim(RoundedCornerShape(16.dp)) else Modifier)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Immersive.PressedFill else Color.Transparent)
            .immersiveClickable(onClick = onClick, role = Role.Tab)
            .semantics { this.selected = selected }
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // The label under the glyph names the tab for TalkBack.
        Icon(painterResource(item.icon), contentDescription = null, tint = tint, modifier = Modifier.size(25.dp))
        Text(
            barLabel(item),
            style = TabLabel,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** Whether the now-playing pane shows: a window 840 dp or wider, not closed, a song loaded, and not on the player's own routes. */
@Composable
fun immersiveSidePaneShown(navController: NavController): Boolean {
    if (!com.music.spotui.ui.components.windowSize().expanded || Spotless13LookPref.on || !SidePanePref.open) return false
    val vm: PlayerViewModel = viewModel()
    if (vm.currentSongTitle.value.isBlank()) return false
    return !rememberTabNavigation(navController).fullScreen
}

/**
 * The pane beside the pages on wide windows: the queue (what plays, then what comes next) or
 * the playing song's lyrics, chosen at its top, with the mini player at its foot. The full player
 * still rises from the mini player, as on a phone.
 */
@Composable
fun ImmersiveNowPlayingPane(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxHeight()
            .width(ImmersiveSidePaneWidth)
            .background(Immersive.Page),
    ) {
        // A hairline between the page and the pane.
        Box(Modifier.fillMaxHeight().width(1.dp).background(Immersive.Separator))
        Column(
            Modifier
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical))
                .padding(start = 1.dp),
        ) {
            val context = LocalContext.current
            val lyrics = SidePanePref.lyrics
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ImmersiveSegmentedControl(
                    options = listOf(stringResource(R.string.immersive_queue_title), stringResource(R.string.immersive_player_lyrics)),
                    selectedIndex = if (lyrics) 1 else 0,
                    onSelect = { SidePanePref.showLyrics(context, it == 1) },
                    modifier = Modifier.weight(1f).selectableGroup(),
                )
                Box(
                    Modifier.size(48.dp).clip(CircleShape).immersiveClickable(onClick = { SidePanePref.set(context, false) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        stringResource(if (lyrics) R.string.shell_close_lyrics else R.string.shell_close_queue),
                        tint = Immersive.TextSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            // Under the open player the pane is not the one in use: Back and picked lines are the player's.
            CompositionLocalProvider(LocalPlayerPanelActive provides !PlayerSheet.open.value) {
                val panel = Modifier.weight(1f).fillMaxWidth()
                if (lyrics) ImmersiveLyricsPanel(panel, PaddingValues(vertical = 8.dp)) else ImmersiveQueuePanel(panel)
            }
            com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer(Modifier.padding(12.dp))
        }
    }
}
