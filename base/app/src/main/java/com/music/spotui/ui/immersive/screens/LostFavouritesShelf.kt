/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.Connection
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.history.HistoryCovers
import com.music.spotui.data.history.HistoryImporter
import com.music.spotui.data.history.HistorySong
import com.music.spotui.data.history.LostFavourites
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.preferences.HiddenSongs
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.di.Haptics
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveShelfCard
import com.music.spotui.ui.immersive.components.ImmersiveShelfCardWidth
import com.music.spotui.ui.immersive.components.dimmedArt
import com.music.spotui.ui.immersive.components.rememberNeedsConnection
import com.music.spotui.ui.immersive.components.saidAway
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Home draws its own feed first; the shelf stands well below it and can wait. */
private const val AFTER_HOME_MS = 1_500L

/** The last shelf worked out and the session it belongs to, for Home drawn again after another page. */
private var lastLost: Pair<Long, List<HistorySong>>? = null

/** The songs of the "Lost favourites" shelf, empty (and so no shelf) until there are any. */
@Composable
internal fun rememberLostFavourites(): List<HistorySong> {
    val account by LibraryIndex.ready.collectAsState()
    val changes by HistoryImporter.changes.collectAsState()
    // Home opened again shows it from the first frame: a shelf that joins later moves the place it was left at.
    val known = lastLost?.takeIf { it.first == account }?.second.orEmpty()
    return produceState(known, account, changes) {
        val token = account
        if (token == null) { value = emptyList(); return@produceState }
        delay(AFTER_HOME_MS)
        val lost: List<HistorySong> = withContext(Dispatchers.IO) {
            val owner = LibraryIndex.ownerKey
            if (owner == null || !ListenHistory.ownedBy(owner)) emptyList()
            else runCatching { LostFavourites.of(ListenHistory.all(), System.currentTimeMillis(), hidden = HiddenSongs::isHidden) }
                .getOrDefault(emptyList())
        }
        if (LibraryIndex.session != token) return@produceState
        val before = value.associate { it.listen.key to it.listen.cover }
        value = lost.withCovers(before.filterValues { it.isNotBlank() }.mapKeys { it.key.substringAfterLast(':') })
        lastLost = token to value
        val covers = HistoryCovers.find(lost)
        if (covers.isNotEmpty() && LibraryIndex.session == token) {
            value = lost.withCovers(covers)
            lastLost = token to value
        }
    }.value
}

/** The covers found for the songs that had none. */
internal fun List<HistorySong>.withCovers(covers: Map<String, String>): List<HistorySong> = map { song ->
    val cover = if (song.listen.cover.isBlank()) covers[song.listen.key.substringAfterLast(':')] else null
    if (cover == null) song else song.copy(listen = song.listen.copy(cover = cover))
}

/** Plays one song out of the record, as Home's own history rows do: from its download when there is no connection. */
internal fun playHistorySong(song: SongsModel, context: android.content.Context) {
    Haptics.click()
    if (!Connection.offline) {
        SongPlayer.playSong(song.url, context, songs = listOf(song), alone = true)
        return
    }
    val local = OfflineStore.tracks[song.spotifyTrackId]
    if (local != null && OfflineStore.isPlayableDownload(song.spotifyTrackId, StrictLosslessPref.onlyOn))
        LocalPlayer.play(listOf(OfflineStore.toLocalTrack(local)), 0)
    else Feedback.error(context, R.string.home_edition_offline)
}

/** "Lost favourites": songs once played a lot and not for half a year or more. */
@Composable
internal fun LostFavouritesShelf(navController: NavController, lost: List<HistorySong>) {
    val context = LocalContext.current
    val cards = remember(lost) { lost.mapNotNull { song -> song.listen.toHomeSong()?.let { song to it } } }
    if (cards.isEmpty()) return
    val month = remember { SimpleDateFormat("LLL yyyy", Locale.getDefault()) }
    var menu by remember { mutableStateOf<SongsModel?>(null) }
    HomeShelf(title = stringResource(R.string.history_lost_title)) {
        items(cards.size, key = { cards[it].second.spotifyTrackId }) { i ->
            val (song, model) = cards[i]
            val away = rememberNeedsConnection(model)
            ImmersiveShelfCard(
                title = model.title,
                subtitle = stringResource(
                    R.string.history_lost_card,
                    pluralStringResource(R.plurals.browse_plays, song.plays, song.plays), month.format(Date(song.lastMs)),
                ),
                imageUrl = model.coverUri,
                onClick = { playHistorySong(model, context) },
                onLongClick = { menu = model },
                textFont = HomeTextFont,
                titleFont = HomeDisplayFont,
                artworkModifier = Modifier.dimmedArt(away),
                modifier = Modifier.width(ImmersiveShelfCardWidth).saidAway(away).immersiveGlassSurface(Immersive.Card).padding(HomeCardInset),
            )
        }
    }
    menu?.let { song ->
        ImmersiveSongOptionsSheet(song = song, navController = navController, context = context, onDismiss = { menu = null })
    }
}
