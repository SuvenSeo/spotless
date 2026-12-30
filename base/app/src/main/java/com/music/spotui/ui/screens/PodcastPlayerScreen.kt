package com.music.spotui.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.di.Haptics
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.ArtworkFade
import com.music.spotui.ui.components.DevicesSheet
import com.music.spotui.ui.components.EpisodeOptionsSheet
import com.music.spotui.ui.components.NowPlayingVolume
import com.music.spotui.ui.components.PlayerFootGlyph
import com.music.spotui.ui.components.PlayerProgress
import com.music.spotui.ui.components.PodcastSpeedSheet
import com.music.spotui.ui.components.QueueSheet
import com.music.spotui.ui.components.SleepTimerSheet
import com.music.spotui.ui.components.StarAction
import com.music.spotui.ui.components.episodeClock
import com.music.spotui.ui.components.pressable
import com.music.spotui.ui.components.pullToDismiss
import com.music.spotui.ui.components.rememberFrameClock
import com.music.spotui.ui.components.speedLabel
import com.music.spotui.ui.components.titleMarquee
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A podcast skip, in milliseconds. */
private const val SKIP_MS = 15_000L

/**
 * The player, when a podcast episode plays: Spotify gives it its own controls — ±15 s instead of
 * previous / next, a speed selector, a sleep timer and no shuffle or repeat. Music keeps the
 * music player ([PlayerScreen]).
 *
 * The composition is the music player's, because an episode is the same page: the episode's
 * square artwork filling the screen under both bars (cropped to fill, never letterboxed), its own
 * blurred foot under the words, the title and the show, the bar, the transport, the volume and the
 * row at the foot.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun PodcastPlayerScreen(navController: NavController) {
    val context = LocalContext.current
    val state = Graph.currentSongState
    val np by SongPlayer.nowPlaying
    val title = state.title.value
    val showName = state.singer.value.ifBlank { np.contextName }
    // The largest variant Spotify has for the episode: the sleeve is the page here.
    val cover = app.myspoti.host.android.Covers.large(state.coverUri.value)
    val playing = state.playingState.value
    val episodeId = np.uri.removePrefix("spotify:episode:")
    val uri = "spotify:episode:$episodeId"
    val saved = SongPlayer.library[uri] == true
    androidx.compose.runtime.LaunchedEffect(uri) { SongPlayer.requestSaved(uri) }

    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val duration = SongPlayer.getDuration()
    val song = SongsModel(
        id = ("uri:$uri").hashCode() and 0x7fffffff,
        title = title,
        album = showName,
        singer = showName,
        coverUri = cover,
        url = "episode:$episodeId",
        durationMs = duration.toInt(),
    )

    if (showSpeed) PodcastSpeedSheet { showSpeed = false }
    if (showSleep) SleepTimerSheet { showSleep = false }
    if (showDevices) DevicesSheet { showDevices = false }
    if (showQueue) QueueSheet(contextName = showName) { showQueue = false }
    if (showMenu) EpisodeOptionsSheet(
        song = song,
        finished = false,
        onPlay = { SongPlayer.play() },
        onMarkFinished = { played ->
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching { Graph.api.setEpisodePlayed(uri, played) }
                }
            }
        },
        onOpen = { navController.navigate(com.music.spotui.ui.navigation.episodeRoute(episodeId, title)) },
        onOpenQueue = { showQueue = true },
        onDismiss = { showMenu = false },
    )

    // Pulled down anywhere, the player closes, as the music player does from the top of its list.
    val pullHolder = remember { arrayOfNulls<com.music.spotui.ui.components.PullToDismissState>(1) }
    val pullToClose = com.music.spotui.ui.components.rememberPullToDismiss {
        pullHolder[0]?.let { com.music.spotui.ui.navigation.PlayerSheet.pullDown = it.offset }
        com.music.spotui.ui.navigation.PlayerSheet.close()
    }.also { pullHolder[0] = it }
    com.music.spotui.ui.components.ClearSystemBars()

    Box(
        Modifier
            .fillMaxSize()
            // Black under everything: the sleeve covers it, and a cover still loading shows this
            // rather than the page behind the sheet.
            .background(Color.Black)
            .pullToDismiss(pullToClose)
            // Only while it is open: the sheet's own close animation carries the pull from there.
            .graphicsLayer { translationY = if (com.music.spotui.ui.navigation.PlayerSheet.open.value) pullToClose.offset else 0f },
    ) {
        // ---- The episode's sleeve: square, cropped to fill the screen, never letterboxed ----
        GlideImage(
            transition = CrossFade,
            model = cover.takeIf { it.isNotBlank() },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        ArtworkFade(cover)

        // ---- Top: the chevron back to the page, on the sleeve ----
        Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 2.dp)) {
            PlayerCloseChevron { com.music.spotui.ui.navigation.PlayerSheet.closeFromGesture() }
        }

        // ---- The foot: the words, the bar, the transport, the volume and the row ----
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                // Where the episode plays from, above the episode itself: a tap opens the show.
                Text(
                    text = stringResource(R.string.podcast_playing_from) + " " + showName,
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { openShow(np.contextUri, showName, navController) }
                        .titleMarquee(iterations = 1),
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                ) {
                    Column(Modifier.weight(1f).padding(end = 4.dp)) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 22.sp,
                            lineHeight = 26.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { navController.navigate(com.music.spotui.ui.navigation.episodeRoute(episodeId, title)) },
                        )
                        Text(
                            text = showName,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 15.sp,
                            lineHeight = 19.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { openShow(np.contextUri, showName, navController) }
                                .titleMarquee(iterations = 1),
                        )
                    }
                    StarAction(liked = saved, onClick = { SongPlayer.setSaved(uri, !saved) })
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = stringResource(R.string.episode_options),
                        tint = Color.White,
                        modifier = Modifier
                            .size(39.dp)
                            .clip(CircleShape)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showMenu = true }
                            .padding(7.dp),
                    )
                }

                PodcastProgress(playing = playing, uri = np.uri, duration = duration, modifier = Modifier.padding(horizontal = 24.dp))

                com.music.spotui.ui.components.PlaybackSpeedNote(
                    Color.White.copy(alpha = 0.7f),
                    com.music.spotui.ui.theme.AppAccent,
                    Modifier.padding(horizontal = 24.dp),
                )
                // Podcast transport: −15 s, play/pause, +15 s. No shuffle, no repeat: the official
                // app does not put them on an episode.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SkipIcon(back = true)
                    LoadedPodcastPlay(playing = playing)
                    SkipIcon(back = false)
                }
                val volume = com.music.spotui.ui.immersive.player.rememberPlayerVolume()
                if (com.music.spotui.data.preferences.PlayerVolumePref.on) NowPlayingVolume(
                    value = { volume.level.value },
                    onDrag = volume::drag,
                    onRelease = volume::release,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                )
                // Speed, sleep timer, the output (cast) and the queue: the episode's own row.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SpeedChip(label = stringResource(R.string.player_speed_chip, speedLabel(SongPlayer.speed.value))) { showSpeed = true }
                    PlayerFootGlyph(
                        icon = Icons.Rounded.Timer,
                        contentDescription = stringResource(R.string.player_sleep_timer),
                        onClick = { showSleep = true },
                        highlighted = SongPlayer.sleepEndsAt.value != null,
                    )
                    PlayerFootGlyph(
                        icon = com.music.spotui.ui.components.activeDeviceIcon(),
                        contentDescription = stringResource(R.string.immersive_player_devices),
                        onClick = { showDevices = true },
                    )
                    PlayerFootGlyph(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = stringResource(R.string.immersive_player_queue),
                        onClick = { showQueue = true },
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

/** The seek bar and the two clocks of an episode: h:mm:ss where a song has m:ss. */
@Composable
private fun PodcastProgress(playing: Boolean, uri: String, duration: Long, modifier: Modifier = Modifier) {
    var drag by remember { mutableStateOf<Float?>(null) }
    var position by remember { mutableStateOf(SongPlayer.getCurrentPosition()) }
    LaunchedEffect(playing, uri) {
        while (true) {
            position = SongPlayer.getCurrentPosition()
            if (!playing) break
            kotlinx.coroutines.delay(500)
        }
    }
    val frame = rememberFrameClock(playing, fps = 4)
    PlayerProgress(
        fraction = {
            frame.value
            drag ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        },
        positionMs = { drag?.let { (it * duration).toLong() } ?: position },
        durationMs = duration,
        playing = playing,
        loading = false,
        onDrag = { drag = it },
        onRelease = {
            val f = drag ?: return@PlayerProgress
            drag = null
            if (duration > 0) {
                position = (f * duration).toLong()
                SongPlayer.seekTo(position)
            }
        },
        modifier = modifier,
        format = ::episodeClock,
    )
}

