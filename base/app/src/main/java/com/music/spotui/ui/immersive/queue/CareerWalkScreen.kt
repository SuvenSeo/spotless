/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.queue.AlbumRun
import com.music.spotui.queue.CareerAlbum
import com.music.spotui.queue.CareerRules
import com.music.spotui.queue.CareerWalk
import com.music.spotui.queue.CareerWalks
import com.music.spotui.ui.components.windowSize
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.CoverNote
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton
import com.music.spotui.ui.immersive.pages.ImmersivePage
import com.music.spotui.ui.immersive.pages.ImmersiveSwitchRow
import com.music.spotui.ui.immersive.pages.immersiveBlock
import com.music.spotui.ui.immersive.pages.immersiveGroup
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetRow
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle
import com.music.spotui.ui.immersive.shell.ImmersiveBarAction
import com.music.spotui.ui.navigation.albumRoute

/** An artist's albums from the first to the last: where the walk is, and a square for each album that fills as it is heard. */
@Composable
fun CareerWalkScreen(navController: NavController, artistId: String, artistName: String) {
    var attempt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<CareerAlbum?>(null) }
    var menu by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    // Kept from before, the walk is there at once; the artist's releases are read again behind it.
    LaunchedEffect(artistId, attempt) {
        failed = false
        failed = !CareerWalks.refresh(artistId, artistName)
    }
    val walk = CareerWalks.of(artistId)
    val albums = remember(walk?.releases, walk?.singles) { walk?.walk().orEmpty() }
    val run = AlbumRun.state?.takeIf { it.artistId == artistId && it.active }
    val columns = when {
        LocalDensity.current.fontScale >= 1.5f && !windowSize().large -> 2
        windowSize().large -> 5
        else -> 3
    }
    ImmersivePage(
        title = stringResource(R.string.queue_walk_title),
        subtitle = walk?.artist?.ifBlank { null } ?: artistName,
        onBack = { navController.popBackStack() },
        actions = if (walk == null) null else ({
            ImmersiveBarAction(Icons.Rounded.MoreVert, stringResource(R.string.queue_walk_more), onClick = { menu = true })
        }),
    ) {
        if (walk == null || walk.releases.isEmpty()) {
            if (failed) item(key = "failed") {
                ImmersiveMessageState(stringResource(R.string.queue_walk_failed), actionLabel = stringResource(R.string.home_retry), onAction = { attempt++ })
            } else immersiveSongListSkeleton(count = 7)
            return@ImmersivePage
        }
        if (albums.isNotEmpty()) immersiveBlock("start") {
            val here = albums.firstOrNull { it.id == walk.albumId }?.takeIf { walk.started }
            Column {
                Text(walkProgress(walk), style = Immersive.BodyStrong)
                ProgressBar(albums.sumOf { CareerRules.share(walk.heardOf(it), it.songs).toDouble() }.toFloat() / albums.size)
                Spacer(Modifier.height(12.dp))
                ImmersiveButton(
                    text = if (here == null) stringResource(R.string.queue_walk_start) else stringResource(R.string.queue_walk_continue, here.name),
                    icon = Icons.Rounded.PlayArrow, filled = true,
                    onClick = { CareerWalks.play(artistId) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        immersiveGroup("options", footerRes = R.string.queue_walk_footer) {
            row { ImmersiveSwitchRow(stringResource(R.string.queue_walk_singles), checked = walk.singles, onChecked = { CareerWalks.setSingles(artistId, it) }) }
            row { ImmersiveSwitchRow(stringResource(R.string.queue_walk_skip), checked = walk.skipHeard, onChecked = { CareerWalks.setSkipHeard(artistId, it) }) }
        }
        if (albums.isEmpty()) item(key = "none") { ImmersiveMessageState(stringResource(R.string.queue_walk_no_albums)) }
        else {
            item(key = "gap") { Spacer(Modifier.height(14.dp)) }
            items(albums.chunked(columns), key = { row -> "row:" + row.first().id }, contentType = { "walk:row" }) { row ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { album ->
                        AlbumSquare(album, walk, here = (run?.album?.id ?: walk.albumId.takeIf { walk.started }) == album.id, Modifier.weight(1f)) { picked = album }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    picked?.let { album ->
        ImmersiveSheet(onDismiss = { picked = null }, imageUrl = album.cover.ifBlank { null }) {
            ImmersiveSheetTitle(album.name, subtitle = album.year)
            ImmersiveSheetRow(Icons.Rounded.PlayArrow, stringResource(R.string.queue_walk_from_here)) {
                picked = null
                CareerWalks.play(artistId, album.id)
            }
            ImmersiveSheetRow(Icons.Rounded.Album, stringResource(R.string.queue_walk_open_album)) {
                picked = null
                navController.navigate(albumRoute(album.name, walk?.artist ?: artistName, album.id))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    if (menu) ImmersiveSheet(onDismiss = { menu = false }) {
        ImmersiveSheetRow(Icons.Rounded.Replay, stringResource(R.string.queue_walk_restart), enabled = albums.isNotEmpty()) {
            menu = false
            CareerWalks.startOver(artistId)
        }
        ImmersiveSheetRow(Icons.Rounded.DeleteOutline, stringResource(R.string.queue_walk_remove), tint = Immersive.Destructive) {
            menu = false
            removing = true
        }
        Spacer(Modifier.height(12.dp))
    }
    if (removing) ImmersiveAlertDialog(
        onDismissRequest = { removing = false },
        title = { Text(stringResource(R.string.queue_walk_remove)) },
        text = { Text(stringResource(R.string.queue_walk_remove_detail)) },
        confirmButton = {
            TextButton(onClick = { removing = false; CareerWalks.remove(artistId); navController.popBackStack() }) {
                Text(stringResource(R.string.queue_walk_remove), color = Immersive.Destructive)
            }
        },
        dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun ProgressBar(share: Float) {
    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(Immersive.PressedFill)) {
        Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().background(Immersive.Accent))
    }
}

/** One album: faint until it is heard, a strip that says so once it is (a tick on a small cover), and a line under the cover for how much of it was. */
@Composable
private fun AlbumSquare(album: CareerAlbum, walk: CareerWalk, here: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val heard = walk.heardOf(album)
    val done = walk.isHeard(album)
    val state = when {
        done -> stringResource(R.string.queue_walk_square_heard)
        heard > 0 && album.songs > 0 -> stringResource(R.string.queue_walk_square_part, heard, album.songs)
        else -> stringResource(R.string.queue_walk_square_not)
    }.let { if (here) it + ", " + stringResource(R.string.queue_walk_square_here) else it }
    val said = stringResource(R.string.queue_walk_square, album.name, album.year, state)
    Column(modifier.immersiveClickable(onClick = onClick).semantics(mergeDescendants = true) { contentDescription = said }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            ImmersiveCover(album.cover.ifBlank { null }, Modifier.matchParentSize().alpha(if (done || here) 1f else 0.4f), Immersive.CoverMedium)
            // The square says it is heard in its own description already.
            if (done) CoverNote(stringResource(R.string.extras_strip_heard), Immersive.CoverMedium, spoken = false) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(Immersive.Accent),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, contentDescription = null, tint = Immersive.OnAccent, modifier = Modifier.size(16.dp)) }
            }
        }
        ProgressBar(CareerRules.share(heard, album.songs))
        Text(
            album.name, style = Immersive.Caption, color = if (here) Immersive.AccentInk else Immersive.Text,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp),
        )
        Text(album.year, style = Immersive.Caption, maxLines = 1)
    }
}
