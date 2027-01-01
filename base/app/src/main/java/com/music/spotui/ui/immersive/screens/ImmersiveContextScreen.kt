/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * app/src/main/java/com/music/bitchord/ui/screens/DetailScreen.kt at edc1e6f. Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.screens

import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.immersive.components.rememberKept
import com.music.spotui.ui.immersive.components.KeptWork
import com.music.spotui.ui.immersive.components.ImmersiveRefresh
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.animateContentSize
import com.music.spotui.ui.immersive.components.ImmersiveDropdownMenu
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import com.music.spotui.data.preferences.ContentFilters
import com.music.spotui.data.preferences.AppFont
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.theme.SpotlessBodyFont
import com.music.spotui.ui.theme.families
import androidx.compose.ui.graphics.RectangleShape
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.foundation.lazy.itemsIndexed
import com.music.spotui.ui.immersive.motion.immersiveItemPlacement
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import kotlinx.coroutines.ensureActive
import java.time.Instant
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.data.offline.OfflineAccounts
import com.music.spotui.data.index.LibraryIndex
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import com.music.spotui.ui.immersive.components.LocalPageInk
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.LocalPlaylists
import com.music.spotui.data.offline.OfflineCollections
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.Palette
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.ClearSystemBars
import com.music.spotui.ui.components.DownloadAsk
import com.music.spotui.ui.components.FastScrollbar
import com.music.spotui.ui.components.findInRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.music.spotui.ui.components.withRowKeys
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.components.GlyphSwap
import com.music.spotui.ui.immersive.components.ImmersiveCircleButton
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.motion.ImmersiveAlbumDestinationCover
import com.music.spotui.ui.immersive.motion.rememberImmersiveDestinationCover
import com.music.spotui.ui.immersive.motion.CoverCorners
import com.music.spotui.ui.navigation.LocalPageSettled
import com.music.spotui.ui.immersive.components.ImmersiveExplicitBadge
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersiveItemInk
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.ImmersiveRowDividerInset
import com.music.spotui.ui.immersive.components.ImmersiveSearchField
import com.music.spotui.ui.immersive.components.ImmersiveShelf
import com.music.spotui.ui.immersive.components.ImmersiveShelfCard
import com.music.spotui.ui.immersive.components.ImmersiveShimmerBox
import com.music.spotui.ui.immersive.components.ImmersiveSongRow
import com.music.spotui.ui.immersive.components.formatDuration
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.immersiveDetailSkeleton
import com.music.spotui.ui.immersive.components.ImmersiveSkeletonSweep
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton
import com.music.spotui.ui.immersive.shell.ImmersiveBarAction
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.navigation.profileRoute
import com.music.spotui.ui.screens.ContextViewModel
import com.music.spotui.ui.screens.PlaylistReorder
import com.music.spotui.ui.screens.SmartShuffle
import com.music.spotui.ui.screens.movableRow
import com.music.spotui.ui.screens.rememberPlaylistDrag
import com.music.spotui.ui.screens.TrackOrder
import com.music.spotui.ui.screens.TrackSort
import com.music.spotui.ui.viewmodel.PlayerViewModel

/**
 * The artwork's height, as a fraction of the window's: the page's width, kept short on a tall
 * window so the title it carries and the songs under it are both seen without scrolling.
 */
private const val ART_MAX_HEIGHT = 0.62f

private val SleeveShape = RoundedCornerShape(12.dp)
private val SleeveShadow = 18.dp

/** The small copy of the cover the bar carries once the page has folded. */
private val IMMERSIVE_BAR_COVER = RoundedCornerShape(6.dp)

/** The inset the header text shares. */
private val HeaderGutter = Immersive.Gutter + 8.dp

/** Where the divider of a numbered row starts: clear of the track number. */
private val NumberedDividerInset = Immersive.Gutter + 24.dp + Immersive.Gutter

/** Where the find field sits once open: under the header, which is item zero, and any notice under that. */
private const val FIND_ITEM_INDEX = 1

/** How long a removed song's neighbours are given to close the gap it left. */
private const val GAP_CLOSES_MS = 500L

/**
 * The list as it was last worked out, for the page Back returns to: a long list is sorted and keyed
 * off the main thread, and without its rows on the first frame the page lost the place it was left at.
 */
private class CollectionWork {
    val sorted = KeptWork<List<SongsModel>>()
    val keyed = KeptWork<Pair<List<SongsModel>, List<String>>>()
    val found = KeptWork<Pair<List<SongsModel>, List<String>>>()
}

/**
 * Album / playlist / Liked Songs page of the Immersive look: a large centred sleeve over a wash of
 * its own colour, the title, the owner in the accent, the meta line, Play and Shuffle, a row of
 * round buttons (save, download, smart shuffle) and the track list. The data and every action are
 * the Classic page's (same [ContextViewModel], same sheets).
 *
 * @param type "album", "playlist", "liked" or "liked-artist", as for the Classic page.
 */
@Composable
fun ImmersiveContextScreen(navController: NavController, type: String, id: String) {
    val vm: ContextViewModel = viewModel(key = "$type:$id")
    // During composition, so a cached page is there for the very first frame.
    remember(type, id) { vm.load(type, id) }
    val resp by vm.page.collectAsState()
    val sharedCover = if (type == "album" || type == "playlist") rememberImmersiveDestinationCover() else null
    ImmersiveContextPage(navController, vm, resp, sharedCover, pageType = type)
}

/** The real Immersive page for the view model’s current response, independent of how it was loaded. */
@Composable
internal fun ImmersiveContextPage(
    navController: NavController,
    vm: ContextViewModel,
    resp: Response<ContextPageModel>,
    sharedCover: ImmersiveAlbumDestinationCover? = null,
    // 13.0.1's default used the full-width sleeve, paired buttons and Immersive rows.
    // Pick once above Loading/Error/Success so arriving artwork has the same destination.
    apple: Boolean = !Spotless13LookPref.on,
    pageType: String = "",
) {
    val type = (resp as? Response.Success)?.data?.type ?: pageType
    val tinted = usesEditorialCollection(type, apple)
    // The page's colour, from the cover of the card that was tapped until the page has its own:
    // known before the songs are, so loading already stands in it.
    val cover = (resp as? Response.Success)?.data?.coverUri?.takeIf { it.isNotBlank() } ?: sharedCover?.coverUrl.orEmpty()
    val pageLight = rememberPageLight(
        cover = if (tinted && type != "liked") cover else "",
        fixed = if (tinted && type == "liked") likedSongsPagePalette(Immersive.light) else null,
    )
    // The artwork runs to the screen's edges: the bars are cleared while the page is up, and the
    // clock and battery take the ink that reads on what is under them.
    var statusOverArt by remember { mutableStateOf<Boolean?>(null) }
    ClearSystemBars(
        darkIcons = if (tinted) pageLight.palette.darkStatusIcons(overArt = statusOverArt == true, veil = HERO_TOP_VEIL) else Immersive.light,
    )
    val plainPage = Immersive.Page
    androidx.compose.runtime.CompositionLocalProvider(
        LocalEditorialArtwork provides if (tinted) pageLight.palette else null,
        LocalPageInk provides if (tinted) rememberCollectionItemInk(pageLight.palette) else null,
    ) {
    BoxWithConstraints(Modifier.fillMaxSize().drawBehind { drawRect(if (tinted) pageLight.ground() else plainPage) }) {
        // Portrait editorial covers run behind the title. Light or wide layouts keep a square
        // sleeve so bright art remains intact and controls stay comfortably within the viewport.
        val light = Immersive.light
        val width = maxWidth.value
        val height = maxHeight.value
        val artSize = if (apple) appleSleeve(maxWidth, maxHeight) else albumSleeve(maxWidth, maxHeight)
        when (val r = resp) {
            is Response.Loading -> ImmersiveSkeletonSweep {
                val editorial = usesEditorialCollection(pageType, apple)
                ContextLoading(
                    navController, artSize, apple, sharedCover,
                    editorial = editorial, likedStack = editorial && pageType == "liked",
                    hero = editorialHeroDp(width, height, light, editorial, pageType == "liked")?.dp,
                )
            }
            is Response.Error -> {
                Box(Modifier.fillMaxSize()) {
                    ImmersiveMessageState(
                        message = com.music.spotui.ui.immersive.components.ErrorCopy.of(r.error),
                        actionLabel = stringResource(R.string.retry_button),
                        onAction = { vm.reload() },
                        modifier = Modifier.padding(top = immersiveTopContentPadding()),
                    )
                    if (apple) AppleFloatingBar(
                        title = "",
                        collapse = { 0f },
                        onBack = { navController.navigateUp() },
                        onShare = null,
                        onMore = null,
                    ) else ImmersiveTopBar(title = "", collapse = { 0f }, onBack = { navController.navigateUp() })
                }
            }
            is Response.Success -> {
                val editorial = usesEditorialCollection(r.data.type, apple)
                ImmersiveContextContent(
                    navController, vm, r.data, artSize, apple, sharedCover,
                    editorial = editorial,
                    hero = editorialHeroDp(width, height, light, editorial, r.data.type == "liked")
                        ?.takeIf { r.data.coverUri.isNotBlank() || sharedCover?.coverUrl?.isNotBlank() == true }?.dp,
                    pageLight = pageLight,
                    onStatusOverArt = { statusOverArt = it },
                )
            }
        }
    }
    }
}

/** The black laid over the top of a header photo for the bar above it. */
private const val HERO_TOP_VEIL = .38f

/** The height of a page's artwork at this size: full width, kept short on a tall window. */
internal fun albumSleeve(maxWidth: Dp, maxHeight: Dp): Dp = maxWidth.coerceAtMost(maxHeight * ART_MAX_HEIGHT)

/**
 * The side of the Apple Music page's sleeve: a square inset from the screen's edges (about 86% of
 * its width), and no taller than half the window so the title under it is on the first screen.
 */
internal fun appleSleeve(maxWidth: Dp, maxHeight: Dp): Dp = (maxWidth * 0.86f).coerceAtMost(maxHeight * 0.5f)

private fun likedStackHeight(art: Dp): Dp = likedStackHeightDp(art.value).dp
private fun compactLikedStage(art: Dp): Dp = likedStackHeight(art).coerceAtMost(258.dp)
private fun collectionRowKey(song: SongsModel): String =
    if (song.rowUid.isNotBlank()) PlaylistReorder.key(song) else song.id.toString()

/**
 * Nothing is known of the page yet: the artwork's own place and the track list stand as shimmer.
 * [sleeve] is the size that place takes (the page's [albumSleeve], or [appleSleeve] when the
 * Apple Music pages are on).
 */
