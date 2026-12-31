/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.myspoti.engine.R
import com.music.spotui.data.Connection
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.preferences.HiddenSongs
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.GlyphSwap
import com.music.spotui.ui.components.SwipeToQueue
import com.music.spotui.ui.components.immersiveSwipeStyle
import com.music.spotui.ui.components.titleMarquee
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersivePlayingBars
import com.music.spotui.ui.immersive.components.dimmedUnderWords
import com.music.spotui.ui.immersive.components.formatDuration
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.rememberAway
import com.music.spotui.ui.immersive.components.rememberNeedsConnection
import com.music.spotui.ui.immersive.components.saidAway
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import kotlinx.coroutines.delay

/** Never show a made-up seek point. A completed listen is a replay, not a paused session. */
@Composable
internal fun Rewind(edition: HomeEdition) {
    val session = edition.session
    val replay = if (session == null) edition.plays.firstOrNull()?.toHomeSong() else null
    val pick = edition.plan.feature.firstOrNull()
    val continuity = edition.albumCover(pick.takeIf { session == null && replay == null })
    // What is loaded resumes from where it is; only a replay or a pick may need the network.
    val away = when {
        session != null -> false
        replay != null -> rememberNeedsConnection(replay)
        pick != null -> rememberAway(pick)
        else -> false
    }
    val album = when {
        session != null -> edition.library.album
        replay != null -> replay.album
        pick is HomeItem.Album -> pick.name
        else -> ""
    }
    val title = session?.title ?: replay?.title ?: pick?.name.orEmpty()
    val cover = session?.cover ?: replay?.coverUri ?: pick?.imageUrl.orEmpty()
    val artist = session?.artist ?: replay?.singer ?: pick?.editionCredit().orEmpty()
    val ink = Immersive.OnArtwork
    val scrim = Immersive.Scrim
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shape = RoundedCornerShape(27.dp)
    val dense = LocalDensity.current.fontScale > 1.3f
    if (title.isNotBlank()) {
        EditionHeading(stringResource(when {
            session != null -> R.string.settings_home_layout_rewind_detail
            replay != null -> R.string.home_edition_replay
            pick is HomeItem.Album -> R.string.home_edition_album_pick
            else -> R.string.spotless_home_front_row
        }), Modifier.editionArrival(edition))
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(bottom = 15.dp)
            .editionArrival(edition, 1).testTag("home_rewind").clip(shape)
            .border(1.dp, Immersive.ArtworkEdge, shape)
            .saidAway(away)
            .immersiveClickable({
                when {
                    session != null -> edition.actions.player(session)
                    replay != null -> edition.actions.song(replay)
                    pick != null -> edition.actions.open(pick, continuity)
                }
            }, enabled = session?.pending != true, pressedScale = if (edition.reduced) 1f else .987f)) {
            val vertical = (maxWidth * .72f).coerceIn(238.dp, 345.dp)
            val point = if (maxWidth < 340.dp || dense) 34 else 44
            val overlay = listOf(scrim.copy(alpha = .87f), scrim.copy(alpha = .61f), scrim.copy(alpha = .07f))
            Box(Modifier.fillMaxWidth().heightIn(min = vertical)) {
                EditionArtwork(edition, cover, Modifier.matchParentSize().dimmedUnderWords(away).then(continuity?.artworkModifier() ?: Modifier).graphicsLayer {
                    if (!edition.reduced) {
                        scaleX = 1f + .06f * (1f - edition.arrival.value)
                        scaleY = scaleX
                    }
                }, focused = true)
                Box(Modifier.matchParentSize()
                    .background(Brush.horizontalGradient(if (rtl) overlay.reversed() else overlay))
                    .background(Brush.verticalGradient(listOf(Color.Transparent, scrim.copy(alpha = .33f)))))
                Column(Modifier.fillMaxWidth().heightIn(min = vertical).padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.fillMaxWidth(if (dense) 1f else .74f).padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(if (album.isNotBlank()) Icons.Rounded.Album else Icons.Rounded.MusicNote,
                                null, tint = ink, modifier = Modifier.size(16.dp))
                            Text(stringResource(when {
                                album.isNotBlank() -> R.string.album_type_album
                                pick is HomeItem.Playlist -> R.string.downloads_kind_playlist
                                else -> R.string.home_edition_now
                            }), style = Immersive.Caption.homeText().copy(color = ink, fontWeight = FontWeight.Bold))
                        }
                        Crossfade(album.ifBlank { title }, animationSpec = if (edition.reduced) snap() else tween(210),
                            label = "current record") { name ->
                            Text(name, style = Immersive.LargeTitle.homeDisplay().copy(color = ink,
                                fontSize = point.sp, lineHeight = (point + 2).sp, letterSpacing = (-.65).sp),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (artist.isNotBlank()) Text(artist, style = Immersive.Subhead.homeText().copy(
                            color = ink.copy(alpha = .94f)), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    when {
                        session != null -> ResumeBar(edition, session)
                        replay != null -> {
                            Row(Modifier.fillMaxWidth().frontRowGlass(CircleShape)
                                .immersiveClickable({ edition.actions.song(replay) }).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Rounded.PlayArrow, stringResource(R.string.immersive_player_play), tint = ink)
                                Text(replay.title, style = Immersive.Body.homeDisplay().copy(color = ink),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        pick != null -> EditionPlay(edition, pick, 50.dp, Modifier.align(Alignment.End))
                    }
                }
            }
        }
    }
}

@Composable
internal fun RewindDay(edition: HomeEdition, index: Int, day: LocalDate) {
    val today = LocalDate.now()
    val locale = LocalConfiguration.current.locales[0]
    val heading = when (day) {
        today -> stringResource(R.string.recents_today)
        today.minusDays(1) -> stringResource(R.string.recents_yesterday)
        else -> remember(locale, day) { DateTimeFormatter.ofPattern("EEE, d MMM", locale).format(day) }
    }
    EditionHeading(heading, Modifier.editionArrival(edition, 3 + index)) {
        if (index == 0) EditionTextButton(stringResource(R.string.settings_section_history),
            Modifier.testTag("home_history"), edition.actions.history)
    }
}

@Composable
private fun ResumeBar(edition: HomeEdition, session: FrontRowSession) {
    val owner = LocalLifecycleOwner.current
    val visible = !com.music.spotui.ui.navigation.PlayerSheet.covering.value
    val ink = Immersive.OnArtwork
    val seed = edition.library
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Isolate the play clock in this capsule, not the whole Home. No idle timer while paused
    // or while the app is in the background. Reset before a different recording is exposed.
    val timing by key(session.uri, seed.elapsedMs, seed.durationMs) {
        produceState(seed.elapsedMs to seed.durationMs, session.playing, owner, visible, session.pending) {
            if (!visible || session.pending || seed.elapsedMs != null) return@produceState
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (SongPlayer.nowPlaying.value.uri == session.uri) {
                    val duration = SongPlayer.getDuration().takeIf { it > 0 }
                    val elapsed = SongPlayer.getCurrentPosition().coerceIn(0L, duration ?: Long.MAX_VALUE)
                    value = elapsed to duration
                    if (!session.playing) break
                    delay(900)
                }
            }
        }
    }
    val duration = timing.second
    val elapsed = timing.first
    val progress = animateFloatAsState(
        if (duration == null || duration <= 0 || elapsed == null) 0f else (elapsed.toFloat() / duration).coerceIn(0f, 1f),
        animationSpec = if (edition.reduced || !visible || !session.playing) snap() else tween(850),
        label = "listening position",
    )
    Row(Modifier.fillMaxWidth().frontRowGlass(CircleShape, selected = true)
        .testTag("home_rewind_resume")
        .immersiveClickable({ edition.actions.resume(session) }, enabled = !session.pending,
            pressedScale = if (edition.reduced) 1f else .97f)
        .heightIn(min = 58.dp).padding(start = 10.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(ink), contentAlignment = Alignment.Center) {
            GlyphSwap(session.playing) { active ->
                Icon(if (active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, tint = Immersive.Scrim,
                    contentDescription = stringResource(if (active) R.string.immersive_player_pause else R.string.immersive_front_row_resume))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(session.title, Modifier.titleMarquee(enabled = visible), style = Immersive.Body.homeDisplay().copy(color = ink, fontSize = 14.sp),
                maxLines = if (edition.reduced) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (duration != null && elapsed != null && duration > 0) Box(
                Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(ink.copy(alpha = .28f))) {
                Box(Modifier.matchParentSize().graphicsLayer {
                    scaleX = progress.value
                    transformOrigin = TransformOrigin(if (rtl) 1f else 0f, .5f)
                }.background(ink))
            }
        }
        if (elapsed != null) Text(formatDuration(elapsed.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()),
            style = Immersive.Caption.homeText().copy(color = ink, fontWeight = FontWeight.Bold))
    }
}

@Composable
internal fun HomePlayRow(edition: HomeEdition, listen: ListenHistory.Listen, index: Int, last: Int, timeline: Boolean) {
    val song = remember(listen) { listen.toHomeSong() } ?: return
    val current by remember(song.spotifyTrackId) { derivedStateOf {
        Graph.currentSongState.playingState.value && SongPlayer.nowPlaying.value.uri == "spotify:track:" + song.spotifyTrackId
    } }
    // Availability here is a hint only. Observe the in-memory index; never walk
    // the downloads directory from composition while the index is initialising.
    val unavailable = HiddenSongs.isHidden(song.spotifyTrackId) ||
        (Connection.offline && OfflineStore.tracks[song.spotifyTrackId]?.let {
            !StrictLosslessPref.onlyOn || com.music.spotui.data.offline.allowsDownloadedTrackInFlacOnly(it.file, it.isEpisode)
        } != true)
    val ink = Immersive.Text
    val narrow = LocalDensity.current.fontScale > 1.3f || LocalConfiguration.current.screenWidthDp < 355
    val clock = if (timeline) {
        val context = LocalContext.current
        val config = LocalConfiguration.current
        remember(context, config, listen.startedAtMs) {
            android.text.format.DateFormat.getTimeFormat(context).format(Date(listen.startedAtMs))
        }
    } else null
    SwipeToQueue(song, modifier = Modifier.editionArrival(edition, 4 + index),
        enabled = !edition.reduced && !Connection.offline, style = immersiveSwipeStyle().copy(row = Color.Transparent)) {
        Row(Modifier.fillMaxWidth().padding(start = Immersive.Gutter, end = 6.dp)
            .testTag("home_song_" + song.spotifyTrackId)
            .immersiveClickable({ edition.actions.song(song) }, onLongClick = { edition.actions.songMenu(song) },
                pressedScale = when { edition.reduced -> 1f; edition.fluid -> .971f; else -> .984f })
            .heightIn(min = 65.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (clock != null && !narrow) {
                Text(clock, Modifier.width(57.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = Immersive.Caption.homeText().copy(fontSize = 11.sp))
                Spacer(Modifier.width(18.dp).height(65.dp).drawBehind {
                    val x = center.x
                    val line = ink.copy(alpha = .24f)
                    if (index > 0) drawLine(line, Offset(x, 0f), Offset(x, center.y - 6.dp.toPx()), 1.dp.toPx())
                    if (index < last) drawLine(line, Offset(x, center.y + 6.dp.toPx()), Offset(x, size.height), 1.dp.toPx())
                    drawCircle(ink.copy(alpha = if (index == 0) .95f else .56f), 3.dp.toPx())
                })
                Spacer(Modifier.width(6.dp))
            }
            Box(Modifier.padding(vertical = 6.dp).size(if (timeline) 49.dp else 52.dp)
                .graphicsLayer { alpha = if (unavailable) .5f else 1f }) {
                ImmersiveCover(song.coverUri, Modifier.matchParentSize(), shape = RoundedCornerShape(12.dp))
                if (current) ImmersivePlayingBars(Modifier.align(Alignment.Center))
            }
            Column(Modifier.weight(1f).padding(horizontal = 11.dp, vertical = 5.dp)) {
                if (narrow && clock != null) Text(clock, style = Immersive.Caption.homeText())
                // Only a confirmed playing state earns the accent. No speculative highlight on tap.
                val target = when { current -> Immersive.inkOf(HomeAccent); unavailable -> Immersive.TextSecondary; else -> ink }
                val color = if (edition.fluid) animateColorAsState(target, tween(215), label = "home playback") else null
                Text(song.title, style = Immersive.Body.homeDisplay().copy(color = target),
                    color = ColorProducer { color?.value ?: target },
                    maxLines = if (narrow) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (song.singer.isNotBlank()) Text(song.singer,
                    style = Immersive.Subhead.homeText().copy(fontSize = 13.sp, lineHeight = 17.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(48.dp).immersiveClickable({ edition.actions.songMenu(song) },
                pressedScale = if (edition.reduced) 1f else .9f), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.immersive_shell_more), tint = ink.copy(alpha = .83f))
            }
        }
    }
}
