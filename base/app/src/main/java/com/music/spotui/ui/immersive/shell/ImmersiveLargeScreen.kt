package com.music.spotui.ui.immersive.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.viewmodel.PlayerViewModel

/**
 * Large windows in the Immersive look (tablets, unfolded foldables, desktop windows).
 *
 * From 600 dp the tabs move from the floating bar at the foot to a rail on the left edge, so the
 * pages keep their full height. From 840 dp, while something is playing, a pane on the right holds
 * the queue with the mini player at its foot, so what plays next stays in view beside the page.
 * Phones never get either: [com.music.spotui.ui.components.WindowSize.large] is false on them in
 * both orientations.
 */

/** The width the rail takes from the pages. */
val ImmersiveRailWidth = 80.dp

/** The width the now-playing pane takes from the pages. */
val ImmersiveSidePaneWidth = 360.dp

/** The tabs as a rail on the left edge: each tab's glyph over its short label, the chosen one on a soft plate. */
@Composable
fun ImmersiveNavRail(navController: NavController, modifier: Modifier = Modifier) {
    // The 13 layout hosts both tabs and the mini player in the bottom row instead.
    val tabs = rememberTabNavigation(navController)
    if (Spotless13LookPref.on) return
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
    }
}

@Composable
private fun RailTab(item: Routes, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) Immersive.AccentInk else Immersive.Text.copy(alpha = 0.65f)
    Column(
        Modifier
            .width(64.dp)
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

/** Whether the now-playing pane shows: a window 840 dp or wider, a song loaded, and not on the player's own routes. */
@Composable
fun immersiveSidePaneShown(navController: NavController): Boolean {
    if (!com.music.spotui.ui.components.windowSize().expanded || Spotless13LookPref.on) return false
    val vm: PlayerViewModel = viewModel()
    if (vm.currentSongTitle.value.isBlank()) return false
    return !rememberTabNavigation(navController).fullScreen
}

/**
 * The pane beside the pages on wide windows: the queue (what plays, then what comes next), with
 * the mini player at its foot. The full player still rises from the mini player, as on a phone.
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
            com.music.spotui.ui.immersive.lyrics.ImmersiveQueuePanel(Modifier.weight(1f).fillMaxWidth())
            com.music.spotui.ui.immersive.player.ImmersiveMiniPlayer(Modifier.padding(12.dp))
        }
    }
}
