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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.music.spotui.data.Connection
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.AppUpdater
import com.music.spotui.data.api.Response
import com.music.spotui.data.api.UpdateChecker
import com.music.spotui.data.entity.AccountModel
import com.music.spotui.data.entity.AlbumsModel
import com.music.spotui.data.entity.ArtistOverviewModel
import com.music.spotui.data.entity.ArtistTrackUi
import com.music.spotui.data.entity.ArtistsModel
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.entity.HomeSection
import com.music.spotui.data.entity.LibraryEntry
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
import com.music.spotui.ui.immersive.screens.ImmersiveArtistScreen
import com.music.spotui.ui.immersive.screens.ImmersiveContextPage
import com.music.spotui.ui.immersive.screens.ImmersiveHomeContent
import com.music.spotui.ui.immersive.screens.ImmersiveLibraryScreen
import com.music.spotui.ui.immersive.screens.ImmersiveSearchScreen
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import com.music.spotui.ui.immersive.sheets.ImmersiveSleepTimerSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import com.music.spotui.ui.immersive.sheets.SpotlessUpdateSheet
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.layerBackdrop
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.ContextViewModel
import com.music.spotui.ui.screens.WelcomeScreen
import com.music.spotui.ui.viewmodel.ArtistViewModel
import com.music.spotui.ui.viewmodel.LibraryViewModel
import com.music.spotui.ui.viewmodel.LyricsViewModel
import com.music.spotui.ui.viewmodel.SearchViewModel
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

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

    /** The rest of the app's own pages, and the states a page passes through. */
    LIBRARY(Routes.Library.route),
    ALBUM(Routes.Album.route),
    ARTIST(Routes.Artist.route),
    HOME_LOADING(Routes.Home.route),
    HOME_ERROR(Routes.Home.route),
    PLAYLIST_LOADING("playlist"),
    PLAYLIST_ERROR("playlist"),
    PLAYLIST_EMPTY("playlist"),
    SEARCH_TYPED(Routes.Search.route),
}