@Composable
internal fun ContextLoading(
    navController: NavController,
    sleeve: Dp,
    apple: Boolean = false,
    sharedCover: ImmersiveAlbumDestinationCover? = null,
    editorial: Boolean = false,
    likedStack: Boolean = false,
    hero: Dp? = null,
) {
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        if (!apple && sharedCover != null) AlbumBackdrop(
            coverUrl = sharedCover.coverUrl,
            tint = Palette.cachedSecond(sharedCover.coverUrl) ?: Color(0xFF3A3A3A),
            isLiked = false,
            artHeight = sleeve,
            listState = listState,
            modifier = Modifier.matchParentSize(),
            artworkModifier = sharedCover.artworkModifier(),
        )
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            contentPadding = PaddingValues(bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize().immersiveHazeSource(),
        ) {
            item(key = "skeleton:context:header") {
                Column(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    // The shimmer takes the shape the artwork will: full bleed, or the Apple page's
                    // inset square with its rounded corners.
                    if (apple) {
                        // The full-bleed title lives inside the cover, not below it. Use
                        // the content's bounds so loading doesn't push actions down twice.
                        val identity: @Composable () -> Unit = {
                            ImmersiveShimmerBox(Modifier.fillMaxWidth(0.55f).height(26.dp), RoundedCornerShape(6.dp))
                            Spacer(Modifier.height(10.dp))
                            ImmersiveShimmerBox(Modifier.fillMaxWidth(0.35f).height(16.dp), RoundedCornerShape(6.dp))
                        }
                        if (hero != null) {
                            Box(Modifier.fillMaxWidth().height(hero)) {
                                if (sharedCover == null) ImmersiveShimmerBox(Modifier.matchParentSize(), RectangleShape)
                                else ImmersiveCover(sharedCover.coverUrl, Modifier.matchParentSize().then(sharedCover.artworkModifier()), RectangleShape, border = false)
                                Column(
                                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) { identity() }
                            }
                        } else {
                            Spacer(Modifier.height(immersiveTopContentPadding() - if (likedStack) 9.dp else 0.dp))
                            val inset = if (editorial) sleeve * .87f else sleeve
                            if (likedStack) Box(
                                Modifier.fillMaxWidth().height(compactLikedStage(sleeve)), contentAlignment = Alignment.Center,
                            ) {
                                ImmersiveShimmerBox(Modifier.size(compactLikedStage(sleeve) * .68f), AppleSleeveShape)
                            } else if (sharedCover == null) ImmersiveShimmerBox(Modifier.size(inset), AppleSleeveShape)
                            else ImmersiveCover(
                                sharedCover.coverUrl, Modifier.size(inset).then(sharedCover.artworkModifier(CoverCorners(8.dp))),
                                AppleSleeveShape, border = false,
                            )
                            Spacer(Modifier.height(if (editorial) 14.dp else 18.dp))
                            identity()
                        }
                        Spacer(Modifier.height(if (editorial) 14.dp else 20.dp))
                        ImmersiveShimmerBox(Modifier.size(width = 132.dp, height = if (editorial) 52.dp else 46.dp), RoundedCornerShape(26.dp))
                    } else {
                        if (sharedCover == null) {
                            ImmersiveShimmerBox(Modifier.fillMaxWidth().height(sleeve), androidx.compose.ui.graphics.RectangleShape)
                        } else {
                            Spacer(Modifier.height(sleeve))
                        }
                        Spacer(Modifier.height(20.dp))
                        ImmersiveShimmerBox(Modifier.fillMaxWidth(0.55f).height(26.dp), RoundedCornerShape(6.dp))
                        Spacer(Modifier.height(10.dp))
                        ImmersiveShimmerBox(Modifier.fillMaxWidth(0.35f).height(16.dp), RoundedCornerShape(6.dp))
                    }
                }
            }
            if (apple) immersiveSongListSkeleton(keyPrefix = "skeleton:detail:song", alpha = .4f)
            else immersiveDetailSkeleton(isArtist = false)
        }
        if (apple) AppleFloatingBar(
            title = "",
            collapse = { 0f },
            onBack = { navController.navigateUp() },
            onShare = null,
            onMore = null,
        ) else ImmersiveTopBar(title = "", listState = listState, onBack = { navController.navigateUp() })
    }
}

