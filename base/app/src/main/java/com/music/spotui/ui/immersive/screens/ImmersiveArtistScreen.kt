/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * app/src/main/java/com/music/bitchord/ui/screens/DetailScreen.kt at edc1e6f. Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.screens

import android.annotation.SuppressLint
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.AlbumsModel
import com.music.spotui.data.entity.ArtistOverviewModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.ArtistLikedSongsPref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.di.Graph
import com.music.spotui.di.Palette
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.ClearSystemBars
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCircleButton
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.ImmersiveShelf
import com.music.spotui.ui.immersive.components.ImmersiveShelfCard
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.immersiveDetailSkeleton
import com.music.spotui.ui.immersive.components.ImmersiveSkeletonSweep
import com.music.spotui.ui.immersive.shell.ImmersiveBarAction
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import com.music.spotui.ui.immersive.shell.immersiveTopBarHeight
import com.music.spotui.ui.immersive.motion.ImmersiveAlbumDestinationCover
import com.music.spotui.ui.immersive.motion.rememberImmersiveDestinationCover
import com.music.spotui.ui.immersive.queue.careerWalkItem
import com.music.spotui.ui.navigation.LocalPageSettled
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.navigation.careerWalkRoute
import com.music.spotui.ui.navigation.likedByArtistRoute
import com.music.spotui.ui.viewmodel.ArtistViewModel

internal fun LazyListScope.artistLikedSongsItem(visible: Boolean, count: Int, artist: String, onClick: () -> Unit) {
    if (!visible || count <= 0) return
    item(key = "liked-by-artist") {
        ArtistLikedRow(
            title = stringResource(R.string.artist_liked_songs),
            subtitle = pluralStringResource(R.plurals.artist_liked_songs_count, count, count, artist),
            onClick = onClick,
        )
    }
}

private const val MAX_ARTIST_SONGS = 10
private const val SONGS_PER_COLUMN = 4
private const val ARTIST_ROW_MAX_ITEMS = 5

/** The artist photo, very slightly taller than it is wide. */
private const val ARTIST_PHOTO_RATIO = 0.95f

/**
 * How far past the foot of the artist photo the name is allowed to hang: dropped clear of the
 * picture it sits on the faded page instead, which has nothing in it to compete.
 */
private val HeaderDrop = 44.dp

/** How far the artist name and everything under it sit above the usual [HeaderDrop]. */
private val ArtistHeaderLift = 64.dp

/** The artist action row: a large Play flanked by two smaller circles. */
private val PlayButton = 70.dp
private const val PLAY_ICON_SCALE = 0.56f
private val SideButton = 52.dp
private val ActionGap = 24.dp

/** A column of top songs is this share of the row, so the next one shows beside it. */
private const val TRACK_COLUMN_FRACTION = 0.88f
private val TrackColumnMaxWidth = 400.dp

private fun grouped(n: Long): String = "%,d".format(n)

/** "2024" or "2024-05-17" -> "2024". */
private fun releaseYear(album: AlbumsModel): String = album.year

