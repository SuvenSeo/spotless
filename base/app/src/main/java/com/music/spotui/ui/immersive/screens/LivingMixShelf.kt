/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.ask.AskLibrary
import com.music.spotui.data.ask.AskTrack
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.mix.LivingMix
import com.music.spotui.data.mix.LivingMixes
import com.music.spotui.data.mix.MixRules
import com.music.spotui.data.mix.MixSort
import com.music.spotui.data.mix.MixSource
import com.music.spotui.data.preferences.ContentFilters
import com.music.spotui.data.preferences.HiddenSongs
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveSongRow
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.pages.mixFilterLabel
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import com.music.spotui.ui.navigation.LivingMixRoute
import com.music.spotui.ui.screens.ContextViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** A mix with the songs it has at the moment. */
internal data class MixNow(val mix: LivingMix, val songs: List<SongsModel>) {
    val covers: List<String> get() = songs.asSequence().map { it.coverUri }.filter { it.isNotBlank() }.distinct().take(3).toList()
}

/** The mixes of the account signed in, none while they are being read. */
@Composable
internal fun rememberLivingMixes(): List<LivingMix> {
    val session by LibraryIndex.ready.collectAsState()
    val state by LivingMixes.state.collectAsState()
    LaunchedEffect(session) { LivingMixes.open(session) }
    return if (session != null && state.session == session) state.mixes else emptyList()
}

/**
 * The songs of [mixes] now, worked out off the main thread and again when the library, the
 * listening or the day changes. [known] stands until the first answer. [settleMs] lets a page draw first.
 */
@Composable
internal fun rememberMixesNow(mixes: List<LivingMix>, settleMs: Long = 0L, known: List<MixNow>? = null): List<MixNow>? {
    val index by AskLibrary.tracks.collectAsState()
    val rows by LibraryIndex.items.collectAsState()
    val session by LibraryIndex.ready.collectAsState()
    val wanted = mixes.isNotEmpty()
    // The songs come from the index "Ask your library" keeps: read from its file, built once if it never was.
    LaunchedEffect(session, wanted) {
        if (wanted && session != null) {
            delay(settleMs)
            AskLibrary.ensureBuilt()
        }
    }
    val day = LocalDate.now().toEpochDay()
    val hideExplicit = ContentFilters.hideExplicit
    val hideAi = ContentFilters.hideAiGuess
    val hidden = HiddenSongs.songs
    val now by produceState<List<MixNow>?>(known, mixes, index, rows, day, hideExplicit, hideAi, hidden) {
        if (mixes.isEmpty()) { value = emptyList(); return@produceState }
        // Several rows can change in a moment (a play counted, a download landing): once for them all.
        if (value != null) delay(400)
        value = withContext(Dispatchers.Default) {
            val nowMs = System.currentTimeMillis()
            mixes.map { mix ->
                MixNow(mix, MixRules.songs(mix, index, rows, nowMs, day) { track, row ->
                    !(hideExplicit && track.explicit) && !(hideAi && row?.guessedAi == true) && !HiddenSongs.isHidden(track.trackId)
                }.map { it.toMixSong() })
            }
        }
    }
    return now
}

/** The song as the player names it, so its row lights up while it plays. */
private fun AskTrack.toMixSong(): SongsModel = toSong().copy(
    id = "track:$trackId".hashCode() and 0x7fffffff,
    url = SongPlayer.buildSpotifyPlayQuery(trackId, title, artistLine),
)

/** Home's mixes as last worked out, so Home opened again has them from its first frame and keeps its place. */
private var lastHomeMixes: List<MixNow>? = null

/** The mixes to draw on Home: those kept there that have a song today. */
@Composable
internal fun rememberHomeMixes(): List<MixNow> {
    val all = rememberLivingMixes()
    val kept = remember(all) { all.filter { it.onHome } }
    // Another account's mixes are never in [kept], so what is left of them here is not drawn.
    val now = rememberMixesNow(kept, settleMs = 1_500L, known = lastHomeMixes)
    SideEffect { if (now != null) lastHomeMixes = now }
    // A mix just deleted or renamed is not drawn from the last answer.
    return remember(now, kept) { now.orEmpty().filter { it.songs.isNotEmpty() && it.mix in kept } }
}