@Composable
private fun ImmersiveContextContent(
    navController: NavController,
    vm: ContextViewModel,
    p: ContextPageModel,
    art: Dp,
    apple: Boolean = false,
    sharedCover: ImmersiveAlbumDestinationCover? = null,
    editorial: Boolean = false,
    hero: Dp? = null,
    pageLight: PageLight,
    /** Whether the header's photo is what the status bar stands on now. */
    onStatusOverArt: (Boolean) -> Unit = {},
) {
    // Use the tapped cover throughout the transition. Upgrading to the album's full artwork
    // waits until the page lands instead of changing the image mid-flight.
    val settled by LocalPageSettled.current
    val mainCoverUrl = if (sharedCover != null && !settled) sharedCover.coverUrl
        else p.coverUri.ifBlank { sharedCover?.coverUrl.orEmpty() }
    val context = LocalContext.current
    val playerVm: PlayerViewModel = viewModel()
    val shuffle = playerVm.shuffleState.value
    val isLiked = p.type == "liked" || p.type == "liked-artist"
    val useLikedStack = editorial && p.type == "liked"
    val eligibleTracks = rememberCollectionEligibility(p.tracks, isLiked)
    val safetyActive = ContentFilters.hideExplicit || ContentFilters.hideAiGuess
    val actualLikes = if (useLikedStack) eligibleTracks.orEmpty() else emptyList()
    val likedCovers = remember(actualLikes) { likedSleeveCovers(actualLikes) }
    val confirmedProfile = if (useLikedStack) LibraryIndex.ready.collectAsState().value else null
    val coverRequest = remember(actualLikes, confirmedProfile) { Any() }
    val coverResult by produceState<Pair<Any, List<String>>?>(null, coverRequest) {
        if (actualLikes.isNotEmpty()) {
            val usable = withContext(Dispatchers.Default) { latestLikedArtwork(actualLikes, Instant.now(), ::spotifyImageUrl) }
            if (confirmedProfile == LibraryIndex.ready.value) value = coverRequest to usable
        }
    }
    val recent = coverResult?.takeIf { it.first === coverRequest }?.second.orEmpty()
    var likedIntroPlayed by rememberSaveable(p.uri) { mutableStateOf(false) }
    // At page level for every list: opening a downloaded one fetches what was added to it since,
    // whether or not its menu is opened.
    if (editorial) SyncDownloadedCollection(p, OfflineCollections.isDownloaded(p.uri))
    // Which list the player is in, and whether it is this one: kept as a derived value because the
    // page below is seven hundred lines that do not all move with the player. The header and the
    // rows read their own share of the player where they draw it, and the taps read this when they
    // run, so starting another track redraws the pill and the rows and not the whole page.
    val thisContext = remember(p.uri, isLiked) {
        derivedStateOf {
            val np = SongPlayer.nowPlaying.value
            np.contextUri == p.uri || (isLiked && np.contextUri.contains(":collection"))
        }
    }
    val contextSaved by vm.contextSaved
    val smart = SmartShuffle.on.value == p.uri
    val tapper = rememberTrackTapper()

    // Non-editorial pages keep their existing palette.
    var tintTarget by remember(p.coverUri, editorial) {
        mutableStateOf(if (editorial) Color(0xFF3A3A3A) else Palette.cachedSecond(p.coverUri) ?: Color(0xFF3A3A3A))
    }
    LaunchedEffect(p.coverUri, editorial) {
        if (!editorial && p.coverUri.isNotBlank()) Palette.secondColor(context, p.coverUri)?.let { tintTarget = it }
    }
    val tint by animateColorAsState(if (isLiked) LikedTint else tintTarget, tween(350), label = "context tint")

    var menuSong by remember { mutableStateOf<SongsModel?>(null) }
    // "Find in Liked Songs / in playlist", opened from the top bar.
    var find by rememberSaveable { mutableStateOf("") }
    var finding by rememberSaveable { mutableStateOf(false) }
    // A song tapped in the found rows puts the keyboard away; the search and the list stay as they are.
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val dismissKeyboard = { keyboard?.hide(); focusManager.clearFocus() }
    // "Sort by" for the list, kept per list (also after leaving it or restarting the app).
    var sort by remember(p.uri) { mutableStateOf(TrackOrder.load(context, p.uri)) }
    var sortMenu by remember { mutableStateOf(false) }
    var askRemoveDownloads by remember { mutableStateOf(false) }
    var playlistMenu by remember { mutableStateOf(false) }
    var addingSongs by remember { mutableStateOf(false) }
    val canAddSongs = p.type == "playlist" && vm.editableContext.value && !p.isBlend
    var albumMenu by remember { mutableStateOf(false) }
    fun showCollectionOptions() {
        if (p.type == "playlist") playlistMenu = true else albumMenu = true
    }
    // Collaborative playlists, as on the Classic page: the people, leaving, who added what.
    var showMembers by remember { mutableStateOf(false) }
    var leaveAsk by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { com.music.spotui.data.api.ProfileCache.ensure(context) }
    val ownPlaylist = com.music.spotui.data.api.ProfileCache.let { cache ->
        cache.name
        cache.id?.let { me -> p.ownerUri == "spotify:user:$me" } == true
    }
    val crew = vm.members.value
    if (showMembers && crew.size > 1) com.music.spotui.ui.screens.MembersSheet(
        members = crew, navController = navController,
        ownPlaylist = ownPlaylist, me = com.music.spotui.data.api.ProfileCache.id, canLeave = p.canLeave,
        onChange = { m, collaborator ->
            vm.changeMember(p, m, collaborator) { ok ->
                if (!ok) com.music.spotui.ui.feedback.Feedback.show(context, R.string.playlist_change_refused)
            }
        },
        onLeave = { showMembers = false; leaveAsk = true },
    ) { showMembers = false }
    if (leaveAsk) ImmersiveAlertDialog(
        onDismissRequest = { leaveAsk = false },
        title = { Text(stringResource(R.string.playlist_leave), color = Immersive.Text) },
        text = { Text(stringResource(R.string.playlist_leave_confirm, p.name), color = Immersive.TextSecondary) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                leaveAsk = false
                com.music.spotui.data.api.LibraryEdits.run(context, null,
                    write = { app.myspoti.host.android.MyspotiRuntime.api.playlists.leave(p.uri) },
                    onDone = { ok -> if (ok) com.music.spotui.data.api.LibraryEdits.reloadSoon() })
                navController.navigateUp()
            }) { Text(stringResource(R.string.playlist_leave_button), color = Immersive.Destructive) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { leaveAsk = false }) { Text(stringResource(R.string.cancel), color = Immersive.Text) }
        },
    )
    val reduceMotion = rememberReduceMotion()
    val pageScope = rememberCoroutineScope()
    // Set around a removal, so the songs under it slide up instead of jumping. Not left on: a header
    // that grows (the description opened) would then run over rows still on their way down.
    var closingGap by remember { mutableStateOf(false) }
    val gapClosing = remember { arrayOfNulls<Job>(1) }
    fun dropRow(song: SongsModel) {
        if (reduceMotion) return vm.dropTrack(song)
        gapClosing[0]?.cancel()
        closingGap = true
        // Undispatched, and the drop in a finally: the song goes even if the page is left right now.
        gapClosing[0] = pageScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                // The rows are placed once with their animation on before one of them goes.
                repeat(2) { withFrameNanos { } }
            } finally {
                vm.dropTrack(song)
            }
            delay(GAP_CLOSES_MS)
            closingGap = false
        }
    }
    // The row goes at once, then the removal is written: this row alone, also when the same song is
    // in the playlist twice. The app's one Undo, at the root, puts it back where it was.
    fun removeFromThisPlaylist(song: SongsModel) {
        val playlistId = p.uri.substringAfterLast(':')
        val at = p.tracks.indexOfFirst { if (song.rowUid.isNotBlank()) it.rowUid == song.rowUid else it.id == song.id }
        val following = if (at < 0) emptyList() else p.tracks.drop(at + 1).map { it.rowUid }
        val refused = { com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.playlist_change_refused)) }
        dropRow(song)
        com.music.spotui.data.api.SpotifySync.removeRowFromPlaylist(context, playlistId, song.spotifyTrackId, song.rowUid) { ok ->
            val said = context.getString(R.string.removed_from, p.name)
            if (!ok) {
                vm.reload()
                refused()
            } else if (song.spotifyTrackId.isBlank()) {
                // A phone file's row has no Spotify id to add it back by.
                com.music.spotui.ui.feedback.Feedback.show(context, said)
            } else com.music.spotui.ui.components.QueueUndo.post(said) {
                com.music.spotui.data.api.SpotifySync.restoreRowInPlaylist(context, playlistId, song.spotifyTrackId, following) { back ->
                    if (back) vm.reload() else refused()
                }
            }
        }
    }

    if (addingSongs) com.music.spotui.ui.components.AddSongsScreen(p) { added -> addingSongs = false; if (added) vm.reload() }
    if (askRemoveDownloads) ImmersiveAlertDialog(
        onDismissRequest = { askRemoveDownloads = false },
        title = { Text(stringResource(R.string.playlist_entity_remove_download_dialog_title), style = Immersive.Headline) },
        text = { Text(stringResource(R.string.playlist_entity_remove_download_dialog_description), style = Immersive.Subhead) },
        confirmButton = {
            TextButton(onClick = {
                askRemoveDownloads = false
                OfflineCollections.remove(p.uri)
                com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.toast_undownload))
            }) { Text(stringResource(R.string.playlist_entity_remove_download_dialog_positive_button), style = Immersive.BodyStrong.copy(color = Immersive.AccentInk)) }
        },
        dismissButton = {
            TextButton(onClick = { askRemoveDownloads = false }) {
                Text(stringResource(R.string.add_to_playlist_button_cancel), style = Immersive.BodyStrong)
            }
        },
    )
    // The removal entry only exists on a playlist page the user may change: nowhere else is there
    // a list to take a track out of, and the left swipe below asks the same question.
    val canRemoveFromPlaylist = p.type == "playlist" && vm.editableContext.value
    menuSong?.let { sel ->
        com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet(
            song = sel,
            navController = navController,
            context = context,
            onDismiss = { menuSong = null },
            onRemoveFromPlaylist = if (canRemoveFromPlaylist) ({ removeFromThisPlaylist(sel) }) else null,
            currentPlaylistId = if (p.type == "playlist") p.uri.substringAfterLast(':') else null,
        )
    }

    val findable = p.type == "liked" || p.type == "playlist"
    val requested = if (findable) sort else TrackOrder()
    // Only these two sorts depend on the local history index. A play-count change should
    // not wake up title/artist sorts or re-scan the playlist on every playback event.
    val index = if (requested.sort == TrackSort.YEAR || requested.sort == TrackSort.PLAYS)
        com.music.spotui.data.index.LibraryIndex.items.collectAsState().value else emptyMap()
    val work = rememberKept("collection") { CollectionWork() }
    val original = remember(eligibleTracks) { TrackOrder() to eligibleTracks.orEmpty() }
    var prepared by remember(original) {
        val kept = if (requested.isCustom) null else work.sorted.take(original.second, requested, index)
        mutableStateOf(if (kept == null) original else requested to kept)
    }
    LaunchedEffect(original, requested, index) {
        prepared = if (requested.isCustom) original else requested to (
            work.sorted.take(original.second, requested, index)
                ?: withContext(Dispatchers.Default) { requested.apply(original.second, index) }
                    .also { work.sorted.put(it, original.second, requested, index) }
        )
    }
    // Keep a coherent old frame while a new sort is computed. Only an explicitly
    // filtered Liked Songs view sends a narrower playback queue.
    val (activeOrder, ordered) = if (requested.isCustom) original else prepared
    val fullRequest = remember(ordered) { Any() }
    val fullResult by produceState<Pair<Any, Pair<List<SongsModel>, List<String>>>?>(
        work.keyed.take(ordered)?.let { fullRequest to it }, fullRequest,
    ) {
        if (ordered.size > 128 && value?.first !== fullRequest) {
            val keyed = withContext(Dispatchers.Default) { withRowKeys(ordered, ::collectionRowKey) }
            work.keyed.put(keyed, ordered)
            value = fullRequest to keyed
        }
    }
    val full = if (ordered.size <= 128) remember(fullRequest) { withRowKeys(ordered, ::collectionRowKey) }
        else fullResult?.takeIf { it.first === fullRequest }?.second
    val all = full?.first.orEmpty()
    val account = if (useLikedStack) LibraryIndex.ownerKey else null
    var rememberedFilter by rememberLikedFilterState(p.uri, account)
    val filter = rememberedFilter.forScope(p.uri, account)
    LaunchedEffect(account, p.uri) {
        if (account != null && rememberedFilter.owner != account) rememberedFilter = filter
    }
    val selected = filter.applied
    val filterReady = useLikedStack && p.complete && eligibleTracks != null
    val downloads = if (account != null) OfflineStore.tracks.toMap() else emptyMap()
    val indexed = if (account != null) LibraryIndex.items.collectAsState().value else emptyMap()
    val indexRequest = remember(filterReady, actualLikes, account, confirmedProfile, indexed, downloads) { Any() }
    val indexResult by produceState<Pair<Any, LikedFacetIndex>?>(null, indexRequest) {
        if (!filterReady) return@produceState
        val ownDownloads = withContext(Dispatchers.IO) {
            if (account != null && OfflineAccounts.ownedBy(context, account)) downloads.keys else emptySet()
        }
        val catalog = withContext(Dispatchers.Default) {
            LikedFacetIndex.build(actualLikes, indexed, ownDownloads, Instant.now()) { ensureActive() }
        }
        if (confirmedProfile == LibraryIndex.ready.value && account == LibraryIndex.ownerKey) value = indexRequest to catalog
    }
    val facetIndex = indexResult?.takeIf { it.first === indexRequest }?.second
    val narrowing = useLikedStack && selected.isNotEmpty()
    val scopedPlayback = narrowing || safetyActive || (isLiked && eligibleTracks?.size != p.tracks.size)
    val term = if (findable) find else ""
    val queryRequest = remember(full, facetIndex, selected, narrowing, term) { Any() }
    val inlineFacet = term.isBlank() && narrowing && full != null && full.first.size <= 128 && facetIndex != null
    val queryResult by produceState<Pair<Any, Pair<List<SongsModel>, List<String>>>?>(
        if (narrowing || term.isBlank()) null else work.found.take(full, term)?.let { queryRequest to it }, queryRequest,
    ) {
        if (value?.first === queryRequest) return@produceState
        if (inlineFacet || full == null || (narrowing && facetIndex == null) || (!narrowing && term.isBlank())) return@produceState
        val rows = withContext(Dispatchers.Default) {
            val faceted = if (narrowing) facetIndex!!.matchingRows(full, selected) { ensureActive() } else full
            faceted.findInRows(term) { query, song -> query.matches(song.title, song.singer, song.album) }
        }
        if (!narrowing) work.found.put(rows, full, term)
        value = queryRequest to rows
    }
    val resolved = when {
        !narrowing && term.isBlank() -> full
        inlineFacet -> remember(queryRequest) { checkNotNull(facetIndex).matchingRows(checkNotNull(full), selected) }
        else -> queryResult?.takeIf { it.first === queryRequest }?.second
    }
    val shown = resolved ?: (emptyList<SongsModel>() to emptyList())
    val rows = shown.first
    val playbackPending = eligibleTracks == null || (scopedPlayback && resolved == null)
    val showFilters = filter.draft != null
    if (showFilters && facetIndex != null) LikedFilterSheet(
        catalog = facetIndex, draft = checkNotNull(filter.draft), query = filter.query, facet = filter.group,
        onEdit = { rememberedFilter = filter.copy(draft = it) },
        onQuery = { rememberedFilter = filter.copy(query = it) },
        onFacet = { rememberedFilter = filter.copy(group = it) },
        onDismiss = { rememberedFilter = filter.copy(draft = null, query = "", group = null) },
        onApply = { rememberedFilter = filter.copy(applied = checkNotNull(filter.draft), draft = null, query = "", group = null) },
    )

    var moving by remember(p.uri) { mutableStateOf(false) }
    val editable = vm.editableContext.value
    val movableList = remember(p.type, p.tracks, p.complete, p.isBlend, editable) {
        editable && p.type == "playlist" && p.complete && !p.isBlend &&
            PlaylistReorder.allowed(p.type, editable, p.isBlend, true, p.complete, "", p.tracks.map { it.rowUid })
    }
    val canMove = movableList && requested.isCustom && term.isBlank()
    val reordering = moving && canMove

    // What the Play pill does: pause / resume this list, else start it (smart shuffle if it is on).
    // The player is read as the tap runs: it may have moved since this page was drawn.
    var startedSubset by remember(p.uri, account) { mutableStateOf<List<SongsModel>?>(null) }
    val currentGeneration by androidx.compose.runtime.rememberUpdatedState(queryRequest)
    fun thisSubset(): Boolean = thisContext.value && startedSubset == rows && rows.any { it.id == playerVm.currentSongId.value }
    fun playRow(song: SongsModel) {
        if (playbackPending || currentGeneration !== queryRequest || !ContentFilters.keeps(song) ||
            (useLikedStack && account != LibraryIndex.ownerKey)) return
        if (!scopedPlayback) {
            startedSubset = null
            if (SmartShuffle.on.value == p.uri) vm.playSmart(p, song)
            else vm.play(p, song, activeOrder, ordered)
            return
        }
        if (song !in rows) return
        if (SmartShuffle.on.value == p.uri) SmartShuffle.on.value = null
        startedSubset = rows
        // This transient subset is used only for playback, never for saved-library updates or downloads.
        vm.play(p.forPlayback(rows), song, activeOrder, rows)
    }
    fun onPlay() = when {
        playbackPending || (scopedPlayback && rows.isEmpty()) -> Unit
        scopedPlayback && !thisSubset() -> playRow(if (shuffle) rows.random() else rows.first())
        thisContext.value && playerVm.currentSongPlayingState.value -> SongPlayer.pause()
        thisContext.value -> SongPlayer.play()
        p.tracks.isNotEmpty() && SmartShuffle.on.value == p.uri -> vm.playSmart(p, null)
        ordered.isNotEmpty() -> vm.play(p, if (shuffle) ordered.random() else ordered.first(), activeOrder, ordered)
        else -> Unit
    }
    fun toggleSmart() {
        if (scopedPlayback || playbackPending) return
        if (smart) {
            SmartShuffle.on.value = null
            playerVm.updateShuffleState(false)
        } else {
            SmartShuffle.on.value = p.uri
            com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.immersive_detail_smart_shuffle_on))
            if (thisContext.value) vm.playSmart(p, p.tracks.firstOrNull { it.id == playerVm.currentSongId.value })
        }
    }
    // What the Shuffle pill does: start the list shuffled from a random song, and every tap again
    // jumps to another random one, as the official app's big shuffle button did (asked on
    // Discord: in 2.2.0 a tap while the list played only turned shuffle on or off). Turning
    // shuffle off is the player's shuffle button; smart shuffle has its own button under the pill.
    fun onShuffle() {
        if (playbackPending) return
        if (scopedPlayback) {
            if (rows.isEmpty()) return
            playerVm.updateShuffleState(true)
            val others = if (thisSubset()) rows.filterNot { it.id == playerVm.currentSongId.value } else rows
            playRow(others.ifEmpty { rows }.random())
            return
        }
        if (p.tracks.isEmpty()) return
        if (smart) return vm.playSmart(p, null)
        playerVm.updateShuffleState(true)
        val others = if (thisContext.value) p.tracks.filter { it.id != playerVm.currentSongId.value } else p.tracks
        vm.play(p, others.ifEmpty { p.tracks }.random(), activeOrder, ordered)
    }

    // The page's one menu: what to do with the list, how it is arranged and how it is looked after.
    // The other layout keeps find, sort and download on the page, so its menu does not repeat them.
    val tools = if (!editorial) null else com.music.spotui.ui.immersive.sheets.CollectionTools(
        saved = contextSaved,
        onToggleSaved = if (isLiked) null else ({ vm.toggleContextSaved(p) }),
        onFind = if (findable && all.isNotEmpty()) ({ finding = !finding }) else null,
        sort = if (findable && p.tracks.isNotEmpty()) sort else null,
        onSort = { sort = it; TrackOrder.save(context, p.uri, it) },
        smart = smart,
        onSmart = if (!narrowing && SmartShuffle.canPlay(p.uri)) ({ toggleSmart() }) else null,
        moving = moving,
        onMove = if (canMove) ({ moving = !moving }) else null,
        onAskRemoveDownloads = { askRemoveDownloads = true },
    )
    if (albumMenu) com.music.spotui.ui.components.AlbumOptionsSheet(p.uri, p.name, known = p, tools = tools) { albumMenu = false }
    if (playlistMenu) com.music.spotui.ui.components.PlaylistOptionsSheet(
        page = p,
        onAddSongs = if (canAddSongs) ({ addingSongs = true }) else null,
        onDismiss = { playlistMenu = false },
        tools = tools,
        onChanged = { vm.reload() },
        onEdited = { name, description -> vm.showDetails(name, description) },
        onDeleted = { navController.navigateUp() },
        onProfile = { navController.navigate(profileRoute(it, p.ownerName)) },
    )

    val listState = rememberLazyListState()
    val stage = compactLikedStage(art)
    val visualThreshold = with(LocalDensity.current) { (stage * .75f).roundToPx() }
    val animateRecent by remember(listState, visualThreshold) {
        derivedStateOf { listState.firstVisibleItemIndex == 0 &&
            listState.firstVisibleItemScrollOffset < visualThreshold && !listState.isScrollInProgress }
    }
    // Where the large title sits in the window, written by its layout: the bar folds in once the
    // title has gone under it, whatever its length or the lines below it.
    val titleTop = remember { androidx.compose.runtime.mutableFloatStateOf(Float.NaN) }
    val drag = rememberPlaylistDrag(listState)
    drag.rows = rows
    drag.onDrop = { move ->
        vm.moveRow(move) { ok ->
            if (!ok) com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.playlist_change_refused))
        }
    }
    // The page has the new order (or had it put back): its own rows are shown again.
    LaunchedEffect(p, reordering) { drag.settle() }
    val findFocus = remember { FocusRequester() }
    val findStop = with(LocalDensity.current) { immersiveTopContentPadding().roundToPx() }
    // Opening the search carries the page up to it, so the field lands just clear of the bar with
    // the tracks under it. Done as an effect so the row it scrolls to is already in the list.
    // A page come back to with its search open stays where it was left, its keyboard down.
    val findSeen = remember { booleanArrayOf(finding) }
    val findAt = FIND_ITEM_INDEX + (if (p.type == "liked" && p.partialRefresh) 1 else 0) +
        (if (vm.collabLocked.value && !vm.editableContext.value) 1 else 0)
    LaunchedEffect(finding) {
        if (findSeen[0] == finding) return@LaunchedEffect
        findSeen[0] = finding
        if (finding) {
            if (reduceMotion) listState.scrollToItem(findAt, -findStop) else listState.animateScrollToItem(findAt, -findStop)
            runCatching { findFocus.requestFocus() }
        } else find = ""
    }

    val refreshing by vm.refreshing
    val preferLight = Immersive.light
    // Liked Songs stands on a page of its own; only its stack of sleeves takes a cover's tint, and
    // that from the collection's first sleeve, not the one being played or touched.
    val sleeveCover = if (useLikedStack) likedCovers.firstOrNull().orEmpty() else ""
    var sleeveTint by remember(sleeveCover, preferLight) { mutableStateOf(knownEditorialArtwork(context, sleeveCover, preferLight)) }
    LaunchedEffect(sleeveCover, preferLight) {
        if (sleeveTint == null) sleeveTint = loadEditorialArtwork(context, sleeveCover, preferLight)
    }
    // The settled colour, for what is composed with it; the page itself draws [PageLight.ground].
    val editorialGround = pageLight.palette.ground
    val itemInk = if (editorial) rememberCollectionItemInk(pageLight.palette) else null
    Box(Modifier.fillMaxSize()) {
    // Glass samples the visible ground, wash and rows, including the empty space under the dock.
    // Keep the existing list-only Frosted/Reduce Motion material and the controls outside the lens.
    Box(
        Modifier.matchParentSize().immersiveHazeSource(frost = null).then(
            if (editorial) Modifier.drawBehind { drawRect(pageLight.ground()) }
            else Modifier.background(if (apple) applePagePage(tint) else Immersive.Page),
        ),
    ) {
      // The Apple page's wash, or the cover, full bleed up under the bar, behind the list rather
      // than in it.
      if (apple) {
          if (!editorial) ApplePageWash(p.coverUri, isLiked, tint, Modifier.matchParentSize())
      } else {
          // An album scrolled past its artwork has no visible endpoint on Back.
          val artworkModifier = if (sharedCover == null) Modifier else {
              val artHeightPx = with(LocalDensity.current) { art.roundToPx() }
              val artworkVisible = remember(listState, artHeightPx) {
                  derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < artHeightPx }
              }
              if (artworkVisible.value) sharedCover.artworkModifier() else Modifier
          }
          AlbumBackdrop(
              coverUrl = mainCoverUrl,
              previewUrl = sharedCover?.coverUrl,
              tint = tint,
              isLiked = isLiked,
              artHeight = art,
              listState = listState,
              modifier = Modifier.matchParentSize(),
              artworkModifier = artworkModifier,
          )
      }
      // Pull down to read the page again, as in the Classic look.
      ImmersiveRefresh(
        refreshing = refreshing,
        onRefresh = { vm.refresh() },
        top = immersiveTopContentPadding(),
      ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize().immersiveHazeSource(backdrop = null).immersiveChromeScroll(),
        ) {
            item(key = "header") {
                // The header's own share of the player: read in the item, so a track change or a
                // pause redraws this one item and not the page's list around it.
                val isThisContext = if (scopedPlayback) thisSubset() else thisContext.value
                val playing = playerVm.currentSongPlayingState.value
                if (apple) AppleContextHeader(
                    navController = navController,
                    artworkUrl = mainCoverUrl,
                    previewUrl = sharedCover?.coverUrl,
                    artworkModifier = sharedCover?.artworkModifier(CoverCorners(if (hero != null) 0.dp else 8.dp)) ?: Modifier,
                    p = p,
                    likedArtwork = if (useLikedStack) ({
                        LikedRecentMarquee(recent, active = animateRecent && settled && !showFilters,
                            ground = editorialGround, modifier = Modifier.fillMaxWidth().height(stage)) {
                            LikedSongsSleeves(
                                likedCovers, editorialGround, sleeveTint?.ground, settled, likedIntroPlayed,
                                onIntroPlayed = { likedIntroPlayed = true },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }) else null,
                    likedFilters = if (useLikedStack) ({
                        LikedUnderlineRail(catalog = facetIndex, selected = selected, ready = facetIndex != null, matchCount = rows.size.takeIf { resolved != null },
                            onSelect = { rememberedFilter = filter.copy(applied = it) },
                            onBrowse = { rememberedFilter = filter.copy(draft = selected, query = "", group = null) })
                    }) else null,
                    filteredCount = if (useLikedStack && resolved != null) rows.size else null,
                    status = if (editorial) ({ CollectionStatusLine(p, sort.takeIf { findable }) }) else null,
                    onAddSongs = if (canAddSongs) ({ addingSongs = true }) else null,
                    playbackEnabled = !playbackPending && (!scopedPlayback || rows.isNotEmpty()),
                    art = art,
                    titleTop = titleTop,
                    editorial = editorial,
                    hero = hero,
                    ground = pageLight.ground,
                    isLiked = isLiked,
                    isThisContext = isThisContext,
                    playing = playing,
                    saved = SongPlayer.library[p.uri] ?: contextSaved,
                    smart = smart,
                    shuffled = isThisContext && (shuffle || smart),
                    onPlay = ::onPlay,
                    onShuffle = ::onShuffle,
                    onToggleSaved = { vm.toggleContextSaved(p) },
                    onToggleSmart = ::toggleSmart,
                    onAskRemoveDownloads = { askRemoveDownloads = true },
                    members = crew,
                    onMembers = { showMembers = true },
                    moving = moving.takeIf { canMove },
                    onMove = { moving = !moving },
                    onFind = if (findable && all.isNotEmpty()) ({ finding = !finding }) else null,
                    finding = finding,
                    sortable = findable,
                    customSort = sort.isCustom,
                    onSort = { sortMenu = true },
                    // The menu hangs off the circle that opens it, so it opens where the bar's did.
                    sortSheet = ({
                        SortMenu(
                            open = sortMenu,
                            sort = sort,
                            onDismiss = { sortMenu = false },
                            onSort = { sort = it; TrackOrder.save(context, p.uri, it) },
                        )
                    }),
                ) else ContextHeader(
                    navController = navController,
                    p = p,
                    artHeight = art,
                    titleTop = titleTop,
                    isThisContext = isThisContext,
                    playing = playing,
                    saved = SongPlayer.library[p.uri] ?: contextSaved,
                    smart = smart,
                    shuffled = isThisContext && (shuffle || smart),
                    onPlay = ::onPlay,
                    onShuffle = ::onShuffle,
                    onToggleSaved = { vm.toggleContextSaved(p) },
                    onToggleSmart = ::toggleSmart,
                    onAskRemoveDownloads = { askRemoveDownloads = true },
                    members = crew,
                    onMembers = { showMembers = true },
                    moving = moving.takeIf { canMove },
                    onMove = { moving = !moving },
                )
            }
            if (p.type == "liked" && p.partialRefresh) item(key = "liked-partial-refresh") {
                Column(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 6.dp)) {
                    Text(stringResource(R.string.liked_partial_refresh), style = Immersive.Caption, color = Immersive.TextSecondary)
                    TextButton(onClick = vm::refresh, enabled = !refreshing) {
                        Text(stringResource(R.string.retry_button), style = Immersive.BodyStrong.copy(color = Immersive.AccentInk))
                    }
                }
            }
            // Someone else's collaborative playlist this account was never invited to.
            if (vm.collabLocked.value && !vm.editableContext.value) item(key = "collab-locked") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp)).background(Immersive.Raised).padding(12.dp),
                ) {
                    Icon(androidx.compose.material.icons.Icons.Outlined.Group, contentDescription = null, tint = Immersive.TextSecondary, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.playlist_collab_locked, p.ownerName.ifBlank { stringResource(R.string.playlist_collab_owner) }),
                        style = Immersive.Caption.copy(color = Immersive.TextSecondary),
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
            }
            if (finding && findable) item(key = "find") {
                ImmersiveSearchField(
                    query = find,
                    onQueryChange = { find = it },
                    onSubmit = {},
                    focusRequester = findFocus,
                    placeholder = stringResource(
                        if (p.type == "liked") R.string.find_in_context_edit_text_liked_songs_hint else R.string.find_in_context_edit_text_playlist_hint,
                    ),
                    modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 8.dp),
                )
            }
            if (resolved == null && useLikedStack) item(key = "liked-results-loading") {
                Text(stringResource(R.string.liked_filters_preparing),
                    Modifier.padding(horizontal = Immersive.Gutter, vertical = 12.dp),
                    style = Immersive.Caption, color = Immersive.TextSecondary)
            }
            if (resolved != null && rows.isEmpty() && useLikedStack && !narrowing && term.isBlank() && p.complete) {
                item(key = "liked-empty") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(if (p.tracks.isEmpty()) R.string.liked_empty_audit else R.string.liked_hidden_tracks),
                            style = Immersive.Subhead, color = Immersive.Text)
                        TextButton(onClick = { navController.navigate(Routes.Search.route) { launchSingleTop = true } }) {
                            Text(stringResource(R.string.liked_find_music), style = Immersive.BodyStrong.copy(color = Immersive.AccentInk))
                        }
                    }
                }
            }
            if (resolved != null && rows.isEmpty() && narrowing && term.isBlank()) item(key = "liked-filter-empty") {
                Column(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.liked_filter_no_songs), style = Immersive.Subhead)
                    TextButton(onClick = { rememberedFilter = filter.copy(applied = emptySet()) }) {
                        Text(stringResource(R.string.liked_filter_clear), style = Immersive.BodyStrong.copy(color = Immersive.AccentInk))
                    }
                }
            }
            if (resolved != null && rows.isEmpty() && find.isNotBlank()) item(key = "find-empty") {
                ImmersiveMessageState(stringResource(R.string.assisted_curation_search_empty_view_no_result_title, find.trim()))
            }
            if (reordering) item(key = "reorder-hint") {
                Text(
                    stringResource(R.string.playlist_reorder_hint),
                    style = Immersive.Caption.copy(color = itemInk?.secondary ?: Immersive.TextSecondary),
                    modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp),
                )
            }
            val numbered = p.type == "album"
            // While a song is moved: the rows in the order under the finger.
            val (baseRows, keys) = shown
            val listed = drag.order?.takeIf { reordering } ?: baseRows
            itemsIndexed(listed, key = { i, song -> if (reordering) PlaylistReorder.key(song) else keys[i] }, contentType = { _, _ -> "song" }) { index, song ->
                Column(if (reordering) movableRow(drag, song, if (editorial) lerp(editorialGround, pageLight.palette.ink, .10f) else Immersive.Raised)
                    else if (closingGap) immersiveItemPlacement() else Modifier) {
                    com.music.spotui.ui.components.SwipeToQueue(
                        song,
                        // Left takes the song out of a playlist the user owns; nowhere else is there a
                        // list to take it out of, so there the row does not travel left at all.
                        end = if (canRemoveFromPlaylist) com.music.spotui.ui.components.SwipeAction(
                            stringResource(R.string.queue_swipe_remove),
                            Icons.Rounded.DeleteOutline,
                        ) { removeFromThisPlaylist(song) } else null,
                        style = com.music.spotui.ui.components.immersiveSwipeStyle().let {
                            // Liked-by-artist stands on a wash: the rows let it run between and under them.
                            it.copy(row = if (editorial) editorialGround else if (apple) applePagePage(tint) else it.row, clearAtRest = apple)
                        },
                        // While a row is carried, the drag owns the finger.
                        enabled = !reordering,
                    ) {
                        // Collaborative: the small face of who added the song. Being moved: its handle.
                        val adder = vm.adders.value.let { a -> a["row:" + song.rowUid] ?: a["song:" + song.spotifyTrackId] }
                        val trails: (@Composable () -> Unit)? = if (adder == null && !reordering) null else {
                            {
                                if (adder != null) com.music.spotui.ui.components.ProfileAvatar(adder.imageUrl, adder.name, 22.dp)
                                if (reordering) Icon(
                                    Icons.Rounded.DragHandle,
                                    contentDescription = stringResource(R.string.edit_playlist_items_move_chip),
                                    tint = itemInk?.secondary ?: Immersive.TextSecondary,
                                    modifier = Modifier.padding(start = if (adder != null) 8.dp else 0.dp)
                                        .then(drag.moveActions(index, song.rowUid)).then(drag.handle(song.rowUid))
                                        .size(48.dp).padding(10.dp),
                                )
                            }
                        }
                        // As in the Classic list: the heart and the download of the song, from the same state
                        // (what Spotify last reported, the list's one batch check, the downloads kept on the phone).
                        // Each is followed for this song alone: a download writes the store a few times a
                        // track, and a row that read it plainly redrew for every other row's writes.
                        val thisSong by remember(song.id) { derivedStateOf { playerVm.currentSongId.value == song.id } }
                        val thisPlaying by remember(song.id) {
                            derivedStateOf { playerVm.currentSongId.value == song.id && playerVm.currentSongPlayingState.value }
                        }
                        val likes by remember(song.id) {
                            derivedStateOf { com.music.spotui.di.trackSaved(song.spotifyTrackId, vm.savedUris.value) }
                        }
                        val keep by remember(song.id) { derivedStateOf { OfflineStore.statusOf(song.spotifyTrackId) } }
                        if (apple) AppleTrackRow(
                            song = song,
                            playing = thisPlaying,
                            current = thisSong,
                            onClick = {
                                dismissKeyboard()
                                tapper.tap(song) { playRow(song) }
                            },
                            onMore = { menuSong = song },
                            trackNumber = if (numbered) index + 1 else null,
                            // An album's page carries the length of each song, as Apple's does.
                            duration = if ((numbered || editorial) && song.durationMs > 0) formatDuration(song.durationMs) else null,
                            compactAlbum = editorial && numbered,
                            editorial = editorial,
                            liked = likes,
                            offline = keep,
                            trailing = trails,
                        ) else ImmersiveSongRow(
                            song = song,
                            playing = thisPlaying,
                            current = thisSong,
                            onClick = {
                                dismissKeyboard()
                                tapper.tap(song) { playRow(song) }
                            },
                            onMore = { menuSong = song },
                            trackNumber = if (numbered) index + 1 else null,
                            showDuration = numbered,
                            showAlbum = !numbered,
                            liked = likes,
                            offline = keep,
                            trailing = trails,
                        )
                    }
                    // The Apple page lets the wash run between its rows; this look draws a rule.
                    if (index < rows.lastIndex && (!apple || editorial)) {
                        ImmersiveRowDivider(when {
                            editorial -> Immersive.Gutter + EditorialTrackLeadingSize + EditorialTrackGap
                            numbered -> NumberedDividerInset
                            else -> ImmersiveRowDividerInset
                        })
                    }
                }
            }
            // Phone files added to this playlist on this phone (the catalogue can't hold them).
            if (p.type == "playlist") {
                val playlistId = p.uri.substringAfterLast(":")
                val additions = LocalPlaylists.additions[playlistId].orEmpty()
                if (additions.isNotEmpty()) {
                    item(key = "local-header") { SectionHeader(stringResource(R.string.local_added_section), modifier = Modifier.padding(top = 14.dp), itemInk = itemInk) }
                    itemsIndexed(additions, key = { _, item -> "local:${item.key}" }, contentType = { _, _ -> "song" }) { index, item ->
                        val track = item.toTrack()
                        // Each row's own share of the player: a track change or a pause redraws the
                        // rows whose answer flipped, not every phone file on the page.
                        val current by remember(item.key) {
                            derivedStateOf { LocalPlayer.active.value && SongPlayer.nowPlaying.value.uri == "local:${track.id}" }
                        }
                        val playing by remember(item.key) {
                            derivedStateOf { current && playerVm.currentSongPlayingState.value }
                        }
                        ImmersiveListRow(
                            title = item.title,
                            itemInk = itemInk,
                            subtitle = item.artist,
                            imageUrl = item.artUri,
                            round = false,
                            playing = playing,
                            current = current,
                            onClick = { LocalPlayer.play(additions.map { it.toTrack() }, index, context = p.name) },
                            trailing = {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.immersive_detail_remove_local),
                                    tint = itemInk?.secondary ?: Immersive.TextSecondary,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .immersiveClickable(onClick = { LocalPlaylists.removeFromSpotify(playlistId, item.key) })
                                        .padding(8.dp),
                                )
                            },
                        )
                    }
                }
            }
            // "Recommended songs", as under an own playlist in the official apps (an empty one too).
            if (p.type == "playlist" && vm.editableContext.value && find.isBlank() && !p.isBlend) immersiveRecommended(vm, p, context, playerVm, itemInk)
            // An album: "More like this", albums close to its first song.
            if (p.type == "album") item(key = "similar") {
                SimilarAlbums(navController, p.tracks.firstOrNull()?.spotifyTrackId.orEmpty(), p.uri, itemInk)
            }
            // The back of the sleeve: when it came out, on which label, how much of it there is.
            if (editorial && p.type == "album" && p.complete && p.tracks.isNotEmpty()) item(key = "album-credits") { AlbumBackCover(p, itemInk) }
        }
      }
    }
        FastScrollbar(listState, Modifier.align(Alignment.CenterEnd))

        // Search, sort and the playlist's menu live in the bar, over the artwork they act on: the
        // bar's own surface, its small cover and its title arrive as the large title goes under it.
        // The Apple page has no bar: the discs float on the wash, the title fades between them.
        val hasActions = findable || p.type == "playlist" || p.type == "album"
        val collapse = rememberImmersiveArtworkCollapse(titleTop, listState = listState)
        if (apple) AppleFloatingBar(
            title = p.name,
            collapse = collapse,
            onBack = { navController.navigateUp() },
            onShare = { com.music.spotui.ui.components.SpotifyCode.show(com.music.spotui.ui.components.ShareTarget(p.uri, p.name, p.ownerName, p.coverUri)) },
            onMore = if (hasActions) ({ showCollectionOptions() }) else null,
            buttonSize = if (editorial) 48.dp else 44.dp,
            ground = if (editorial) pageLight.ground else applePagePage(tint).let { fixed -> { fixed } },
        ) else ImmersiveArtworkBar(
            title = p.name,
            collapse = collapse,
            onBack = { navController.navigateUp() },
            cover = {
                if (isLiked) LikedSleeve(Modifier.size(30.dp), IMMERSIVE_BAR_COVER)
                else ImmersiveCover(
                    url = p.coverUri,
                    modifier = Modifier.size(30.dp),
                    shape = IMMERSIVE_BAR_COVER,
                    border = false,
                )
            },
            actions = if (hasActions) {
                {
                    if (findable && all.isNotEmpty()) ImmersiveBarAction(
                        icon = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.immersive_detail_find),
                        onClick = { finding = !finding },
                        tint = if (finding) Immersive.AccentInk else Immersive.Text,
                    )
                    if (findable) Box {
                        ImmersiveBarAction(
                            icon = Icons.Rounded.SwapVert,
                            contentDescription = stringResource(R.string.filter_and_sort_sort_section_title),
                            onClick = { sortMenu = true },
                            tint = if (sort.isCustom) Immersive.Text else Immersive.AccentInk,
                        )
                        SortMenu(
                            open = sortMenu,
                            sort = sort,
                            onDismiss = { sortMenu = false },
                            onSort = { sort = it; TrackOrder.save(context, p.uri, it) },
                        )
                    }
                    if (p.type == "playlist" || p.type == "album" || p.type == "liked" || p.type == "liked-artist") ImmersiveBarAction(
                        icon = Icons.Rounded.MoreHoriz,
                        contentDescription = stringResource(R.string.content_description_context_menu),
                        onClick = { if (p.type == "playlist") playlistMenu = true else albumMenu = true },
                    )
                }
            } else null,
        )
        // The status bar stands on the header's photo until the bar has folded in over it.
        if (hero != null) {
            val overArt by remember(collapse) { derivedStateOf { collapse() < .5f } }
            LaunchedEffect(overArt) { onStatusOverArt(overArt) }
        } else LaunchedEffect(Unit) { onStatusOverArt(false) }
        // Opened from a collaborative-playlist invitation (…?pt=): the playlist is joined from here.
        InviteJoinBar(vm, p, Modifier.align(Alignment.BottomCenter).padding(start = Immersive.Gutter, end = Immersive.Gutter, bottom = Immersive.BottomChrome))
    }
}