/** "2024 · Single": what a release card says under its name. */
@Composable
internal fun releaseDetail(album: AlbumsModel): String {
    val kind = when (album.type.uppercase()) {
        "SINGLE" -> stringResource(R.string.album_type_single)
        "EP" -> stringResource(R.string.album_type_ep)
        "COMPILATION" -> stringResource(R.string.album_type_compilation)
        "" -> ""
        else -> stringResource(R.string.album_type_album)
    }
    return listOf(releaseYear(album), kind).filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * Artist page of the Immersive look: the photo full bleed up under the bar, dissolving into the
 * page with the name over it, then Shuffle, Play and Follow, the latest release, the top songs
 * paged four at a time, the discography shelves, who the artist appears with, similar artists and
 * the biography. Same [ArtistViewModel] and actions as the Classic page.
 */
@Composable
fun ImmersiveArtistScreen(navController: NavController, artistName: String, artistId: String = "") {
    val artistViewModel: ArtistViewModel = viewModel()
    val overview by artistViewModel.overview.collectAsState()

    LaunchedEffect(artistName, artistId) { artistViewModel.loadArtistOverview(artistName, artistId) }

    val modernHero = !Spotless13LookPref.on
    val page = Immersive.Page
    // Both the modern hero's last pixel and the content below use this same opaque surface.
    val artistPage = if (modernHero) page.compositeOver(Color.Black) else page
    // The picture of the card this page was opened from: its hero until the page has its own photo.
    val shared = rememberImmersiveDestinationCover().takeIf { modernHero }
    val photo = (overview as? Response.Success)?.data?.let { it.headerImage.ifBlank { it.avatarImage } }.orEmpty()
        .ifBlank { shared?.coverUrl.orEmpty() }
    // The photo's colour carries on under the whole page, kept on the theme's side so the theme's
    // own ink reads everywhere on it.
    val pageLight = rememberPageLight(photo, fallback = EditorialArtworkColor(artistPage, Immersive.Text))
    val light = Immersive.light
    val ground: () -> Color = remember(pageLight, modernHero, light, artistPage) {
        { if (modernHero) themedGround(pageLight.ground(), light) else artistPage }
    }
    // The photo runs to the screen's edges: the bars are cleared while the page is up, and the
    // clock and battery take the ink that reads on the photo, then on the bar once it has formed.
    var overArt by remember { mutableStateOf(true) }
    ClearSystemBars(
        darkIcons = if (overArt && photo.isNotBlank()) pageLight.palette.darkStatusIcons(overArt = true, veil = if (modernHero) .22f else .35f)
        else light,
    )
    BoxWithConstraints(Modifier.fillMaxSize().drawBehind { drawRect(ground()) }) {
        // Measured rather than read off the window, and capped against the window's own height so
        // a landscape window still shows the track list under the photo.
        val artHeight = (maxWidth / ARTIST_PHOTO_RATIO).coerceAtMost(maxHeight * 0.6f)
        when (val state = overview) {
            is Response.Loading -> ImmersiveSkeletonSweep { ArtistLoading(navController, artistName, artHeight, shared, artistPage, ground) }
            is Response.Error -> Box(Modifier.fillMaxSize()) {
                ImmersiveMessageState(
                    message = stringResource(R.string.page_load_failed),
                    actionLabel = stringResource(R.string.retry_button),
                    onAction = { artistViewModel.loadArtistOverview(artistName, artistId) },
                    modifier = Modifier.padding(top = immersiveTopBarHeight()),
                )
                ImmersiveTopBar(title = "", collapse = { 0f }, onBack = { navController.navigateUp() })
            }
            is Response.Success -> androidx.compose.runtime.CompositionLocalProvider(
                // The menus opened here carry a light tint of the page.
                com.music.spotui.ui.immersive.sheets.LocalSheetPageColour provides
                    pageLight.palette.ground.takeIf { modernHero && photo.isNotBlank() },
            ) {
                ArtistOverviewContent(navController, artistViewModel, state.data, artistName, artHeight, modernHero, artistPage, shared, ground, onOverArt = { overArt = it })
            }
        }
    }
}

/** The name is all the row that was tapped knew; the rest stands as shimmer. */
@Composable
private fun ArtistLoading(
    navController: NavController,
    artistName: String,
    artHeight: Dp,
    shared: ImmersiveAlbumDestinationCover?,
    page: Color,
    ground: () -> Color,
) {
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            contentPadding = PaddingValues(bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize().immersiveHazeSource(),
        ) {
            item(key = "header") {
                // The shimmer is not a title: it never moves the bar.
                val still = remember { androidx.compose.runtime.mutableFloatStateOf(Float.NaN) }
                if (shared == null) ArtistNameHeader(name = artistName, artHeight = artHeight, titleTop = still)
                else ArtistFullBleedHero(
                    imageUrl = shared.coverUrl,
                    tint = Palette.cachedSecond(shared.coverUrl) ?: Color(0xFF48464A),
                    page = page,
                    livePage = ground,
                    artworkModifier = shared.artworkModifier(),
                ) { ArtistNameHeader(name = artistName, artHeight = artHeight, titleTop = still, photoText = true) }
            }
            immersiveDetailSkeleton(isArtist = true)
        }
        ImmersiveTopBar(title = "", collapse = { 0f }, onBack = { navController.navigateUp() })
    }
}

