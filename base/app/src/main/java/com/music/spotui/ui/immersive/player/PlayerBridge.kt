/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/PlayerHost.kt and PlayerState.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 *
 * Changes: only the shape is kept (a player screen that is given plain state and a set of
 * actions, and knows nothing about the engine). The state is filled from Myspoti's
 * CurrentSongState, SongPlayer and PlayerViewModel, read-only, and every action does what the
 * Classic player's does.
 */
package com.music.spotui.ui.immersive.player

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.art.Artwork
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.screens.SmartShuffle
import com.music.spotui.ui.screens.nowPlayingSong
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Repeat modes, as [SongPlayer.repeatMode] reports them. */
object ImmersiveRepeat {
    const val OFF = 0
    const val ALL = 1
    const val ONE = 2
    const val ONCE = 3
}

/**
 * What the Immersive player draws, with no engine behind it. [positionMs] is a provider: the
 * scrubber and the time labels call it every frame, so the screen does not recompose for it.
 */
@Immutable
data class ImmersivePlayerState(
    val title: String = "",
    val artist: String = "",
    /** The Spotify id of the track behind [title] and [artist] (blank for other songs): their artists are looked up from it. */
    val trackId: String = "",
    val album: String = "",
    val coverUrl: String = "",
    val playing: Boolean = false,
    val buffering: Boolean = false,
    /** The playhead in milliseconds, read per frame (SongPlayer.getCurrentPosition()). */
    val positionMs: () -> Long = { 0L },
    val durationMs: Long = 0L,
    /**
     * The length of the song a seek moves, read at the drop. Not [durationMs]: during a mix that is
     * the outgoing song's, and it follows the engine a poll late.
     */
    val seekLengthMs: (() -> Long)? = null,
    val shuffle: Boolean = false,
    /** Smart shuffle is on for the list that plays. */
    val smart: Boolean = false,
    /** [ImmersiveRepeat]. */
    val repeatMode: Int = ImmersiveRepeat.OFF,
    val liked: Boolean = false,
    val isEpisode: Boolean = false,
    val explicit: Boolean = false,
    /** An ad break: the page publishes no track, a label stands in for the title. */
    val adPlaying: Boolean = false,
    /** The list the music plays from (playlist, album, Liked Songs…), or blank. */
    val contextName: String = "",
    /** The other device the sound goes to, or null for this phone. */
    val deviceName: String? = null,
    /** The track as the options sheet wants it; null while nothing is known. */
    val song: SongsModel? = null,
    /**
     * A real crossfade going on: its outgoing cover is laid over [coverUrl] and the colours
     * blend; until half way [title], [artist] and the times are still the outgoing song's.
     */
    val blend: com.music.spotui.ui.components.SongBlend? = null,
    /** An AutoMix mix planned or playing (see [com.music.spotui.ui.components.rememberMixCue]), and its beat. */
    val mixCue: com.music.spotui.di.LocalPlayer.MixCue? = null,
    val mixPulse: com.music.spotui.ui.components.MixPulse? = null,
    /** Unlike [playing], this stays true while an accepted play request is loading. */
    val playbackRequested: Boolean = playing,
    /** The original sleeve remains available if a catalogue image fails to load. */
    val fallbackCoverUrl: String = "",
    /** The queue entry a touch belongs to, not its possibly repeated display title. */
    val occurrenceKey: String = trackId.ifBlank { song?.url.orEmpty() }.ifBlank { "$title|$artist" },
)

/** What the player does; nothing here touches the UI, the screen owns its sheets and panels. */
@Stable
class ImmersivePlayerActions(
    val playPause: () -> Unit = {},
    val next: () -> Unit = {},
    val previous: () -> Unit = {},
    val seekTo: (Long) -> Unit = {},
    val toggleShuffle: () -> Unit = {},
    val cycleRepeat: () -> Unit = {},
    val toggleLike: () -> Unit = {},
    /** Opens the album of the playing track. */
    val openAlbum: () -> Unit = {},
    /** Opens the artist of the playing track (a choice first when there are several). */
    val openArtist: () -> Unit = {},
    /** Opens one artist of the credit line directly. */
    val openArtistRef: (app.myspoti.api.ArtistRef) -> Unit = {},
    /** Closes the player (PlayerSheet.close()). */
    val close: () -> Unit = {},
)

/** The two, as [rememberImmersivePlayer] returns them. */
@Immutable
data class ImmersivePlayerBridge(val state: ImmersivePlayerState, val actions: ImmersivePlayerActions)

/**
 * Fills the player's state from Myspoti's playback (read-only) and wires its actions to the
 * same calls the Classic player makes. Needs the [navController] for the artist and album pages.
 */