/** Resolve the current Liked Songs identity, not the one active when this file was loaded. */
private val LikedTint get() = com.music.spotui.ui.immersive.ImmersiveIdentity.LikedTint

/**
 * Everything above the track list of the page this app always had: the place the full-bleed
 * sleeve takes, the title, the owner, the meta line, the description, the Play and Shuffle pair
 * and the round buttons. The artwork behind it is [AlbumBackdrop].
 */
@Composable
private fun ContextHeader(
    navController: NavController,
    p: ContextPageModel,
    artHeight: Dp,
    titleTop: androidx.compose.runtime.MutableFloatState,
    isThisContext: Boolean,
    playing: Boolean,
    saved: Boolean,
    smart: Boolean,
    shuffled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onToggleSaved: () -> Unit,
    onToggleSmart: () -> Unit,
    onAskRemoveDownloads: () -> Unit,
    members: List<app.myspoti.api.PlaylistMember> = emptyList(),
    onMembers: () -> Unit = {},
    /** Whether the songs' handles are out; null: the songs cannot be moved here (no "Move" button). */
    moving: Boolean? = null,
    onMove: () -> Unit = {},
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The artwork itself is drawn behind the page (AlbumBackdrop): this holds the place it takes
        // in the list and hangs the page's title, owner and meta line on its foot, where the scrim
        // has already turned to the page's colour.
        Column(
            // Keep the name over the darkened/lightened foot of the art, clear of Back
            // and the Liked heart. A long name can grow down into the scrolling page.
            modifier = Modifier.fillMaxWidth().heightIn(min = artHeight)
                .padding(horizontal = HeaderGutter)
                .padding(top = maxOf(immersiveTopContentPadding(), artHeight * .68f)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom,
        ) {
            Text(
                text = p.name,
                style = Immersive.LargeTitle.copy(fontSize = 30.sp, lineHeight = 36.sp),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
                    .onGloballyPositioned { titleTop.floatValue = it.positionInRoot().y },
            )
            HeaderOwnerAndMeta(navController, p, members, onMembers)
        }
        if (p.description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = com.music.spotui.ui.components.rememberLinkedText(p.description, Immersive.AccentInk),
                style = Immersive.Subhead,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = HeaderGutter),
            )
        }
        if (p.tracks.isNotEmpty()) {
            val thisPlaying = isThisContext && playing
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ImmersiveButton(
                    text = stringResource(if (thisPlaying) R.string.immersive_detail_pause else R.string.immersive_shell_play),
                    icon = if (thisPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    onClick = onPlay,
                    modifier = Modifier.weight(1f),
                )
                ImmersiveButton(
                    text = stringResource(R.string.immersive_shell_shuffle),
                    icon = if (shuffled && smart) Icons.Rounded.AutoAwesome else Icons.Rounded.Shuffle,
                    onClick = onShuffle,
                    // Lit while this list plays shuffled (or smart-shuffled): a tap then plays another random song.
                    filled = shuffled,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (p.type != "liked") ImmersiveCircleButton(
                    icon = if (saved) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = stringResource(if (saved) R.string.immersive_detail_unsave else R.string.immersive_detail_save),
                    onClick = onToggleSaved,
                    tint = if (saved) Immersive.AccentInk else Immersive.Text,
                )
                PageDownloadButton(p, onAskRemoveDownloads)
                if (SmartShuffle.canPlay(p.uri)) ImmersiveCircleButton(
                    icon = Icons.Rounded.AutoAwesome,
                    contentDescription = stringResource(R.string.smart_shuffle_title),
                    onClick = onToggleSmart,
                    tint = if (smart) Immersive.AccentInk else Immersive.Text,
                )
                // "Move": a handle on each song, to put them in another order (again: done).
                if (moving != null) ImmersiveCircleButton(
                    icon = Icons.Rounded.DragHandle,
                    contentDescription = stringResource(if (moving) R.string.done else R.string.edit_playlist_items_move_chip),
                    onClick = onMove,
                    tint = if (moving) Immersive.AccentInk else Immersive.Text,
                )
            }
        }
    }
}

