/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.queue

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.local.LibraryChip
import com.music.spotui.data.preferences.ContentFilters
import com.music.spotui.queue.AlbumRun
import com.music.spotui.queue.CareerWalk
import com.music.spotui.queue.CareerWalks
import com.music.spotui.queue.CommuteMix
import com.music.spotui.queue.CommuteSetup
import com.music.spotui.queue.SavedAlbums
import com.music.spotui.queue.StopAfter
import com.music.spotui.queue.TasteTuner
import com.music.spotui.ui.immersive.components.ImmersiveCircleButton
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.pages.ImmersiveGroupRow
import com.music.spotui.ui.immersive.pages.ImmersivePage
import com.music.spotui.ui.immersive.pages.immersiveGroup
import com.music.spotui.ui.navigation.CommuteMixRoute
import com.music.spotui.ui.navigation.careerWalkRoute

/** The commute mix, shuffle by album, the career walks and the taste tuner on one page. */
@Composable
fun WaysToPlayScreen(navController: NavController) {
    var tuning by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val run = AlbumRun.state?.takeIf { it.artistId.isBlank() }
    val walks = CareerWalks.started
    ImmersivePage(title = stringResource(R.string.queue_ways_title), onBack = { navController.popBackStack() }) {
        if (!ContentFilters.hidePodcasts) immersiveGroup("commute") {
            row {
                val setup = CommuteMix.setup
                ImmersiveGroupRow(
                    stringResource(R.string.queue_commute_title),
                    detail = if (CommuteMix.ready) commuteSummary(setup) else stringResource(R.string.queue_commute_detail),
                    icon = Icons.Rounded.Podcasts,
                    chevron = true,
                    onClick = { navController.navigate(CommuteMixRoute.route) },
                    trailing = if (!CommuteMix.ready) null else ({
                        ImmersiveCircleButton(
                            Icons.Rounded.PlayArrow, stringResource(R.string.queue_commute_start),
                            onClick = { if (CommuteMix.handQueue > 0) asking = true else CommuteMix.start() },
                        )
                    }),
                )
            }
        }
        immersiveGroup("albums", headerRes = R.string.queue_albums_title, footerRes = R.string.queue_albums_detail) {
            val album = run?.album
            if (album != null) row {
                ImmersiveGroupRow(
                    stringResource(if (run?.active == true) R.string.queue_albums_playing else R.string.queue_albums_left_at, album.name),
                    detail = album.artist.ifBlank { null },
                    icon = Icons.Rounded.Album,
                    trailing = {
                        if (run?.active == true) ImmersiveCircleButton(Icons.Rounded.SkipNext, stringResource(R.string.queue_albums_next), onClick = AlbumRun::skipAlbum)
                        else ImmersiveCircleButton(Icons.Rounded.PlayArrow, stringResource(R.string.queue_albums_continue), onClick = AlbumRun::resume)
                    },
                )
            }
            if (run?.active == true) row {
                ImmersiveGroupRow(stringResource(R.string.queue_albums_stop), onClick = { AlbumRun.stop(); StopAfter.album() })
            }
            row {
                ImmersiveGroupRow(
                    stringResource(if (SavedAlbums.reading) R.string.queue_commute_building else if (run?.active == true) R.string.queue_albums_again else R.string.queue_albums_start),
                    icon = Icons.Rounded.Shuffle, enabled = !SavedAlbums.reading, onClick = SavedAlbums::shuffle,
                )
            }
        }
        immersiveGroup("tuner") {
            row {
                ImmersiveGroupRow(
                    stringResource(R.string.queue_tuner_title),
                    detail = if (TasteTuner.settings.on) tasteReachText(TasteTuner.settings.reach) else stringResource(R.string.queue_tuner_detail),
                    icon = Icons.Rounded.Tune, chevron = true, onClick = { tuning = true },
                )
            }
        }
        item(key = "walks:header") { Spacer(Modifier.height(18.dp)); SectionHeader(stringResource(R.string.queue_walk_section)) }
        if (walks.isEmpty()) item(key = "walks:none") { ImmersiveMessageState(stringResource(R.string.queue_walk_empty)) }
        else items(walks, key = { "walk:" + it.artistId }) { walk ->
            ImmersiveListRow(
                title = walk.artist, subtitle = walkProgress(walk), imageUrl = walk.cover.ifBlank { null }, round = false,
                onClick = { navController.navigate(careerWalkRoute(walk.artistId, walk.artist)) },
            )
        }
    }
    if (tuning) TasteTunerSheet { tuning = false }
    if (asking) CommuteQueueAsk { asking = false }
}

/** "3 shows · 45 min · Liked Songs". */
@Composable
internal fun commuteSummary(setup: CommuteSetup): String = stringResource(
    R.string.queue_commute_summary,
    pluralStringResource(R.plurals.queue_commute_shows, setup.shows.size, setup.shows.size),
    setup.minutes,
    commuteMusicName(setup),
)

@Composable
internal fun commuteMusicName(setup: CommuteSetup): String =
    if (setup.musicUri == CommuteSetup.LIKED) stringResource(R.string.collection_liked_songs_title) else setup.musicName

/** "7 of 12 albums heard". */
@Composable
internal fun walkProgress(walk: CareerWalk): String {
    val (heard, all) = remember(walk.releases, walk.singles, walk.heard) { walk.walk().let { list -> list.count(walk::isHeard) to list.size } }
    return pluralStringResource(R.plurals.queue_walk_heard, all, heard, all)
}

/** On an artist's page: the way into the career walk. */
internal fun LazyListScope.careerWalkItem(artistId: String, onClick: () -> Unit) {
    if (artistId.isBlank()) return
    item(key = "career-walk") {
        val walk = CareerWalks.of(artistId)?.takeIf { it.started }
        ImmersiveGroupRow(
            stringResource(R.string.queue_walk_title),
            detail = walk?.let { walkProgress(it) } ?: stringResource(R.string.queue_walk_artist_detail),
            icon = Icons.Rounded.Album, chevron = true, onClick = onClick,
        )
    }
}

/** Under the library's Albums and Podcasts chips: what can be done with all of them. */
@Composable
internal fun LibraryWayRow(chip: LibraryChip, navController: NavController) {
    when (chip) {
        LibraryChip.ALBUMS -> ImmersiveGroupRow(
            stringResource(R.string.queue_albums_start),
            detail = stringResource(if (SavedAlbums.reading) R.string.queue_commute_building else R.string.queue_albums_detail),
            icon = Icons.Rounded.Shuffle, enabled = !SavedAlbums.reading, onClick = SavedAlbums::shuffle,
        )
        LibraryChip.PODCASTS -> if (!ContentFilters.hidePodcasts) ImmersiveGroupRow(
            stringResource(R.string.queue_commute_title),
            detail = if (CommuteMix.ready) commuteSummary(CommuteMix.setup) else stringResource(R.string.queue_commute_detail),
            icon = Icons.Rounded.Podcasts, chevron = true, onClick = { navController.navigate(CommuteMixRoute.route) },
        )
        else -> Unit
    }
}