/** Plays [now] from [song] on, as a list of its own: downloads, sources and Spotify are chosen as for any page. */
internal fun ContextViewModel.playMix(now: MixNow, song: SongsModel) {
    val first = now.songs.firstOrNull() ?: return
    // Spotify has no list for a mix. It is given the songs in order, under its first song's address.
    val page = ContextPageModel(uri = "spotify:track:${first.spotifyTrackId}", type = "liked-filtered",
        name = now.mix.name, coverUri = first.coverUri, tracks = now.songs)
    play(page, song)
}

@get:StringRes
internal val MixSource.labelRes: Int get() = when (this) {
    MixSource.EVERYTHING -> R.string.mix_source_everything
    MixSource.LIKED -> R.string.collection_liked_songs_title
    MixSource.DOWNLOADED -> R.string.mix_source_downloads
    MixSource.PLAYED -> R.string.mix_source_played
    MixSource.UNPLAYED -> R.string.mix_source_unplayed
}

@get:StringRes
internal val MixSort.labelRes: Int get() = when (this) {
    MixSort.DAILY -> R.string.mix_sort_daily
    MixSort.NEWEST -> R.string.mix_sort_newest
    MixSort.OLDEST -> R.string.mix_sort_oldest
    MixSort.MOST_PLAYED -> R.string.mix_sort_most
    MixSort.LEAST_PLAYED -> R.string.mix_sort_least
    MixSort.LONGEST_UNHEARD -> R.string.mix_sort_unheard
}

/** A mix's rule in one line: "Liked Songs · Not heard for 3 months · New pick every day". */
@Composable
internal fun mixRuleLine(mix: LivingMix): String {
    val filter = if (mix.words.isBlank()) null else mixFilterLabel(mix.words)
    return listOfNotNull(stringResource(mix.source.labelRes), filter, stringResource(mix.sort.labelRes)).joinToString(" · ")
}

/**
 * A living mix on Home: its name over its rule, a play button, and its songs three to a column,
 * the next column looking in from the side. The heading opens the rule.
 */
@Composable
internal fun LivingMixShelf(navController: NavController, now: MixNow) {
    val context = LocalContext.current
    val player: ContextViewModel = viewModel(key = "spotless:mixes")
    val currentId = Graph.currentSongState.songId.value
    val playing = Graph.currentSongState.playingState.value
    var menu by remember { mutableStateOf<SongsModel?>(null) }
    val columns = remember(now.songs) { now.songs.chunked(3) }
    Column(Modifier.fillMaxWidth().padding(bottom = 22.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).immersiveClickable(
                    onClick = { navController.navigate(LivingMixRoute.of(now.mix.id)) { launchSingleTop = true } },
                    pressedScale = .985f,
                ),
            ) {
                Text(now.mix.name, style = Immersive.Title.homeDisplay(), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                Text(mixRuleLine(now.mix), style = Immersive.Caption.homeText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(14.dp))
            MixPlayButton(now.mix.name) { player.playMix(now, now.songs.first()) }
        }
        LazyRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            itemsIndexed(columns, key = { _, column -> column.first().url }, contentType = { _, _ -> "mix-column" }) { _, column ->
                Column(Modifier.widthIn(max = 420.dp).fillParentMaxWidth(.88f)) {
                    column.forEach { song ->
                        ImmersiveSongRow(
                            song = song,
                            playing = song.id == currentId && playing,
                            current = song.id == currentId,
                            onClick = { player.playMix(now, song) },
                            onMore = { menu = song },
                        )
                    }
                }
            }
        }
    }
    menu?.let { song ->
        ImmersiveSongOptionsSheet(song = song, navController = navController, context = context, onDismiss = { menu = null })
    }
}

@Composable
internal fun MixPlayButton(name: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(48.dp).immersiveClickable(onClick = onClick, pressedScale = .9f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Immersive.Accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.mix_play, name),
                tint = Immersive.OnAccent, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
internal fun mixCount(songs: Int): String = pluralStringResource(R.plurals.mix_songs_now, songs, songs)