/**
 * The header of the Apple Music page, top to bottom as the app draws it: the square sleeve inset on
 * the wash, the title in bold, who it belongs to, the meta line, one white Play capsule between a
 * shuffle and a save, the smaller row of the page's other controls, and the description set left
 * under two lines.
 *
 * Nothing here is full width: the art keeps an edge to meet the wash, and the list under it has no
 * rules, so the wash runs the whole page.
 */
@Composable
private fun AppleContextHeader(
    navController: NavController,
    artworkUrl: String,
    /** The tapped card's picture, held under [artworkUrl] while the page's own is fetched. */
    previewUrl: String?,
    artworkModifier: Modifier,
    p: ContextPageModel,
    likedArtwork: (@Composable () -> Unit)?,
    likedFilters: (@Composable () -> Unit)? = null,
    filteredCount: Int? = null,
    /** A quiet line under the meta one: how much is on the phone, and the order in use. */
    status: (@Composable () -> Unit)? = null,
    /** An own playlist with nothing in it: the button that stands where Play will. */
    onAddSongs: (() -> Unit)? = null,
    playbackEnabled: Boolean = true,
    art: Dp,
    titleTop: androidx.compose.runtime.MutableFloatState,
    editorial: Boolean,
    hero: Dp?,
    ground: () -> Color,
    isLiked: Boolean,
    isThisContext: Boolean,
    playing: Boolean,
    saved: Boolean,
    smart: Boolean,
    shuffled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onToggleSaved: () -> Unit,
    onToggleSmart: () -> Unit,
    onAskRemoveDownloads: () -> Unit,
    members: List<app.myspoti.api.PlaylistMember> = emptyList(),
    onMembers: () -> Unit = {},
    moving: Boolean? = null,
    onMove: () -> Unit = {},
    /** "Find in this list", when there is a list to search; null hides the circle. */
    onFind: (() -> Unit)? = null,
    finding: Boolean = false,
    sortable: Boolean = false,
    customSort: Boolean = false,
    onSort: () -> Unit = {},
    /** The "sort by" menu, drawn under the circle that opens it. */
    sortSheet: (@Composable () -> Unit)? = null,
) {
    val compact = likedArtwork != null
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = if (compact) 2.dp else 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val identity: @Composable () -> Unit = {
            Text(
                text = p.name,
                style = Immersive.LargeTitle.copy(
                    fontFamily = if (editorial) families(AppFont.CAL_SANS).display else Immersive.LargeTitle.fontFamily,
                    fontSize = 28.sp, lineHeight = 32.sp,
                    color = LocalEditorialArtwork.current?.ink ?: Immersive.Text,
                ),
                textAlign = TextAlign.Center,
                // The expanded heading can grow, so even with animations off the whole name
                // remains readable without relying on the compact bar's marquee.
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = Immersive.Gutter)
                    .onGloballyPositioned { titleTop.floatValue = it.positionInRoot().y },
            )
            HeaderOwnerAndMeta(navController, p, members, onMembers, apple = true, editorial = editorial,
                metaOverride = filteredCount?.let { pluralStringResource(R.plurals.liked_songs_header_metadata_text, it, it) })
            status?.invoke()
        }
        if (likedArtwork != null) {
            Spacer(Modifier.height(immersiveTopContentPadding() - 9.dp))
            likedArtwork()
            Spacer(Modifier.height(5.dp))
            identity()
        } else if (hero != null) {
            Box(Modifier.fillMaxWidth().heightIn(min = hero)) {
                ImmersiveCover(artworkUrl, Modifier.matchParentSize().then(artworkModifier), RectangleShape, border = false, previewUrl = previewUrl, fade = true)
                // Read while drawing: the foot follows the page's colour as it cross-fades in.
                Box(Modifier.matchParentSize().drawBehind {
                    val page = ground()
                    drawRect(Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = HERO_TOP_VEIL), .20f to Color.Transparent,
                        .44f to Color.Transparent, .70f to page.copy(alpha = .58f), 1f to page,
                    ))
                })
                val inset = immersiveTopContentPadding()
                // Only the artwork has a minimum height; large text is allowed to push the header
                // taller rather than clip below fixed artwork bounds.
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(min = hero)
                        .padding(top = inset + 22.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                    content = { identity() },
                )
            }
        } else {
            Spacer(Modifier.height(immersiveTopContentPadding()))
            Box(Modifier.size(if (editorial) art * .87f else art)) {
                if (isLiked) LikedSleeve(Modifier.matchParentSize(), AppleSleeveShape)
                else ImmersiveCover(artworkUrl, Modifier.matchParentSize().then(artworkModifier), AppleSleeveShape, border = false, previewUrl = previewUrl, fade = true)
            }
            Spacer(Modifier.height(if (editorial) 14.dp else 18.dp))
            identity()
        }
        if (p.tracks.isNotEmpty()) {
            val thisPlaying = isThisContext && playing
            Spacer(Modifier.height(if (compact) 11.dp else if (editorial) 14.dp else 20.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (editorial) 12.dp else 18.dp)) {
                AppleGlassCircle(
                    icon = if (shuffled && smart) Icons.Rounded.AutoAwesome else Icons.Rounded.Shuffle,
                    contentDescription = stringResource(R.string.immersive_shell_shuffle),
                    onClick = onShuffle,
                    enabled = playbackEnabled,
                    tint = pageControlInk(lit = shuffled),
                    size = if (editorial) 52.dp else 46.dp,
                )
                ApplePlayPill(playing = thisPlaying, onClick = onPlay, editorial = editorial, enabled = playbackEnabled)
                if (p.type == "liked") {
                    // Nothing to add or save on Liked Songs, but the capsule stays the middle of three.
                    Spacer(Modifier.size(if (editorial) 52.dp else 46.dp))
                } else {
                    AppleGlassCircle(
                        // The plus of the Apple Music page: what it adds is the page itself, and a
                        // filled heart says it is already in the library.
                        icon = if (saved) Icons.Rounded.Favorite else Icons.Rounded.Add,
                        contentDescription = stringResource(if (saved) R.string.immersive_detail_unsave else R.string.immersive_detail_save),
                        onClick = onToggleSaved,
                        tint = pageControlInk(lit = saved),
                        size = if (editorial) 52.dp else 46.dp,
                    )
                }
            }
            Spacer(Modifier.height(if (compact) 8.dp else if (editorial) 14.dp else 12.dp))
            likedFilters?.invoke()
            if (!editorial) {
                // The page's other controls, a step smaller than the three above them, as they were.
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PageDownloadButton(p, onAskRemoveDownloads, size = 40.dp)
                    if (SmartShuffle.canPlay(p.uri)) ImmersiveCircleButton(
                        icon = Icons.Rounded.AutoAwesome,
                        contentDescription = stringResource(R.string.smart_shuffle_title),
                        onClick = onToggleSmart,
                        tint = if (smart) Immersive.AccentInk else Immersive.Text,
                        size = 40.dp,
                    )
                    if (moving != null) ImmersiveCircleButton(
                        icon = Icons.Rounded.DragHandle,
                        contentDescription = stringResource(if (moving) R.string.done else R.string.edit_playlist_items_move_chip),
                        onClick = onMove,
                        tint = if (moving) Immersive.AccentInk else Immersive.Text,
                        size = 40.dp,
                    )
                    // The bar these replaced carried "find" and "sort": they live here now, beside the
                    // list they change, rather than in a second floating cluster over the art.
                    if (onFind != null) ImmersiveCircleButton(
                        icon = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.immersive_detail_find),
                        onClick = onFind,
                        tint = if (finding) Immersive.AccentInk else Immersive.Text,
                        size = 40.dp,
                    )
                    if (sortable) Box {
                        ImmersiveCircleButton(
                            icon = Icons.Rounded.SwapVert,
                            contentDescription = stringResource(R.string.filter_and_sort_sort_section_title),
                            onClick = onSort,
                            tint = if (customSort) Immersive.Text else Immersive.Accent,
                            size = 40.dp,
                        )
                        sortSheet?.invoke()
                    }
                }
            }
        }
        if (p.tracks.isEmpty() && p.complete && p.type == "playlist") EmptyPlaylist(onAddSongs)
        if (p.description.isNotBlank()) AppleDescription(p.description)
        Spacer(Modifier.height(if (compact) 2.dp else 8.dp))
    }
}