/** The name, hung below where the photo ends, with [extra] (verified, listeners) under it. */
@Composable
internal fun ArtistNameHeader(
    name: String,
    artHeight: Dp,
    titleTop: androidx.compose.runtime.MutableFloatState,
    photoText: Boolean = false,
    extra: (@Composable () -> Unit)? = null,
) {
    Box(Modifier.fillMaxWidth()) {
        Spacer(Modifier.fillMaxWidth().height(artHeight + HeaderDrop - ArtistHeaderLift))
        Column(
            modifier = Modifier.align(Alignment.BottomCenter),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = name,
                style = Immersive.LargeTitle.copy(fontSize = 44.sp, lineHeight = 48.sp, fontWeight = FontWeight.ExtraBold,
                    shadow = if (photoText && !Immersive.light) ArtistHeroTextShadow else null),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = Immersive.Gutter + 8.dp, end = Immersive.Gutter + 8.dp, top = 14.dp, bottom = 7.dp)
                    // The bar folds in once the name has gone under it: it says where it is.
                    .onGloballyPositioned { titleTop.floatValue = it.positionInRoot().y },
            )
            extra?.invoke()
        }
    }
}

@SuppressLint("DefaultLocale")
@Composable
private fun ArtistOverviewContent(
    navController: NavController,
    artistViewModel: ArtistViewModel,
    overview: ArtistOverviewModel,
    artistName: String,
    artHeight: Dp,
    modernHero: Boolean,
    page: Color,
    shared: ImmersiveAlbumDestinationCover?,
    ground: () -> Color,
    onOverArt: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val tracks = overview.topTracks
    val displayName = overview.name.ifBlank { artistName }

    var menuSong by remember { mutableStateOf<SongsModel?>(null) }
    menuSong?.let { sel ->
        com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet(
            song = sel,
            navController = navController,
            context = context,
            onDismiss = { menuSong = null },
        )
    }
    var showArtistMenu by remember { mutableStateOf(false) }
    if (showArtistMenu) com.music.spotui.ui.components.ArtistOptionsSheet(
        artistId = overview.id,
        artistName = displayName,
        artistImage = overview.avatarImage.ifBlank { overview.headerImage },
        onDismiss = { showArtistMenu = false },
    )

    // Follow state straight from the user's library.
    var following by remember(overview.id) { mutableStateOf(false) }
    LaunchedEffect(overview.id) {
        val uris = tracks.map { "spotify:track:${it.song.spotifyTrackId}" } + "spotify:artist:${overview.id}"
        val res = SongPlayer.libraryContains(uris)
        following = "spotify:artist:${overview.id}" in res
    }
    // The user's liked songs by this artist: from the session cache, else loaded once in the background.
    val showLikedSongs = ArtistLikedSongsPref.on
    var likedCount by remember(overview.id, showLikedSongs) { androidx.compose.runtime.mutableIntStateOf(0) }
    if (showLikedSongs) LaunchedEffect(overview.id, displayName) {
        // Loaded only when requested, once per session across artist pages.
        val all = com.music.spotui.data.api.Api.LikedCache.tracks
            ?: run { kotlinx.coroutines.delay(800); com.music.spotui.data.api.Api.LikedCache.loadOnce().await() }
            ?: return@LaunchedEffect
        likedCount = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            all.count { song ->
                if (song.artistIds.isNotEmpty()) overview.id in song.artistIds
                else displayName.isNotBlank() && song.singer.split(", ").any { it.equals(displayName, ignoreCase = true) }
            }
        }
    }
    // The player's state is read where it is drawn (the actions row and the top songs), so a track
    // change or a pause redraws those items and not the page and its three shelf partitions.
    val isFollowing = SongPlayer.library["spotify:artist:${overview.id}"] ?: following
    val listState = rememberLazyListState()
    // Discography: albums, then singles and EPs; a release with no kind goes under "Popular releases".
    // Split once per page load, not at every recomposition of the list.
    val (albums, singles, untyped) = remember(overview.popularReleases) {
        val releases = overview.popularReleases
        Triple(
            releases.filter { it.type.lowercase() == "album" || it.type.lowercase() == "compilation" },
            releases.filter { it.type.lowercase() == "single" || it.type.lowercase() == "ep" },
            releases.filter { it.type.lowercase() !in setOf("album", "compilation", "single", "ep") },
        )
    }

    fun playTrackAt(index: Int) {
        if (index !in tracks.indices) return
        val songs = tracks.map { it.song }
        artistViewModel.updateQueue(songs)
        val s = songs[index]
        SongPlayer.playSong(s.url, context)
        artistViewModel.updateSongState(s.coverUri, s.title, s.singer, true, s.id, index)
    }

    // The bar's small title takes over once the name has gone under it: its own place, written by
    // its layout, so a two-line name times the moment instead of a guessed header height.
    val titleTop = remember { androidx.compose.runtime.mutableFloatStateOf(Float.NaN) }

    val artistImage = overview.headerImage.ifBlank { overview.avatarImage }
    // The card's picture stays up until the page has first come to rest, then the photo goes over
    // it. The card's is usually the round portrait and the photo a wide one: only when they are the
    // same picture does it travel back too, since a swap in mid-gesture would show.
    val settled by LocalPageSettled.current
    var arrived by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settled) { if (settled) arrived = true }
    val samePicture = shared != null && editorialArtworkKey(shared.coverUrl) == editorialArtworkKey(artistImage)
    val titleCollapse = rememberImmersiveArtworkCollapse(titleTop, listState = listState)
    val overArt by remember(titleCollapse) { derivedStateOf { titleCollapse() < .5f } }
    LaunchedEffect(overArt) { onOverArt(overArt) }
    var artistTint by remember(artistImage) { mutableStateOf(Palette.cachedSecond(artistImage) ?: Color(0xFF48464A)) }
    if (modernHero && artistImage.isNotBlank()) LaunchedEffect(artistImage) {
        Palette.secondColor(context, artistImage)?.let { artistTint = it }
    }

    val nameBlock: @Composable () -> Unit = {
        ArtistNameHeader(name = displayName, artHeight = artHeight, titleTop = titleTop, photoText = modernHero) {
            if (overview.verified) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Verified, contentDescription = null, tint = Immersive.Accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.verified_artist), style = Immersive.Subhead.copy(color = Immersive.Text, fontWeight = FontWeight.SemiBold))
            }
            overview.monthlyListeners?.let {
                val compact = android.icu.text.CompactDecimalFormat
                    .getInstance(java.util.Locale.getDefault(), android.icu.text.CompactDecimalFormat.CompactStyle.SHORT)
                    .format(it)
                Text(
                    text = stringResource(R.string.monthly_listeners_text, compact),
                    style = if (modernHero) Immersive.Subhead.copy(color = Immersive.Text) else Immersive.Subhead,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }

    val actionsBlock: @Composable () -> Unit = {
        // The player, read in the item that shows it: a track change or a pause redraws
        // this row alone.
        val isThisArtist = SongPlayer.nowPlaying.value.contextUri == "spotify:artist:${overview.id}"
        val playingNow = artistViewModel.currentSongPlayingState.value
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter + 8.dp).padding(top = 14.dp, bottom = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(ActionGap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ImmersiveCircleButton(
                icon = Icons.Rounded.Shuffle,
                contentDescription = stringResource(R.string.immersive_shell_shuffle),
                onClick = {
                    if (tracks.isNotEmpty()) Graph.currentSongState.startShuffled(tracks.map { it.song })
                },
                tint = if (isThisArtist && Graph.currentSongState.shuffle.value) Immersive.AccentInk else Immersive.Text,
                size = SideButton,
                plate = if (modernHero) artistHeroControlPlate(artistTint) else null,
            )
            ArtistPlayCircle(
                playing = isThisArtist && playingNow,
                onClick = {
                    when {
                        isThisArtist && playingNow -> SongPlayer.pause()
                        isThisArtist -> SongPlayer.play()
                        else -> playTrackAt(0)
                    }
                },
                size = PlayButton,
                iconScale = PLAY_ICON_SCALE,
                containerColor = if (modernHero) Color.White else Immersive.Text,
                iconInk = if (modernHero) Color(0xFF171719) else null,
            )
            ImmersiveCircleButton(
                icon = if (isFollowing) Icons.Rounded.Check else Icons.Rounded.PersonAdd,
                contentDescription = stringResource(if (isFollowing) R.string.immersive_detail_unfollow else R.string.immersive_detail_follow),
                onClick = {
                    val on = !(SongPlayer.library["spotify:artist:${overview.id}"] ?: following)
                    following = on
                    SongPlayer.setSaved("spotify:artist:${overview.id}", on)
                },
                tint = if (isFollowing) Immersive.AccentInk else Immersive.Text,
                size = SideButton,
                plate = if (modernHero) artistHeroControlPlate(artistTint) else null,
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
      // Glass samples the page's colour with the rows; the bar's own controls stay outside it.
      Box(
          if (modernHero) Modifier.matchParentSize().immersiveHazeSource(frost = null).drawBehind { drawRect(ground()) }
          else Modifier.matchParentSize(),
      ) {
        if (!modernHero) ArtistBackdrop(
            imageUrl = artistImage, artHeight = artHeight, listState = listState,
            modifier = Modifier.matchParentSize(),
        )
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize()
                .then(if (modernHero) Modifier.immersiveHazeSource(backdrop = null) else Modifier.immersiveHazeSource())
                .immersiveChromeScroll(),
        ) {
            if (modernHero) {
                item(key = "header") {
                    val travel = shared?.takeIf { samePicture || !arrived || artistImage.isBlank() }?.artworkModifier() ?: Modifier
                    val apart = shared != null && !samePicture
                    ArtistFullBleedHero(
                        // Same picture: one image, there and back. Another: the photo waits its turn.
                        imageUrl = if (apart && !arrived) null else artistImage,
                        tint = artistTint, page = page, livePage = ground,
                        artworkModifier = if (apart) Modifier else travel,
                        arrivalUrl = if (apart) shared?.coverUrl else null,
                        arrivalModifier = if (apart) travel else Modifier,
                    ) {
                        nameBlock()
                        com.music.spotui.ui.screens.ArtistTopBadge(overview.id, lightPhoto = Immersive.light)
                        actionsBlock()
                    }
                }
            } else {
                item(key = "header") { nameBlock() }
                item(key = "top-badge") { com.music.spotui.ui.screens.ArtistTopBadge(overview.id) }
                item(key = "actions") { actionsBlock() }
            }

            artistLikedSongsItem(showLikedSongs, likedCount, displayName) {
                navController.navigate(likedByArtistRoute(overview.id, displayName))
            }
            careerWalkItem(overview.id) { navController.navigate(careerWalkRoute(overview.id, displayName)) }

            // The latest release, pulled out as a card of its own.
            overview.popularReleases.maxByOrNull { it.time }?.let { latest ->
                item(key = "latest-release") {
                    ArtistTopReleaseCard(
                        album = latest,
                        label = stringResource(R.string.latest_release_title),
                        detail = releaseDetail(latest),
                        onClick = { navController.navigate(albumRoute(latest.name, latest.artists.ifBlank { displayName }, latest.spotifyId)) },
                    )
                }
            }

            // Popular tracks: they page sideways four at a time rather than bury the shelves.
            if (tracks.isNotEmpty()) item(key = "top-songs") {
                SectionHeader(stringResource(R.string.artist_popular_tracks))
                val currentSongId = artistViewModel.currentSongId.value
                val playingNow = artistViewModel.currentSongPlayingState.value
                BoxWithConstraints {
                    val columnWidth = minOf(maxWidth * TRACK_COLUMN_FRACTION, TrackColumnMaxWidth)
                    val topSongsState = rememberLazyListState()
                    val pages = remember(tracks) { tracks.take(MAX_ARTIST_SONGS).withIndex().chunked(SONGS_PER_COLUMN) }
                    LazyRow(
                        state = topSongsState,
                        contentPadding = PaddingValues(horizontal = Immersive.Gutter),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        flingBehavior = rememberSnapFlingBehavior(lazyListState = topSongsState),
                    ) {
                        items(pages, key = { column -> "page:" + column.first().value.song.id }, contentType = { "page" }) { column ->
                            Column(Modifier.width(columnWidth)) {
                                column.forEach { (index, item) ->
                                    ArtistCompactSongRow(
                                        song = item.song,
                                        subtitle = item.playcount?.let { grouped(it) } ?: item.song.singer,
                                        current = item.song.id == currentSongId,
                                        playing = item.song.id == currentSongId && playingNow,
                                        onClick = { playTrackAt(index) },
                                        onMore = { menuSong = item.song },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val openReleases = {
                navController.navigate("${Routes.ArtistReleases.route}/${android.net.Uri.encode(artistName)}?id=${android.net.Uri.encode(overview.id)}")
            }
            fun openAlbum(album: AlbumsModel) {
                navController.navigate(albumRoute(album.name, album.artists.ifBlank { displayName }, album.spotifyId))
            }
            releaseShelf(R.string.artist_releases_albums, albums, "albums", ::openAlbum, openReleases)
            releaseShelf(R.string.artist_releases_singles, singles, "singles", ::openAlbum, openReleases)
            releaseShelf(R.string.popular_releases_section_title, untyped, "untyped", ::openAlbum, openReleases)

            if (overview.appearsOn.isNotEmpty()) item(key = "appears-on", contentType = "shelf") {
                ImmersiveShelf(
                    title = stringResource(R.string.appears_on_section_title),
                    onSeeAll = if (overview.appearsOn.size > ARTIST_ROW_MAX_ITEMS) openReleases else null,
                ) {
                    items(overview.appearsOn.take(ARTIST_ROW_MAX_ITEMS), key = { "appears:" + it.spotifyId }, contentType = { "album" }) { album ->
                        ImmersiveShelfCard(
                            title = album.name,
                            subtitle = album.artists,
                            imageUrl = album.coverUri,
                            onClick = { navController.navigate(albumRoute(album.name, album.artists, album.spotifyId)) },
                        )
                    }
                }
            }

            if (overview.relatedArtists.isNotEmpty()) item(key = "related", contentType = "shelf") {
                ImmersiveShelf(title = stringResource(R.string.fans_also_like_section_title)) {
                    items(overview.relatedArtists, key = { "related:" + it.id }, contentType = { "artist" }) { artist ->
                        ImmersiveShelfCard(
                            title = artist.name,
                            subtitle = stringResource(R.string.artist_subtitle),
                            imageUrl = artist.coverUri,
                            round = true,
                            onClick = { navController.navigate(artistRoute(artist.name, artist.id)) },
                        )
                    }
                }
            }

            // About closes the page, after the shelves.
            if (!overview.biography.isNullOrBlank()) item(key = "about") {
                SectionHeader(stringResource(R.string.creator_biography_section_title))
                Column(Modifier.padding(horizontal = Immersive.Gutter)) {
                    if (overview.avatarImage.isNotBlank()) {
                        ImmersiveCover(
                            url = overview.avatarImage,
                            modifier = Modifier.fillMaxWidth().height(200.dp),
                            shape = Immersive.Card,
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    ImmersiveAboutText(overview.biography.orEmpty())
                }
            }
        }
      }

        // Over the photo: the way back and the menu on glass, and — once the name has gone under
        // it — the bar's own surface, a small round copy of the photo and the name.
        ImmersiveArtworkBar(
            title = displayName,
            collapse = titleCollapse,
            ground = if (modernHero) ground else null,
            onBack = { navController.navigateUp() },
            cover = {
                ImmersiveCover(
                    url = overview.avatarImage.ifBlank { overview.headerImage },
                    modifier = Modifier.size(30.dp),
                    shape = CircleShape,
                    border = false,
                )
            },
            actions = {
                ImmersiveBarAction(
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.content_description_context_menu),
                    onClick = { showArtistMenu = true },
                )
            },
        )
    }
}

/** A shelf of [releases] (the first few; "See all" opens the releases page), if there are any. */
private fun androidx.compose.foundation.lazy.LazyListScope.releaseShelf(
    titleRes: Int,
    releases: List<AlbumsModel>,
    key: String,
    onOpen: (AlbumsModel) -> Unit,
    onSeeAll: () -> Unit,
) {
    if (releases.isEmpty()) return
    item(key = "releases:$key", contentType = "shelf") {
        ImmersiveShelf(
            title = stringResource(titleRes),
            onSeeAll = if (releases.size > ARTIST_ROW_MAX_ITEMS) onSeeAll else null,
        ) {
            items(releases.take(ARTIST_ROW_MAX_ITEMS), key = { "release:" + it.spotifyId }, contentType = { "album" }) { album ->
                ImmersiveShelfCard(
                    title = album.name,
                    subtitle = releaseDetail(album),
                    imageUrl = album.coverUri,
                    onClick = { onOpen(album) },
                )
            }
        }
    }
}