/** ±15 s: the circular arrow with the number inside, as the official player draws it. */
@Composable
private fun SkipIcon(back: Boolean) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp).pressable(0.9f) {
        SongPlayer.skipBy(if (back) -SKIP_MS else SKIP_MS)
    }) {
        Icon(
            imageVector = if (back) Icons.Rounded.RotateLeft else Icons.Rounded.RotateRight,
            contentDescription = stringResource(if (back) R.string.player_back_15 else R.string.player_forward_15),
            tint = Color.White,
            modifier = Modifier.size(38.dp),
        )
        Text(
            text = "15",
            color = Color.White,
            fontSize = 11.sp,
            lineHeight = 11.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

/** Play/pause, the largest thing on the page, in the same footprint while the stream resolves. */
@Composable
private fun LoadedPodcastPlay(playing: Boolean) {
    com.music.spotui.ui.components.LoadedFade(SongPlayer.isBuffering, Modifier.size(76.dp)) { loading ->
        if (loading) Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                        if (playing) SongPlayer.pause() else SongPlayer.play()
                    },
            ) {
                com.music.spotui.ui.components.GlyphSwap(podcastPlayGlyph(playing)) { glyph: ImageVector ->
                    Icon(glyph, contentDescription = stringResource(if (playing) R.string.immersive_player_pause else R.string.immersive_player_play), tint = Color.White, modifier = Modifier.size(54.dp))
                }
            }
        }
    }
}

private fun podcastPlayGlyph(playing: Boolean) = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow

/** The speed, in a capsule: a tap opens the speeds. */
@Composable
private fun SpeedChip(label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(32.dp)
            .clip(CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                Haptics.click()
                onClick()
            }
            .padding(horizontal = 14.dp),
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Opens the show the episode belongs to; nothing happens when the context names no show. */
private fun openShow(contextUri: String, showName: String, navController: NavController) {
    val showId = episodeShowId(contextUri)
    if (showId.isNotBlank()) navController.navigate(com.music.spotui.ui.navigation.showRoute(showId, showName))
}

/** The show id carried by the played context ("spotify:show:<id>"), "" when there is none. */
internal fun episodeShowId(contextUri: String): String =
    contextUri.takeIf { it.startsWith("spotify:show:") }?.removePrefix("spotify:show:").orEmpty()