/** A header control's glyph: the page's ink, or the accent taken to read on the page when it is [lit]. */
@Composable
private fun pageControlInk(lit: Boolean): Color {
    val page = LocalEditorialArtwork.current ?: return if (lit) Immersive.AccentInk else Immersive.Text
    return if (lit) page.readable(Immersive.AccentInk) else page.ink
}

/** "Downloading 12 of 80 · Sort: Title". Nothing is drawn when there is nothing to say. */
@Composable
private fun CollectionStatusLine(p: ContextPageModel, sort: TrackOrder?) {
    val download = com.music.spotui.ui.immersive.sheets.rememberCollectionDownload(p)
    val ink = LocalEditorialArtwork.current?.secondary ?: Immersive.TextSecondary
    val kept = when {
        !download.kept || download.total == 0 -> null
        download.busy -> stringResource(R.string.collection_status_downloading, download.done, download.total)
        download.done >= download.total -> stringResource(R.string.collection_downloaded)
        else -> stringResource(R.string.collection_status_partly, download.done, download.total)
    }
    val order = sort?.takeIf { !it.isCustom }?.let { stringResource(R.string.collection_status_sort, stringResource(it.sort.label)) }
    val said = listOfNotNull(kept, order)
    if (said.isEmpty()) return
    Row(Modifier.padding(horizontal = HeaderGutter).padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (kept != null) {
            if (download.busy) CircularProgressIndicator(
                progress = { download.done.toFloat() / download.total }, color = ink, trackColor = ink.copy(alpha = .25f),
                strokeWidth = 1.5.dp, modifier = Modifier.size(12.dp),
            ) else Icon(Icons.Rounded.ArrowDownward, contentDescription = null, tint = ink, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(
            said.joinToString(" · "), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = Immersive.Caption.copy(fontFamily = SpotlessBodyFont, color = ink),
        )
    }
}

/** A playlist with nothing in it says so and, where the user may change it, how to start. */
@Composable
private fun EmptyPlaylist(onAddSongs: (() -> Unit)?) {
    val page = LocalEditorialArtwork.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = HeaderGutter).padding(top = 18.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.collection_empty_title), textAlign = TextAlign.Center,
            style = Immersive.BodyStrong.copy(color = page?.ink ?: Immersive.Text))
        if (onAddSongs != null) {
            Text(stringResource(R.string.collection_empty_own_detail), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                style = Immersive.Subhead.copy(color = page?.secondary ?: Immersive.TextSecondary))
            val face = page?.ink ?: Immersive.Text
            Row(
                Modifier.immersiveClickable(onClick = onAddSongs).heightIn(min = 52.dp).glassRim(CircleShape).clip(CircleShape).background(face)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val glyph = if (face.luminance() > .18f) Color(0xFF141216) else Color.White
                Icon(Icons.Rounded.Add, contentDescription = null, tint = glyph, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.collection_add_songs), style = Immersive.BodyStrong.copy(color = glyph))
            }
        }
    }
}