@Composable
fun rememberImmersivePlayer(navController: NavController): ImmersivePlayerBridge {
    val vm: PlayerViewModel = viewModel()
    val context = LocalContext.current
    val np by SongPlayer.nowPlaying
    val playingUid by remember {
        androidx.compose.runtime.derivedStateOf { SongPlayer.engineQueue.value.currentUid }
    }
    val title = vm.currentSongTitle.value
    val singer = vm.currentSongSinger.value
    val cover = vm.currentSongCoverUri.value
    val album = vm.currentSongAlbum.value
    val playing = vm.currentSongPlayingState.value
    val songId = vm.currentSongId.value
    val liked = vm.likeState.value
    val shuffle = vm.shuffleState.value
    val smart = SmartShuffle.on.value != null && SmartShuffle.on.value == np.contextUri
    val smartScope = rememberCoroutineScope()
    val repeat = SongPlayer.repeatMode.value
    val buffering = SongPlayer.isBuffering
    val adPlaying = SongPlayer.adPlaying
    val episode = SongPlayer.isEpisode
    val device = SongPlayer.activeDevice.value?.name

    // The length is plain data in the engine, not Compose state: asked again until it changes
    // (a track still loading reports 0), then left alone.
    var duration by remember { mutableLongStateOf(SongPlayer.getDuration()) }
    LaunchedEffect(songId, np.uri, playingUid) {
        while (true) {
            val d = SongPlayer.getDuration()
            if (d != duration) duration = d
            delay(if (d > 0L) 1_500L else 300L)
        }
    }

    // The words follow what is heard: the song going out until half way through a crossfade.
    // The full-screen sleeve: what the app has drawn at once, then the largest size a catalogue
    // publishes for this recording swapped in when it comes back (Artwork). Spotify's 640 px
    // filling a phone is an upscale; podcasts keep their own cover, no catalogue carries it.
    val confirmedTrackId = com.music.spotui.ui.viewmodel.confirmedTrackIdForDisplay(np.uri, songId)
    val artLookup = remember(confirmedTrackId, title, singer, album, episode) {
        // The full-screen sleeve uses this same Spotify identity. A hash of the UI song id
        // gives the same song two lookup keys, and cannot be used for a catalogue ISRC query.
        if (episode) null else Artwork.lookup(confirmedTrackId, title, singer, album)
    }
    var sleeve by remember(artLookup, cover) { mutableStateOf(Artwork.cover(artLookup, cover)) }
    LaunchedEffect(artLookup, cover) {
        artLookup?.let { lookup -> Artwork.resolve(lookup, cover)?.let { sleeve = it } }
    }

    val blend = com.music.spotui.ui.components.rememberSongBlend()
    val outgoing = blend?.takeIf { it.outgoingWords }
    val mixCue = com.music.spotui.ui.components.rememberMixCue()
    val mixPulse = com.music.spotui.ui.components.rememberMixPulse(mixCue)
    val state = ImmersivePlayerState(
        title = outgoing?.song?.title ?: title,
        artist = outgoing?.song?.artist ?: singer,
        trackId = confirmedTrackId,
        occurrenceKey = "$playingUid|$songId|${np.uri}|${outgoing != null}|$adPlaying",
        album = album,
        coverUrl = sleeve,
        fallbackCoverUrl = Artwork.cover(null, cover),
        playing = playing,
        buffering = buffering,
        positionMs = remember(outgoing) { outgoing?.let { o -> { o.positionMs() } } ?: { SongPlayer.getCurrentPosition() } },
        durationMs = outgoing?.song?.durationMs ?: duration,
        seekLengthMs = SongPlayer::getDuration,
        shuffle = shuffle,
        smart = smart,
        repeatMode = repeat,
        liked = liked,
        isEpisode = episode,
        explicit = np.explicit,
        adPlaying = adPlaying,
        contextName = np.contextName.ifBlank { SongPlayer.knownContextName(np.contextUri) }.ifBlank { album },
        deviceName = device,
        song = if (title.isBlank()) null else nowPlayingSong(vm),
        blend = blend,
        mixCue = mixCue,
        mixPulse = mixPulse,
        playbackRequested = SongPlayer.playbackRequested,
    )

    // Read at the moment of the tap, not captured: the lambdas below live as long as the screen.
    val actions = remember(vm, navController) {
        ImmersivePlayerActions(
            playPause = {
                // The same optimistic update as the Classic player: the glyph flips at once.
                val nowPlaying = vm.currentSongPlayingState.value || SongPlayer.playbackRequested
                if (nowPlaying) SongPlayer.pause() else SongPlayer.play()
                vm.updateSongState(
                    vm.currentSongCoverUri.value,
                    vm.currentSongTitle.value,
                    vm.currentSongSinger.value,
                    !nowPlaying,
                    vm.currentSongId.value,
                    vm.currentSongIndex.value,
                    vm.currentSongAlbum.value,
                )
            },
            next = { SongPlayer.swipeNext() },
            previous = { SongPlayer.previous() },
            seekTo = { SongPlayer.seekTo(it) },
            // As in the Classic player: off → shuffle → smart shuffle (playlists, Liked Songs) → off.
            toggleShuffle = {
                val ctx = SongPlayer.nowPlaying.value.contextUri
                when {
                    SmartShuffle.on.value != null && SmartShuffle.on.value == ctx -> { SmartShuffle.on.value = null; vm.updateShuffleState(false) }
                    vm.shuffleState.value && SmartShuffle.canPlay(ctx) -> {
                        SmartShuffle.on.value = ctx
                        com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.smart_shuffle_on))
                        smartScope.launch {
                            if (!SmartShuffle.startFor(ctx, SongPlayer.currentTrackId)) {
                                SmartShuffle.on.value = null
                                com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.page_load_failed))
                            }
                        }
                    }
                    else -> vm.updateShuffleState(!vm.shuffleState.value)
                }
            },
            cycleRepeat = { SongPlayer.cycleRepeat() },
            toggleLike = {
                val on = !vm.likeState.value
                vm.updateLikeState(on)
                if (on) com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.immersive_player_added_to_liked))
            },
            openAlbum = {
                com.music.spotui.ui.screens.openNowPlayingAlbum(vm, vm.currentSongSinger.value, smartScope) { navController.navigate(it) }
            },
            openArtist = {
                vm.goToArtist(SongPlayer.currentTrackId, vm.currentSongSinger.value) { route -> navController.navigate(route) }
            },
            openArtistRef = { a -> navController.navigate(com.music.spotui.ui.components.ArtistChooser.routeOf(a)) },
            close = PlayerSheet::closeFromGesture,
        )
    }
    return ImmersivePlayerBridge(state, actions)
}