/** What a capture opens over its page. */
internal enum class CaptureOver { SONG_MENU, SLEEP_TIMER, UPDATE, WELCOME }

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

    val emptyPlaylist = playlist.copy(
        uri = "spotify:playlist:captureempty", name = "First Coffee", description = "", metaLine = "0 songs", tracks = emptyList(),
    )

    val album = ContextPageModel(
        uri = "spotify:album:capture", type = "album", name = "Colour Study", coverUri = cover(5, 1200),
        ownerName = ARTIST, metaLine = "2026", releaseDate = "2026-05-15", label = "Small Hours Records",
        tracks = songs.take(NAMES.size).map { it.copy(singer = ARTIST, coverUri = covers[5]) },
    )

    /** The menu's song: with an id of its own, or most of its rows are switched off. */
    val menuSong = current.copy(spotifyTrackId = "capture000000000000000")

    val library = listOf(
        LibraryEntry(Api.HomeCache.LIKED_SONGS_ID, "Liked Songs", "", covers[2], isPlaylist = true),
    ) + List(MIXES.size + NAMES.size) { i ->
        if (i % 5 < 2 && i / 5 * 2 + i % 5 < MIXES.size) {
            val at = i / 5 * 2 + i % 5
            LibraryEntry(
                "capturelist$i", MIXES[at], "Playlist • Mira Fields", covers[(at + 1) % covers.size],
                isPlaylist = true, uri = "spotify:playlist:capturelist$i", pinned = i == 0,
            )
        } else {
            val artist = PEOPLE[i % PEOPLE.size]
            LibraryEntry(
                "capturelist$i", NAMES[i % NAMES.size], "Album • $artist", covers[(i * 3) % covers.size],
                isPlaylist = false, artists = artist, uri = "spotify:album:capturelist$i",
            )
        }
    }

    val followed = List(4) { ArtistsModel(PEOPLE[it + 1], covers[(it * 2 + 1) % covers.size], "captureartist$it") }

    val artist = ArtistOverviewModel(
        id = ARTIST_ID, name = ARTIST, verified = true, monthlyListeners = 1_284_000L,
        biography = "Three friends, one rented room over a newspaper stand, and songs written after the last train.",
        headerImage = cover(1, 1200), avatarImage = covers[1],
        topTracks = songs.take(8).mapIndexed { i, song -> ArtistTrackUi(song.copy(singer = ARTIST), 9_400_000L / (i + 1)) },
        popularReleases = List(8) { i -> release(i, ARTIST, if (i % 2 == 0) "album" else "single") },
        appearsOn = List(4) { i -> release(i + 8, PEOPLE[i + 1], "album") },
        relatedArtists = followed,
    )

    private fun release(i: Int, by: String, type: String) = AlbumsModel(
        id = 900 + i, artists = by, coverUri = covers[(i * 3 + 2) % covers.size], name = NAMES[(i + 4) % NAMES.size],
        time = "${2026 - i}-03-08", type = type, spotifyId = "capturerelease$i",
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

/** Home before its first answer, and when none came. Nothing plays yet: with a song on, its card stands in for the shimmer. */
@Composable
internal fun CaptureHomeState(nav: NavController, failed: Boolean) {
    val feed = remember(failed) { if (failed) Response.Error<HomeFeedModel>("timeout") else Response.Loading<HomeFeedModel>() }
    ImmersiveHomeContent(nav, feed, "", null, emptyList(), selectFacet = {}, retry = {})
}

/** The collection page showing [page], whatever state that is. */
@Composable
private fun CaptureState(nav: NavController, page: Response<ContextPageModel>, type: String) {
    val vm: ContextViewModel = viewModel()
    val shown = remember { page }
    ImmersiveContextPage(nav, vm, shown, pageType = type)
}

/** The collection page a [screen] asks for. */
@Composable
internal fun CaptureCollection(nav: NavController, made: CaptureFixture, screen: CaptureScreen) {
    when (screen) {
        CaptureScreen.ALBUM -> CaptureState(nav, Response.Success(made.album), "album")
        CaptureScreen.PLAYLIST_LOADING -> CaptureState(nav, Response.Loading(), "playlist")
        CaptureScreen.PLAYLIST_ERROR -> CaptureState(nav, Response.Error("timeout"), "playlist")
        CaptureScreen.PLAYLIST_EMPTY -> CaptureState(nav, Response.Success(made.emptyPlaylist), "playlist")
        else -> CapturePlaylist(nav, made)
    }
}

/** The library, its view model (the one the screen takes) holding made-up lists. */
@Composable
internal fun CaptureLibrary(nav: NavController, made: CaptureFixture) {
    val vm: LibraryViewModel = viewModel()
    val entries = remember(made) { Response.Success(made.library) }
    val account = remember { Response.Success(AccountModel(name = "Mira Fields")) }
    Hold(vm.entries, entries)
    Hold(vm.account, account)
    Hold(vm.followedArtists, made.followed)
    ImmersiveLibraryScreen(nav)
}

/** The artist page, its view model told that this artist is already loaded, so it asks for nothing. */
@Composable
internal fun CaptureArtist(nav: NavController, made: CaptureFixture) {
    val vm: ArtistViewModel = viewModel()
    remember(vm) {
        ArtistViewModel::class.java.getDeclaredField("loadedOverview").apply { isAccessible = true }.set(vm, ARTIST_ID)
        vm
    }
    val overview = remember(made) { Response.Success(made.artist) }
    Hold(vm.overview, overview)
    ImmersiveArtistScreen(nav, ARTIST, ARTIST_ID)
}

/** Search with words typed and an empty answer to them. The words are set, not searched for, so nothing is asked. */
@Composable
internal fun CaptureSearchTyped(nav: NavController) {
    val vm: SearchViewModel = viewModel()
    remember(vm) {
        vm.query = "qwertyuiop"
        vm
    }
    ImmersiveSearchScreen(nav)
}

/** Keeps [value] in a view model's own flow, also when its look-up comes back with nothing. */
@Composable
private fun <T> Hold(flow: StateFlow<T>, value: T) {
    val held = remember(flow, value) { (flow as MutableStateFlow<T>).also { it.value = value } }
    LaunchedEffect(held, value) { held.collect { if (it != value) held.value = value } }
}

/** The app's own sheets, and its first screen, over whatever page is up. Their buttons are never pressed here. */
@Composable
internal fun CaptureOverlay(over: CaptureOver, nav: NavController, made: CaptureFixture, onDismiss: () -> Unit) {
    when (over) {
        CaptureOver.SONG_MENU -> ImmersiveSongOptionsSheet(made.menuSong, nav, LocalContext.current, onDismiss)
        CaptureOver.SLEEP_TIMER -> ImmersiveSleepTimerSheet(onDismiss)
        // No file to download: the sheet would ask the network for its size.
        CaptureOver.UPDATE -> SpotlessUpdateSheet(
            remember { UpdateChecker.Release(version = "99.0.0", pageUrl = "", notes = UPDATE_NOTES) },
            AppUpdater.State.Idle, onUpdate = {}, onLater = onDismiss,
        )
        CaptureOver.WELCOME -> WelcomeScreen(onLogin = {})
    }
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

private const val ARTIST_ID = "captureartist"

private val UPDATE_NOTES = """
    Smoother scrolling: Long lists keep their pace, also while covers load.
    Library search: Finds a list by any of its words, in any order.
    Queue: Songs you add stay where you put them.
    Quieter updates: The download waits for Wi-Fi if you ask it to.
""".trimIndent()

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