/** What the back of an album's sleeve says: its date, how much music, who made it and the label. */
@Composable
private fun AlbumBackCover(p: ContextPageModel, itemInk: ImmersiveItemInk?) {
    val released = remember(p.releaseDate) { albumReleaseDay(p.releaseDate) }
    val length = remember(p.tracks) { albumLength(p.tracks.sumOf { it.durationMs.toLong() }) }
    val lines = buildList {
        if (released.isNotBlank()) add(stringResource(R.string.album_credits_released, released))
        add(listOf(pluralStringResource(R.plurals.liked_songs_header_metadata_text, p.tracks.size, p.tracks.size), length)
            .filter { it.isNotBlank() }.joinToString(" · "))
        if (p.ownerName.isNotBlank()) add(p.ownerName)
        if (p.label.isNotBlank()) add(p.label)
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        SectionHeader(stringResource(R.string.album_credits_title), itemInk = itemInk)
        lines.forEach { line ->
            Text(line, style = Immersive.Subhead.copy(color = itemInk?.secondary ?: Immersive.TextSecondary),
                modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 2.dp))
        }
    }
}

/** "17 May 2024" from a full date, the year alone when that is all Spotify knows, else nothing. */
internal fun albumReleaseDay(iso: String): String {
    val day = runCatching { java.time.LocalDate.parse(iso.take(10)) }.getOrNull() ?: return iso.take(4)
    // Spotify writes a year it knows nothing more of as its first day.
    if (day.dayOfYear == 1) return iso.take(4)
    return day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG))
}

/** "42 min", "1 hr, 12 min", in the phone's language; empty when the length is unknown. */
private fun albumLength(ms: Long): String {
    if (ms <= 0) return ""
    val minutes = ((ms + 30_000) / 60_000).coerceAtLeast(1)
    val hour = android.icu.util.Measure(minutes / 60, android.icu.util.MeasureUnit.HOUR)
    val minute = android.icu.util.Measure(minutes % 60, android.icu.util.MeasureUnit.MINUTE)
    val format = android.icu.text.MeasureFormat.getInstance(java.util.Locale.getDefault(), android.icu.text.MeasureFormat.FormatWidth.SHORT)
    return if (minutes < 60) format.formatMeasures(minute) else format.formatMeasures(hour, minute)
}

/**
 * The Apple Music page's description: two lines, set left under the controls, with MORE under it
 * once there is a third line behind it, and LESS once it is open. The link styling is the app's.
 */
@Composable
private fun AppleDescription(text: String) {
    val artwork = LocalEditorialArtwork.current
    val ink = artwork?.ink ?: Immersive.Text
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var clipped by remember(text) { mutableStateOf(false) }
    Column(
        // It opens as an artist's "About" does.
        Modifier.fillMaxWidth()
            .then(if (rememberReduceMotion()) Modifier else Modifier.animateContentSize())
            .padding(horizontal = Immersive.Gutter, vertical = 12.dp),
    ) {
        Text(
            text = com.music.spotui.ui.components.rememberLinkedText(text, artwork?.readable(Immersive.AccentInk) ?: Immersive.Accent),
            style = Immersive.Subhead.copy(fontSize = 14.sp, lineHeight = 19.sp, color = artwork?.secondary ?: ink.copy(alpha = 0.78f)),
            maxLines = if (expanded) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) clipped = it.hasVisualOverflow },
            modifier = Modifier.fillMaxWidth(),
        )
        if (clipped || expanded) Text(
            text = stringResource(if (expanded) R.string.collection_less else R.string.collection_more),
            style = Immersive.Caption.copy(fontWeight = FontWeight.Bold, color = artwork?.secondary ?: ink.copy(alpha = 0.6f)),
            modifier = Modifier
                .padding(top = 2.dp)
                .immersiveClickable(onClick = { expanded = !expanded })
                .padding(vertical = 4.dp),
        )
    }
}

@Composable
private fun SyncDownloadedCollection(p: ContextPageModel, listKept: Boolean) {
    LaunchedEffect(p.uri, listKept, p.complete, p.freshForSync, p.tracks) {
        if (listKept && p.complete && p.freshForSync) OfflineCollections.sync(p)
    }
}

/**
 * The page's download control: an arrow, a progress ring while the songs download, then a bin once
 * they are all on the phone. It follows the catalogue, so a list downloaded elsewhere is in step.
 */
@Composable
private fun PageDownloadButton(
    p: ContextPageModel,
    onAskRemoveDownloads: () -> Unit,
    size: Dp = 44.dp,
) {
    val context = LocalContext.current
    val ids = remember(p.tracks) { p.tracks.map { it.spotifyTrackId }.filter { it.isNotBlank() }.distinct() }
    // The list's download state, read outside composition: the button follows a song settling or
    // starting without the header it sits in re-reading every track of the page for each write.
    val progress = remember(ids) {
        derivedStateOf {
            var done = 0
            var busy = false
            for (id in ids) {
                // Songs with no matching recording count as settled: the list can still be removed.
                if (OfflineStore.isDownloaded(id) || OfflineStore.status[id] == OfflineStatus.Unavailable) done++
                val st = OfflineStore.status[id]
                if (st == OfflineStatus.Queued || st is OfflineStatus.Downloading) busy = true
            }
            done to busy
        }
    }
    val (downloadedCount, busy) = progress.value
    val listKept = OfflineCollections.isDownloaded(p.uri)
    SyncDownloadedCollection(p, listKept)
    val onDownload = {
        if (listKept) onAskRemoveDownloads()
        else DownloadAsk.start(context) { q ->
            com.music.spotui.di.Haptics.confirm()
            OfflineCollections.download(p, q)
            com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.download_notification_downloading))
        }
    }
    DownloadCircle(downloadedCount, ids.size, busy, listKept, size, onClick = onDownload)
}

/**
 * The white Play pill of the Apple Music page: black glyph and word on white, a capsule of at least
 * 132 x 46 dp so the two discs either side of it never move as the word changes to Pause. A least
 * size, not a fixed one: at the phone's larger text sizes the word needs the room and the capsule
 * grows around it instead of cutting it (Dynamic Type).
 */
