/*
 * The Radio tab's page: Apple Music's Radio tab, composed from what this app's radio module
 * (com.music.spotui.radio) already knows — radio-browser.info's most played stations, the
 * favourites kept on this phone, and its own play path ([RadioPlayer]) — plus the artists
 * behind your last songs, whose row starts a station for that artist.
 */
package com.music.spotui.ui.navigation

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import com.music.spotui.di.rememberSpotlessHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.RecentItem
import com.music.spotui.data.preferences.getRecentItems
import com.music.spotui.di.Graph
import com.music.spotui.radio.RadioBrowserApi
import com.music.spotui.radio.RadioFavoritesStore
import com.music.spotui.radio.RadioPlayer
import com.music.spotui.radio.RadioStation
import com.music.spotui.radio.ui.stationSubtitle
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.pages.ImmersivePage
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * The Radio tab: "Start radio" over the stations you saved, an artist row per artist you last
 * played (each starts that artist's station), and the directory's most played stations. "Browse
 * stations" opens Live Radio for a search and the genre pills.
 *
 * It is a tab's own page, so it has no back button; the station rows, favourites and playback are
 * the Live Radio ones, and nothing here talks to a backend of its own.
 */
@Composable
fun RadioPage(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberSpotlessHapticFeedback()

    // The directory's answer: a new attempt re-asks it.
    var attempt by remember { mutableIntStateOf(0) }
    var directoryUnavailable by remember { mutableStateOf(false) }
    val popular by produceState(RadioBrowserApi.curatedPopular, attempt) {
        directoryUnavailable = false
        value = RadioBrowserApi.curatedPopular
        try {
            val top = RadioBrowserApi.topStations(limit = 30)
            val names = RadioBrowserApi.curatedPopular.map { it.name.lowercase() }.toSet()
            // The curated stations stay where they were drawn and the directory's answer comes in
            // under them: replacing the list moved every row under a finger about to tap one.
            value = (RadioBrowserApi.curatedPopular + top.filterNot { it.name.lowercase() in names })
                .distinctBy { it.stationUuid }
        } catch (_: java.io.IOException) {
            directoryUnavailable = true
        }
    }

    val favourites = RadioFavoritesStore.list()
    val artists = remember { recentArtists(context) }
    val nowPlayingArtist = Graph.currentSongState.singer.value.trim()
    val seed = nowPlayingArtist.ifBlank { artists.firstOrNull()?.name.orEmpty() }
    var stationRequest by remember { mutableStateOf<Job?>(null) }
    val playStation: (RadioStation) -> Unit = { station ->
        stationRequest?.cancel()
        RadioPlayer.play(station)
    }
    val startRadio: (String, Boolean) -> Unit = { query, allowPopularFallback ->
        stationRequest?.cancel()
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        stationRequest = scope.launch {
            val station = try {
                val match = query.takeIf { it.isNotBlank() }
                    ?.let { RadioBrowserApi.search(query = it, limit = 1).firstOrNull() }
                match ?: popular.firstOrNull().takeIf { allowPopularFallback }
            } catch (_: java.io.IOException) {
                if (!allowPopularFallback) {
                    com.music.spotui.ui.feedback.Feedback.show(context, R.string.live_radio_error)
                    return@launch
                }
                popular.firstOrNull().takeIf { allowPopularFallback }
            }
            if (station != null) RadioPlayer.play(station)
            else if (query.isNotBlank() && !allowPopularFallback) {
                com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.radio_artist_no_match, query))
            }
        }
    }

    // The artist's own radio when Spotify has one for them, else a station found by their name.
    val startArtist: (RadioArtist) -> Unit = { artist ->
        if (artist.id.isBlank()) startRadio(artist.name, false)
        else {
            stationRequest?.cancel()
            stationRequest = scope.launch {
                val playlist = Graph.api.radioPlaylistId("spotify:artist:${artist.id}")
                // Another row was tapped, or the page was left, while Spotify was asked.
                ensureActive()
                if (playlist.isNullOrBlank()) startRadio(artist.name, false)
                else {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    navController.navigate(playlistRoute(playlist, artist.name))
                }
            }
        }
    }

    ImmersivePage(
        title = stringResource(R.string.radio_tab_title),
        subtitle = stringResource(R.string.radio_page_subtitle),
        onBack = null,
    ) {
        item(key = "radio:start") {
            Column(Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp)) {
                ImmersiveButton(
                    text = stringResource(R.string.radio_start_title),
                    icon = Icons.Rounded.PlayArrow,
                    filled = true,
                    onClick = { startRadio(seed, true) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                // What the button will start, before it is tapped.
                Text(
                    text = if (seed.isBlank()) {
                        stringResource(R.string.radio_start_top)
                    } else {
                        stringResource(R.string.radio_start_for_artist, seed)
                    },
                    style = Immersive.Subhead,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (artists.isNotEmpty()) {
            item(key = "radio:artists-header") { SectionHeader(stringResource(R.string.radio_artist_section)) }
            items(artists, key = { "radio:artist:" + it.name.lowercase() }) { artist ->
                ImmersiveListRow(
                    title = artist.name,
                    subtitle = stringResource(if (artist.id.isBlank()) R.string.radio_artist_station_hint else R.string.browse_radio_artist_hint),
                    imageUrl = artist.image,
                    round = true,
                    onClick = { startArtist(artist) },
                )
            }
        }

        if (favourites.isNotEmpty()) {
            item(key = "radio:saved-header") { SectionHeader(stringResource(R.string.radio_your_stations)) }
            items(favourites, key = { "radio:saved:" + it.stationUuid }) { StationRow(it, playStation) }
        }

        item(key = "radio:popular-header") { SectionHeader(stringResource(R.string.live_radio_popular)) }
        items(popular, key = { "radio:" + it.stationUuid }) { StationRow(it, playStation) }
        if (directoryUnavailable) {
            item(key = "radio:failed") {
                ImmersiveMessageState(
                    message = stringResource(R.string.live_radio_error),
                    actionLabel = stringResource(R.string.home_retry),
                    onAction = { attempt++ },
                )
            }
        }

        item(key = "radio:browse") {
            ImmersiveButton(
                text = stringResource(R.string.radio_browse_stations),
                onClick = { navController.navigate(Routes.LiveRadio.route) },
                modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 16.dp),
            )
        }
    }
}

/** An artist the Radio page can start: [id] is blank when only the name is known. */
internal data class RadioArtist(val name: String, val id: String, val image: String?)

/**
 * The artists opened in Search and the ones behind the songs and albums opened there, most recent
 * first, each once. A playlist's owner and a podcast's publisher are not artists, so those two
 * kinds of entry are passed over.
 */
private fun recentArtists(context: Context): List<RadioArtist> = radioArtists(getRecentItems(context))

internal fun radioArtists(recents: List<RecentItem>): List<RadioArtist> {
    val found = recents.mapNotNull { item ->
        when (item.type) {
            "artist" -> RadioArtist(item.name.trim(), item.key.takeIf { it != item.name }.orEmpty(), item.image.ifBlank { null })
            "song", "album" -> RadioArtist(firstArtist(item.singer), "", item.image.ifBlank { null })
            else -> null
        }?.takeIf { it.name.isNotBlank() }
    }
    // An artist met both ways keeps the entry that knows who they are, in the more recent place.
    return found.groupBy { it.name.lowercase() }.values
        .map { same -> same.firstOrNull { it.id.isNotBlank() } ?: same.first() }
        .take(8)
}

/** The first name of an artist line; a comma that belongs to a name ("Tyler, The Creator") stays. */
private fun firstArtist(line: String): String {
    val names = line.split(", ")
    return if (names.size > 1 && names[1].startsWith("The ")) names[0].trim() + ", " + names[1].trim() else names[0].trim()
}

/** A station as a row: tap to play it, the heart saves it to this phone's favourites. */
@Composable
private fun StationRow(station: RadioStation, onPlay: (RadioStation) -> Unit) {
    val currentId by Graph.currentSongState.songId
    val current = currentId == RadioPlayer.songIdFor(station)
    val fav = RadioFavoritesStore.isFavorite(station.stationUuid)
    ImmersiveListRow(
        title = station.name,
        subtitle = stationSubtitle(station),
        imageUrl = station.favicon.ifBlank { null },
        round = false,
        onClick = { onPlay(station) },
        playing = current && Graph.currentSongState.playingState.value,
        trailing = {
            Icon(
                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = stringResource(if (fav) R.string.live_radio_unfavorite else R.string.live_radio_favorite),
                tint = if (fav) Immersive.Accent else Immersive.TextSecondary,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .immersiveClickable(onClick = { RadioFavoritesStore.toggle(station) }, pressedScale = 0.9f)
                    .padding(13.dp),
            )
        },
    )
}
