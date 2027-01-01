/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.music.spotui.data.Connection
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.Lyrics
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.player.ImmersivePlayer
import com.music.spotui.ui.immersive.player.ImmersivePlayerActions
import com.music.spotui.ui.immersive.player.ImmersivePlayerState
import com.music.spotui.ui.immersive.player.playerTouchShield
import com.music.spotui.ui.immersive.screens.FrontRowSession
import com.music.spotui.ui.immersive.screens.ImmersiveContextPage
import com.music.spotui.ui.immersive.screens.ImmersiveHomeContent
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.layerBackdrop
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.ContextViewModel
import com.music.spotui.ui.viewmodel.LyricsViewModel
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.MutableStateFlow

/** The page a capture opens on. */
internal enum class CaptureScreen(val route: String) {
    /** The generated pages. */
    BUSY(Routes.Home.route),
    HOME(Routes.Home.route),
    SEARCH(Routes.Search.route),
    PLAYLIST("playlist"),
    SETTINGS(Routes.Settings.route),

    /** Pages laid out as Apple Music's Search and New, for setting the glass beside Apple's ([AppleSearchScene]). */
    APPLE_SEARCH(Routes.Search.route),
    APPLE_NEW(Routes.Home.route),
}

/** Made-up music with covers drawn here, for the app's own screens. Nothing in it is asked of a network. */
internal class CaptureFixture(private val app: Context) {
    private val covers = List(PALETTE.size) { cover(it, 640) }

    private val songs = List(22) { i ->
        val live = if (i >= NAMES.size) " (Live)" else ""
        SongsModel(
            i + 1, NAMES[i % NAMES.size] + live, "Colour Study", PEOPLE[(i * 3) % PEOPLE.size], covers[(i * 3) % covers.size],
            "spotify:track:capture$i", durationMs = 158_000 + i * 7_300 % 94_000,
        )
    }

    private val current = songs[0].copy(coverUri = covers[5], singer = ARTIST)

    val playlist = ContextPageModel(
        uri = "spotify:playlist:capture", type = "playlist", name = "Night Ferry", coverUri = cover(2, 1200),
        description = "Slow songs for the last boat home.", ownerName = "Mira Fields", metaLine = "${songs.size} songs", tracks = songs,
    )

    val home = HomeFeedModel(
        greeting = "Good evening",
        sections = listOf(
            HomeSection("", List(6) { mix(it, "Mix") }),
            HomeSection("Made for you", List(6) { mix(it + 6, "A mix for tonight") }, uri = "capture:made"),
            HomeSection("New albums", List(7) { album(it) }, uri = "capture:albums"),
            HomeSection("Late evening", List(6) { mix(it + 3, "Quiet and slow") }, uri = "capture:late"),
        ),
    )

    val session = FrontRowSession("spotify:track:capture0", SONG, ARTIST, covers[5], playing = true)

    val playing = ImmersivePlayerState(
        title = SONG, artist = ARTIST, album = "Colour Study", coverUrl = cover(5, 1200), playing = true,
        positionMs = { 74_000L }, durationMs = 214_000L, liked = true, contextName = "Night Ferry", song = current,
    )

    private fun mix(i: Int, line: String) =
        HomeItem.Playlist(MIXES[i % MIXES.size], covers[(i + 1) % covers.size], line, id = "capturemix$i")

    private fun album(i: Int) = HomeItem.Album(
        id = "capturealbum$i", name = NAMES[(i + 3) % NAMES.size], imageUrl = covers[(i * 5 + 2) % covers.size],
        subtitle = PEOPLE[i % PEOPLE.size], artists = PEOPLE[i % PEOPLE.size],
    )

    /** The queue panel's own source. On the main thread. */
    fun fillQueue() {
        fun row(song: SongsModel, provider: String) = SongPlayer.QueueItem(song, song.url, "row${song.id}", provider)
        queue.value = SongPlayer.EngineQueue(
            current = current,
            queued = songs.subList(1, 4).map { row(it, "queue") },
            nextUp = songs.subList(4, 14).map { row(it, "context") },
        )
        nowPlaying.value = SongPlayer.NowPlaying(contextName = "Night Ferry")
    }

    /** Search's tiles, as if they had been read before: the page shows them without asking again first. */
    fun fillBrowse() {
        val tiles = GENRES.mapIndexed { i, name ->
            listOf("capture:genre$i", name, "#%06X".format(PALETTE[i % PALETTE.size].first.toArgb() and 0xFFFFFF), covers[(i + 3) % covers.size])
        }
        Class.forName("com.music.spotui.ui.immersive.screens.ImmersiveSearchBrowseKt")
            .getDeclaredField("knownCategories").apply { isAccessible = true }.set(null, tiles)
    }