@Composable
private fun ApplePlayPill(playing: Boolean, onClick: () -> Unit, editorial: Boolean = false, enabled: Boolean = true) {
    val adaptive = LocalEditorialArtwork.current
    val face = adaptive?.ink ?: Immersive.Text
    val labelDark = Color(0xFF141216)
    // Decide by the actual fill, not an exact shade that only one of our palettes happens to use.
    val groundLuma = face.luminance() + .05f
    fun contrast(color: Color): Float {
        val ink = color.luminance() + .05f
        return maxOf(ink, groundLuma) / minOf(ink, groundLuma)
    }
    val preferred = if (adaptive == null) Immersive.Page else
        if (contrast(labelDark) >= contrast(Color.White)) labelDark else Color.White
    val glyphInk = if (contrast(preferred) >= 4.5f) preferred
        else if (groundLuma >= 1.05f / groundLuma * .05f) Color.Black else Color.White
    Row(
        modifier = Modifier
            .widthIn(min = if (editorial) 162.dp else 132.dp)
            .heightIn(min = if (editorial) 54.dp else 46.dp)
            .then(if (enabled) Modifier.glassRim(CircleShape) else Modifier)
            .clip(CircleShape)
            .background(if (enabled) face else face.copy(alpha = .4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = if (editorial) 8.dp else 0.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphSwap(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow) {
            Icon(it, contentDescription = null, tint = glyphInk, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(if (playing) R.string.immersive_detail_pause else R.string.collection_play),
            style = Immersive.BodyStrong.copy(color = glyphInk, fontSize = if (editorial) 17.sp else 15.sp,
                fontFamily = if (editorial) SpotlessBodyFont else Immersive.BodyStrong.fontFamily, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
        )
    }
}

/**
 * Who the page belongs to and what is on it: the collaborators' faces or the owner, then the meta
 * line (artist, songs, length). Hung on the foot of the artwork on the page this app had; under the
 * title on the Apple page, where the owner is set in white rather than the accent.
 */
@Composable
private fun HeaderOwnerAndMeta(
    navController: NavController,
    p: ContextPageModel,
    members: List<app.myspoti.api.PlaylistMember>,
    onMembers: () -> Unit,
    apple: Boolean = false,
    editorial: Boolean = false,
    metaOverride: String? = null,
) {
    val artwork = LocalEditorialArtwork.current
    val ink = artwork?.ink ?: Immersive.Text
    // One line of the owner: the accent on the page this app had, a softer white on the Apple page.
    val ownerStyle = if (editorial) Immersive.Subhead.copy(fontFamily = SpotlessBodyFont, fontWeight = FontWeight.SemiBold, color = ink)
        else if (apple) Immersive.Subhead.copy(fontSize = 15.sp, lineHeight = 20.sp, color = Immersive.Text.copy(alpha = 0.7f))
        else Immersive.Headline.copy(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal, color = Immersive.AccentInk)
    val metaStyle = if (editorial) Immersive.Caption.copy(fontFamily = SpotlessBodyFont, color = artwork?.secondary ?: ink.copy(alpha = .78f))
        else if (apple) Immersive.Caption.copy(fontSize = 12.sp, color = if (Immersive.light) Immersive.Text.copy(alpha = 0.70f) else Immersive.TextTertiary)
        else Immersive.Caption.copy(fontWeight = FontWeight.Medium)
    if (members.size > 1) {
        // Collaborative: everyone who adds to it, their faces overlapping; a tap lists them.
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.immersiveClickable(onClick = onMembers)) {
            Box(Modifier.width((24 + 16 * (members.size.coerceAtMost(4) - 1)).dp).height(24.dp)) {
                members.take(4).forEachIndexed { n, m ->
                    // The ring between two faces is the page's own ground; on the Apple page that is
                    // a wash, so a dark translucent one keeps them apart without a black edge.
                    val ring = if (apple) Color.Black.copy(alpha = 0.35f) else Immersive.Page
                    Box(Modifier.padding(start = (16 * n).dp).size(24.dp).clip(CircleShape).background(ring).padding(1.dp)) {
                        com.music.spotui.ui.components.ProfileAvatar(m.imageUrl, m.name, 22.dp)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (members.size <= 2) members.joinToString(", ") { it.name }
                else stringResource(R.string.playlist_members_more, members.first().name, members.size - 1),
                style = ownerStyle.copy(fontSize = if (apple) 15.sp else 17.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    } else if (p.ownerName.isNotBlank()) {
        Spacer(Modifier.height(if (editorial && p.type == "liked") 5.dp else 8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.immersiveClickable(onClick = {
                if (p.ownerUri.startsWith("spotify:artist:")) {
                    navController.navigate(artistRoute(p.ownerName.substringBefore(",").trim(), p.ownerUri.substringAfterLast(":")))
                } else if (p.ownerUri.startsWith("spotify:user:")) {
                    navController.navigate(profileRoute(p.ownerUri.substringAfterLast(":"), p.ownerName))
                }
            }),
        ) {
            if (p.ownerAvatar.isNotBlank()) {
                ImmersiveCover(p.ownerAvatar, Modifier.size(24.dp), CircleShape, border = false)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = p.ownerName,
                style = ownerStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
    val meta = metaOverride ?: p.metaLine
    if (meta.isNotBlank() || p.explicit) {
        Spacer(Modifier.height(if (apple) 3.dp else 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (p.explicit && p.type == "album") {
                ImmersiveExplicitBadge(artwork?.secondary ?: Immersive.TextSecondary)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = meta,
                style = metaStyle,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The active Liked Songs sleeve with a white heart. */
@Composable
internal fun LikedSleeve(modifier: Modifier, shape: Shape = SleeveShape) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(shape)
            .background(com.music.spotui.ui.immersive.ImmersiveIdentity.LikedSleeve),
    ) {
        Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color.White, modifier = Modifier.fillMaxSize(0.4f))
    }
}

/**
 * The download button of an album / playlist: an arrow, a progress ring while songs download, then
 * a bin once all of them are on the phone (tap = remove the downloads). The Classic button's
 * states in a round 44 dp button.
 */
@Composable
private fun DownloadCircle(downloaded: Int, total: Int, busy: Boolean, kept: Boolean, size: Dp = 44.dp, onClick: () -> Unit) {
    val all = kept && !busy
    Box(
        modifier = Modifier
            .immersiveClickable(onClick = onClick)
            .size(size)
            .clip(CircleShape)
            .background(Immersive.Raised),
        contentAlignment = Alignment.Center,
    ) {
        when {
            all -> Icon(
                Icons.Rounded.DeleteOutline, stringResource(R.string.context_menu_undownload),
                tint = Immersive.Accent, modifier = Modifier.size(22.dp),
            )
            busy -> if (total > 0) CircularProgressIndicator(
                progress = { downloaded.toFloat() / total },
                color = Immersive.Accent, trackColor = Immersive.Separator,
                strokeWidth = 2.dp, modifier = Modifier.size(22.dp),
            ) else CircularProgressIndicator(color = Immersive.Accent, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            else -> Icon(
                Icons.Rounded.Download, stringResource(R.string.context_menu_download),
                tint = Immersive.Text, modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** The sort menu: picking the sort already chosen flips its direction (the arrow shows it). */
@Composable
private fun SortMenu(
    open: Boolean,
    sort: TrackOrder,
    onDismiss: () -> Unit,
    onSort: (TrackOrder) -> Unit,
) {
    ImmersiveDropdownMenu(expanded = open, onDismiss = onDismiss) {
        Text(
            stringResource(R.string.filter_and_sort_sort_section_title),
            style = Immersive.Caption,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        TrackSort.entries.forEach { option ->
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(option.label),
                        style = Immersive.Body.copy(color = if (option == sort.sort) Immersive.AccentInk else Immersive.Text),
                    )
                },
                trailingIcon = if (option == sort.sort) {
                    {
                        Icon(
                            if (sort.reversed) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                            contentDescription = null, tint = Immersive.Accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else null,
                onClick = {
                    onDismiss()
                    onSort(if (option == sort.sort) sort.copy(reversed = !sort.reversed) else TrackOrder(option))
                },
            )
        }
    }
}

/** The parent page, not the recommended album or the app theme, owns this background.
 * Measure the final composited secondary ink. Solid surfaces use full-contrast labels. */
@Composable
internal fun rememberCollectionItemInk(page: EditorialArtworkColor): ImmersiveItemInk {
    val accent = Immersive.AccentInk
    val solid = com.music.spotui.data.preferences.SolidSurfacesPref.on
    return remember(page, accent, solid) {
        ImmersiveItemInk(
            primary = page.ink,
            secondary = if (solid) page.ink else page.readable(page.secondary.compositeOver(page.ground)),
            accent = page.readable(accent, minimum = if (solid) 7f else 4.5f),
        )
    }
}

/** "More like this" under an album: the catalogue's similar albums, from its first song. */
@Composable
private fun SimilarAlbums(navController: NavController, firstTrackId: String, albumUri: String, itemInk: ImmersiveItemInk?) {
    val albums by produceState(emptyList<app.myspoti.api.Album>(), firstTrackId) {
        if (firstTrackId.isBlank()) return@produceState
        value = runCatching { MyspotiRuntime.api.catalog.similarAlbums("spotify:track:$firstTrackId", 12) }
            .getOrDefault(emptyList()).filter { it.uri != albumUri }
    }
    SimilarAlbumsShelf(albums, itemInk) { album, artists ->
        navController.navigate(albumRoute(album.name, artists, album.uri.substringAfterLast(':')))
    }
}

@Composable
internal fun SimilarAlbumsShelf(
    albums: List<app.myspoti.api.Album>,
    itemInk: ImmersiveItemInk?,
    onOpen: (app.myspoti.api.Album, String) -> Unit,
) {
    if (albums.isEmpty()) return
    // The album whose card ⋯ was tapped, and its menu (the album page's own sheet).
    var menuCollection by remember { mutableStateOf<com.music.spotui.ui.components.CollectionMenu?>(null) }
    menuCollection?.let { card -> com.music.spotui.ui.components.CollectionOptionsSheet(card) { menuCollection = null } }
    ImmersiveShelf(title = stringResource(R.string.more_like_this), modifier = Modifier.padding(top = 24.dp), itemInk = itemInk) {
        items(albums.size, key = { albums[it].uri }) { i ->
            val a = albums[i]
            val artists = a.artists.joinToString(", ") { it.name }
            ImmersiveShelfCard(
                title = a.name,
                subtitle = artists,
                imageUrl = a.images.maxByOrNull { it.width ?: 0 }?.url,
                itemInk = itemInk,
                onClick = { onOpen(a, artists) },
                badge = {
                    com.music.spotui.ui.components.CollectionMoreButton(a.name, onClick = {
                        menuCollection = com.music.spotui.ui.components.collectionMenu(a.uri, a.name, a.images.maxByOrNull { it.width ?: 0 }?.url.orEmpty())
                    }, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
                },
            )
        }
    }
}

private const val RECS_COUNT_SHOWN = 10

/** The suggestions under an own playlist: tap to listen, "+" to add, "Refresh" for others. */
internal fun androidx.compose.foundation.lazy.LazyListScope.immersiveRecommended(
    vm: ContextViewModel, p: ContextPageModel, context: android.content.Context, playerVm: com.music.spotui.ui.viewmodel.PlayerViewModel,
    itemInk: ImmersiveItemInk?,
) {
    item(key = "recs-title") {
        LaunchedEffect(p.uri) { vm.loadRecs(p) }
        // Nothing to suggest: no heading over an empty space.
        if (vm.recs.value?.isEmpty() == true) return@item
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = Immersive.Gutter, end = 8.dp, top = 28.dp, bottom = 4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.recommended_songs), style = Immersive.Headline, color = itemInk?.primary ?: Immersive.Headline.color)
                Text(
                    stringResource(if (p.tracks.isEmpty()) R.string.recommended_songs_from_name else R.string.recommended_songs_from_songs),
                    style = Immersive.Caption.copy(color = itemInk?.secondary ?: Immersive.TextSecondary),
                )
            }
            androidx.compose.material3.TextButton(onClick = { vm.loadRecs(p, refresh = true) }) {
                Text(stringResource(R.string.recommended_songs_refresh), color = itemInk?.accent ?: Immersive.AccentInk, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    val recs = vm.recs.value
    if (recs == null) item(key = "recs-loading") {
        Column(Modifier.padding(horizontal = Immersive.Gutter)) {
            repeat(3) { ImmersiveShimmerBox(Modifier.fillMaxWidth().height(52.dp).padding(vertical = 4.dp), RoundedCornerShape(8.dp)) }
        }
    }
    else items(recs.take(RECS_COUNT_SHOWN), key = { "rec-" + it.spotifyTrackId }) { song ->
        // As in the list above: the player is followed for this suggestion alone.
        val current by remember(song.spotifyTrackId) { derivedStateOf { song.id == playerVm.currentSongId.value } }
        val playing by remember(song.spotifyTrackId) { derivedStateOf { current && playerVm.currentSongPlayingState.value } }
        ImmersiveSongRow(
            song = song,
            itemInk = itemInk,
            playing = playing,
            current = current,
            onClick = { SongPlayer.playSong(song.url, context, songs = listOf(song)) },
            onMore = null,
            modifier = immersiveItemPlacement(),
            trailing = {
                Icon(
                    androidx.compose.material.icons.Icons.Outlined.AddCircleOutline,
                    contentDescription = stringResource(R.string.recommended_songs_add),
                    tint = itemInk?.primary ?: Immersive.Text,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .immersiveClickable(onClick = {
                            vm.takeRec(p, song)
                            com.music.spotui.data.api.SpotifySync.addTrackToPlaylist(context, p.uri.substringAfterLast(':'), song.spotifyTrackId) { ok ->
                                if (ok) vm.reload()
                                else com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.playlist_change_refused))
                            }
                        })
                        .padding(8.dp),
                )
            },
        )
    }
}

/** A collaborative-playlist invitation for this page: "Join" over the list, as on the Classic page. */
@Composable
private fun InviteJoinBar(vm: ContextViewModel, p: ContextPageModel, modifier: Modifier) {
    val context = LocalContext.current
    val invite by com.music.spotui.data.api.InviteLinks.pending.collectAsState()
    var joining by remember { mutableStateOf(false) }
    val offered = invite?.takeIf { p.type == "playlist" && it.uri == p.uri && !vm.editableContext.value } ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            // Floats over the list: glass, not an opaque card.
            .immersiveGlassSurface(RoundedCornerShape(16.dp))
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Text(stringResource(R.string.playlist_invite_banner), style = Immersive.Body, modifier = Modifier.weight(1f).padding(end = 12.dp))
        androidx.compose.material3.Button(
            enabled = !joining,
            // As tall as its touch target, so the rim runs along the button's own edge.
            modifier = Modifier.heightIn(min = 48.dp).glassRim(CircleShape),
            shape = CircleShape,
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Immersive.Accent, contentColor = Immersive.OnAccentLabel),
            onClick = {
                joining = true
                com.music.spotui.data.api.InviteLinks.join(context, offered, p) { ok ->
                    joining = false
                    if (ok) {
                        vm.editableContext.value = true
                        vm.contextSaved.value = true
                        SongPlayer.library[p.uri] = true
                        vm.reload()
                        com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.playlist_invite_joined))
                    }
                }
            },
        ) { Text(stringResource(R.string.playlist_invite_join), fontWeight = FontWeight.Bold) }
    }
}
