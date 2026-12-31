package com.music.spotui.ui.immersive.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.EpisodeOptionsSheet
import com.music.spotui.ui.components.PodcastSpeedSheet
import com.music.spotui.ui.components.spotifyUri
import com.music.spotui.ui.immersive.sheets.ImmersiveSleepTimerSheet
import com.music.spotui.ui.navigation.episodeRoute
import com.music.spotui.ui.navigation.showRoute
import com.music.spotui.ui.screens.episodeShowId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A podcast skip, in milliseconds. */
private const val SKIP_MS = 15_000L

/**
 * The player of a podcast episode in the Immersive look: the song player itself, in whichever
 * style is chosen, with an episode's controls in the transport's place ([PlayerEpisode]). The same
 * cover, backdrop, motion, queue and waiting states, so nothing here can fall behind the song's.
 *
 * The title opens the episode and the line under it the show; the star is the saved episodes'.
 */
@Composable
fun ImmersivePodcastPlayer(navController: NavController) {
    val bridge = rememberImmersivePlayer(navController)
    val np by SongPlayer.nowPlaying
    val title = bridge.state.title
    val showName = bridge.state.artist.ifBlank { np.contextName }
    val episodeId = np.uri.removePrefix("spotify:episode:")
    val uri = "spotify:episode:$episodeId"
    val saved = SongPlayer.library[uri] == true
    LaunchedEffect(uri) { SongPlayer.requestSaved(uri) }

    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Read at the moment of the tap: the actions below live as long as the player.
    val openEpisode by rememberUpdatedState { navController.navigate(episodeRoute(episodeId, title)) }
    val openShow by rememberUpdatedState {
        val showId = episodeShowId(np.contextUri)
        if (showId.isNotBlank()) navController.navigate(showRoute(showId, showName))
    }
    val toggleSaved by rememberUpdatedState { SongPlayer.setSaved(uri, !saved) }
    val song by rememberUpdatedState(
        SongsModel(
            id = ("uri:$uri").hashCode() and 0x7fffffff,
            title = title,
            album = showName,
            singer = showName,
            coverUri = Graph.currentSongState.coverUri.value,
            url = "episode:$episodeId",
            durationMs = bridge.state.durationMs.toInt(),
        ),
    )
    val actions = remember(bridge.actions) {
        ImmersivePlayerActions(
            playPause = bridge.actions.playPause,
            next = bridge.actions.next,
            previous = bridge.actions.previous,
            seekTo = bridge.actions.seekTo,
            toggleShuffle = bridge.actions.toggleShuffle,
            cycleRepeat = bridge.actions.cycleRepeat,
            toggleLike = { toggleSaved() },
            openAlbum = { openEpisode() },
            openArtist = { openShow() },
            openArtistRef = { openShow() },
            close = bridge.actions.close,
        )
    }
    val episode = remember {
        PlayerEpisode(
            back = { SongPlayer.skipBy(-SKIP_MS) },
            forward = { SongPlayer.skipBy(SKIP_MS) },
            openSpeed = { showSpeed = true },
            openSleep = { showSleep = true },
            menu = { openQueue, dismiss ->
                EpisodeOptionsSheet(
                    song = song,
                    finished = false,
                    onPlay = { SongPlayer.play() },
                    onMarkFinished = { played ->
                        val of = song.spotifyUri
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { Graph.api.setEpisodePlayed(of, played) } }
                        }
                    },
                    onOpen = { openEpisode() },
                    onOpenQueue = openQueue,
                    onDismiss = dismiss,
                )
            },
        )
    }

    CompositionLocalProvider(LocalPlayerEpisode provides episode) {
        ImmersivePlayer(
            // No catalogue knows an episode: no track to look artists, lyrics or a Canvas up by.
            state = bridge.state.copy(artist = showName, liked = saved, isEpisode = true, trackId = ""),
            actions = actions,
            navController = navController,
        )
    }

    if (showSpeed) PodcastSpeedSheet { showSpeed = false }
    if (showSleep) ImmersiveSleepTimerSheet { showSleep = false }
}