    /** A cover out of two colours, a disc and stripes, as a file address. */
    private fun cover(seed: Int, side: Int): String {
        val (from, to) = PALETTE[seed % PALETTE.size]
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val whole = side.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, whole, whole, from.toArgb(), to.toArgb(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, whole, whole, paint)
        paint.shader = null
        paint.color = PALETTE[(seed + 4) % PALETTE.size].first.copy(alpha = 0.75f).toArgb()
        val stripe = whole / 9f
        repeat(3) { n ->
            val left = stripe * (1 + n * 2)
            canvas.drawRect(left, 0f, left + stripe * 0.6f, whole, paint)
        }
        paint.color = android.graphics.Color.argb(217, 255, 255, 255)
        canvas.drawCircle(whole * 0.72f, whole * 0.45f, whole * 0.18f, paint)
        val file = File(app.cacheDir, "capture-cover-$seed-$side.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return Uri.fromFile(file).toString()
    }

    @Suppress("UNCHECKED_CAST")
    companion object {
        private val queue get() = SongPlayer.engineQueue as MutableState<SongPlayer.EngineQueue>
        private val nowPlaying get() = SongPlayer.nowPlaying as MutableState<SongPlayer.NowPlaying>

        fun emptyQueue() {
            queue.value = SongPlayer.EngineQueue()
            nowPlaying.value = SongPlayer.NowPlaying()
        }

        /** No song by name: with one, the lyrics panel looks its words up and finds nothing, in place of the made-up ones. */
        fun unnameSong() = Graph.currentSongState.updateSongState("", "", "", false, 0, 0, "")

        /**
         * Whether the screens think there is a network: without one they dim everything not downloaded.
         * Where it cannot be set, the pictures are only dimmer.
         */
        fun showOnline(online: Boolean) = runCatching {
            val up = Connection::class.java.getDeclaredField("networkUp\$delegate").apply { isAccessible = true }.get(Connection)
            (up as MutableState<Boolean>).value = online
        }.onFailure { Log.w("LiquidGlassCapture", "The network flag could not be set", it) }
    }
}

@Composable
internal fun CapturePlaylist(nav: NavController, made: CaptureFixture) {
    val vm: ContextViewModel = viewModel()
    val page = remember(made) { Response.Success(made.playlist) }
    ImmersiveContextPage(nav, vm, page, pageType = made.playlist.type)
}

@Composable
internal fun CaptureHome(nav: NavController, made: CaptureFixture) {
    var facet by remember { mutableStateOf("") }
    val feed = remember(made) { Response.Success(made.home) }
    ImmersiveHomeContent(nav, feed, facet, made.session, emptyList(), selectFacet = { facet = it }, retry = {})
}

/** The player as its overlay shows it: over everything, on a recording of its own for the glass. */
@Composable
internal fun CapturePlayer(nav: NavController, made: CaptureFixture, glass: Boolean) {
    val lyrics: LyricsViewModel = viewModel()
    remember(lyrics) {
        (lyrics.state as MutableStateFlow<LyricsViewModel.State>).value =
            LyricsViewModel.State.Loaded(Lyrics(WORDS, synced = true, language = "en"))
        lyrics
    }
    val actions = remember { ImmersivePlayerActions() }
    val page = rememberImmersiveBackdrop()
    CompositionLocalProvider(LocalImmersiveBackdrop provides if (glass) page else null) {
        Box(Modifier.fillMaxSize().layerBackdrop(page).playerTouchShield()) {
            ImmersivePlayer(made.playing, actions, Modifier.fillMaxSize(), navController = nav)
        }
    }
}

@Composable
internal fun CaptureDialog(onDismiss: () -> Unit) {
    ImmersiveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clear the queue?") },
        text = { Text("The songs you added are taken out. The one playing goes on.") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Clear", style = Immersive.BodyStrong.copy(color = Immersive.AccentInk)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", style = Immersive.BodyStrong) } },
    )
}

private val MIXES = listOf("Night Ferry", "Daylight Mix", "Slow Kitchen", "Rain on Glass", "Long Way Home", "First Coffee", "Neon Garden")

private val GENRES = listOf("Late Night", "Sunday Slow", "Dance Floor", "Acoustic", "Focus", "Road Trip", "Rainy Day", "New Voices", "Brass", "Strings", "Sunrise")

private val WORDS = listOf(
    LyricLine(0, "Paper lanterns over the water"),
    LyricLine(4_000, "One for every window still awake"),
    LyricLine(8_000, "You were counting them in colours"),
    LyricLine(12_000, "I was counting the steps we'd take"),
    LyricLine(16_000, "Carry the evening, carry it slowly"),
    LyricLine(20_000, "Let the harbour keep the time"),
    LyricLine(24_000, "If the last boat leaves without us"),
    LyricLine(28_000, "We'll be walking by its light"),
)
