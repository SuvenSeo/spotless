package com.music.spotui.ui.immersive.motion

import android.view.View
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.music.spotui.ui.navigation.LocalPageSettled
import com.music.spotui.ui.navigation.Routes
import java.util.UUID

internal data class AlbumArtworkPage(
    val visibility: AnimatedContentScope,
    val entry: String,
    val route: String?,
)

internal val LocalAlbumArtworkPage = staticCompositionLocalOf<AlbumArtworkPage?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
internal class AlbumArtworkCoordinator(
    val transition: SharedTransitionScope,
    val enabled: State<Boolean>,
    /** The window the pages are in: a cover drawn in a sheet or a dialog is in another and never travels. */
    val view: View,
    private val nav: NavController?,
) {
    private val visits = mutableStateMapOf<String, AlbumArtworkVisit>()
    private val order = ArrayDeque<String>()

    /** The cover that moves next, there or back: the one pair the corner morph is drawn for. */
    private val travelling = mutableStateOf<AlbumArtworkKey?>(null)
    /** The corners the page draws it with, for the way back. */
    var pageCorners = CoverCorners(0.dp)

    val canFollow: Boolean get() = nav != null

    fun currentEntry(): NavBackStackEntry? = nav?.currentBackStackEntry

    fun visitTo(entry: String): AlbumArtworkVisit? = visits[entry]

    fun travels(key: AlbumArtworkKey): Boolean = travelling.value == key

    /** Kept per opened page, so a cover still returns to its card from several pages deep. */
    fun arrive(visit: AlbumArtworkVisit) {
        visits[visit.albumEntry] = visit
        order.addLast(visit.albumEntry)
        while (order.size > MAX_VISITS) visits.remove(order.removeFirst())
        travelling.value = visit.key
    }

    /** The page [visit] opened has come to rest on screen: its cover is the one a Back would move. */
    fun resume(visit: AlbumArtworkVisit) {
        travelling.value = visit.key
    }

    private companion object { const val MAX_VISITS = 32 }
}

/** A cover's corners: a radius, or a full circle. */
internal data class CoverCorners(val radius: Dp, val circle: Boolean = false) {
    fun px(size: Size, density: Density): Float {
        val most = size.minDimension / 2f
        return if (circle) most else with(density) { radius.toPx() }.coerceAtMost(most)
    }

    companion object {
        val Circle = CoverCorners(0.dp, circle = true)
    }
}

/** Part of the way from one pair of corners to another. */
private data class CoverMorph(val from: CoverCorners, val to: CoverCorners, val fraction: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val start = from.px(size, density)
        val radius = start + (to.px(size, density) - start) * fraction
        return Outline.Rounded(RoundRect(size.toRect(), CornerRadius(radius)))
    }
}

internal val LocalFluidNavigation = compositionLocalOf { false }

@OptIn(ExperimentalSharedTransitionApi::class)
private val fluidArtworkBounds = BoundsTransform { _, _ ->
    tween(FluidPage.DURATION_MS, easing = ImmersiveMotion.Pages.fluidCurve)
}

private val LocalAlbumArtworkCoordinator = staticCompositionLocalOf<AlbumArtworkCoordinator?> { null }

/** Always keep the host in place, even when disabled, so changing this setting cannot reset navigation. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun ImmersiveAlbumCoverHost(
    enabled: Boolean,
    fluid: Boolean = false,
    /** Lets any card hand its cover on; without it only the album cards that name their album do. */
    nav: NavController? = null,
    content: @Composable () -> Unit,
) {
    val latestEnabled = rememberUpdatedState(enabled)
    val view = LocalView.current
    SharedTransitionLayout {
        val sharedScope = this
        val coordinator = remember(sharedScope, view, nav) { AlbumArtworkCoordinator(sharedScope, latestEnabled, view, nav) }
        CompositionLocalProvider(
            LocalAlbumArtworkCoordinator provides coordinator,
            LocalFluidNavigation provides (enabled && fluid),
        ) { content() }
    }
}

internal class ImmersiveHomeAlbumCover(
    private val coordinator: AlbumArtworkCoordinator,
    private val page: AlbumArtworkPage,
    private val key: AlbumArtworkKey,
    private val coverUrl: String,
    private val corners: CoverCorners = HomeCardCorners,
) {
    @Composable
    fun artworkModifier(): Modifier = artworkElement(coordinator, page, key, corners, coordinator.pageCorners)

    /** Runs [go], which opens what this card shows; if it opened a page, the cover travels there. */
    fun open(go: () -> Unit) = coordinator.carry(page, key, coverUrl, corners, go)

    /** Only an explicit album card tap can arm continuity, not another link to the same album. */
    fun navigate(navController: NavController, route: String) {
        val from = navController.currentBackStackEntry
        val sourceValid = coordinator.enabled.value && from?.id == page.entry
        navController.navigate(route)
        val to = navController.currentBackStackEntry ?: return
        if (sourceValid && to.id != page.entry &&
            to.destination.route?.substringBefore('/') == Routes.Album.route &&
            albumArtworkUri(to.arguments?.getString("albumId")) == key.albumUri
        ) {
            coordinator.arrive(AlbumArtworkVisit(key, coverUrl, to.id, corners))
        }
    }
}

@Composable
internal fun rememberImmersiveHomeAlbumCover(
    albumId: String?, coverUrl: String?, corners: CoverCorners = HomeCardCorners,
): ImmersiveHomeAlbumCover? {
    val coordinator = LocalAlbumArtworkCoordinator.current ?: return null
    if (!coordinator.enabled.value || coverUrl.isNullOrBlank()) return null
    val page = LocalAlbumArtworkPage.current?.takeIf { it.route == Routes.Home.route } ?: return null
    val uri = albumArtworkUri(albumId) ?: return null
    val token = rememberSaveable(uri) { UUID.randomUUID().toString() }
    return remember(coordinator, page, uri, token, coverUrl, corners) {
        ImmersiveHomeAlbumCover(coordinator, page, AlbumArtworkKey(uri, page.entry, token), coverUrl, corners)
    }
}

/** The corners of Home's cards, near enough for all of them. */
private val HomeCardCorners = CoverCorners(10.dp)

/** The same for a Home card that is not an album (a playlist, an artist, a show): opened with [ImmersiveHomeAlbumCover.open]. */
@Composable
internal fun rememberImmersiveHomeCover(coverUrl: String?, corners: CoverCorners = HomeCardCorners): ImmersiveHomeAlbumCover? {
    val coordinator = LocalAlbumArtworkCoordinator.current?.takeIf { it.canFollow } ?: return null
    if (!coordinator.enabled.value || coverUrl.isNullOrBlank()) return null
    val page = LocalAlbumArtworkPage.current?.takeIf { it.route == Routes.Home.route } ?: return null
    val token = rememberSaveable(coverUrl) { UUID.randomUUID().toString() }
    return remember(coordinator, page, token, coverUrl, corners) {
        ImmersiveHomeAlbumCover(coordinator, page, AlbumArtworkKey("", page.entry, token), coverUrl, corners)
    }
}

/** Pages that draw the cover they were opened from. */
private val CoverPages = setOf(
    Routes.Album.route, Routes.Playlist.route, Routes.Artist.route, Routes.Show.route, Routes.Profile.route,
)

/**
 * Runs [go] and, only if that itself opened one of [CoverPages] from this very page, sends the cover
 * along. A tap that plays, opens a sheet or answers later never arms a later, unrelated visit.
 */
private fun AlbumArtworkCoordinator.carry(
    page: AlbumArtworkPage, key: AlbumArtworkKey, coverUrl: String, corners: CoverCorners, go: () -> Unit,
) {
    val from = currentEntry()?.id
    go()
    val to = currentEntry() ?: return
    if (enabled.value && from == page.entry && to.id != from &&
        to.destination.route?.substringBefore('/') in CoverPages
    ) arrive(AlbumArtworkVisit(key, coverUrl, to.id, corners))
}

/** A card's or a row's cover on any page, ready to travel into the page the card opens and back. */
@Stable
internal class TravellingCover(
    private val coordinator: AlbumArtworkCoordinator,
    private val page: AlbumArtworkPage,
    private val key: AlbumArtworkKey,
    private val coverUrl: String,
    private val corners: CoverCorners,
) {
    /** Goes on the picture itself, outside its clip. */
    @Composable
    fun artworkModifier(): Modifier = artworkElement(coordinator, page, key, corners, coordinator.pageCorners)

    /** [onClick] with the cover sent along if it opens a page. */
    fun opening(onClick: () -> Unit): () -> Unit = { coordinator.carry(page, key, coverUrl, corners, onClick) }
}

/**
 * The travelling cover of a card showing [coverUrl], or null where covers do not travel: motion
 * reduced, no picture, outside a page, or in a sheet over one.
 */
@Composable
internal fun rememberTravellingCover(coverUrl: String?, corners: CoverCorners): TravellingCover? {
    val coordinator = LocalAlbumArtworkCoordinator.current?.takeIf { it.canFollow } ?: return null
    if (!coordinator.enabled.value || coverUrl.isNullOrBlank() || coordinator.view !== LocalView.current) return null
    val page = LocalAlbumArtworkPage.current ?: return null
    // One token per card: two visible cards of the same album never match one another.
    val token = rememberSaveable(coverUrl) { UUID.randomUUID().toString() }
    return remember(coordinator, page, token, coverUrl, corners) {
        TravellingCover(coordinator, page, AlbumArtworkKey("", page.entry, token), coverUrl, corners)
    }
}

internal class ImmersiveAlbumDestinationCover(
    private val visit: AlbumArtworkVisit,
    private val coordinator: AlbumArtworkCoordinator,
    private val page: AlbumArtworkPage,
) {
    val coverUrl: String get() = visit.coverUrl

    @Composable
    fun artworkModifier(corners: CoverCorners = CoverCorners(0.dp)): Modifier {
        SideEffect { coordinator.pageCorners = corners }
        return artworkElement(coordinator, page, visit.key, corners, visit.corners)
    }

    internal fun resume() = coordinator.resume(visit)
}

@Composable
internal fun rememberImmersiveAlbumDestinationCover(albumId: String): ImmersiveAlbumDestinationCover? {
    val coordinator = LocalAlbumArtworkCoordinator.current ?: return null
    if (!coordinator.enabled.value) return null
    val page = LocalAlbumArtworkPage.current ?: return null
    val visit = coordinator.visitTo(page.entry)?.takeIf { it.matches(albumArtworkUri(albumId), page.entry) } ?: return null
    return remember(visit, coordinator, page) { ImmersiveAlbumDestinationCover(visit, coordinator, page) }
}

/** The cover this page was opened from, whatever kind of page it is; null when it was not opened by a card. */
@Composable
internal fun rememberImmersiveDestinationCover(): ImmersiveAlbumDestinationCover? {
    val coordinator = LocalAlbumArtworkCoordinator.current ?: return null
    if (!coordinator.enabled.value) return null
    val page = LocalAlbumArtworkPage.current ?: return null
    val visit = coordinator.visitTo(page.entry) ?: return null
    val cover = remember(visit, coordinator, page) { ImmersiveAlbumDestinationCover(visit, coordinator, page) }
    // Back from a page opened further on, and at rest: this page's own cover is the next to move.
    val settled by LocalPageSettled.current
    LaunchedEffect(cover, settled) { if (settled) cover.resume() }
    return cover
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun artworkElement(
    coordinator: AlbumArtworkCoordinator,
    page: AlbumArtworkPage,
    key: AlbumArtworkKey,
    own: CoverCorners,
    other: CoverCorners,
): Modifier {
    val moving = with(coordinator.transition) {
        // Keep the original per-card token, even when the same album appears twice in a shelf.
        val state = rememberSharedContentState(key)
        if (LocalFluidNavigation.current) {
            Modifier.sharedElement(state, page.visibility, boundsTransform = fluidArtworkBounds)
        } else {
            Modifier.sharedElement(state, page.visibility)
        }
    }
    // Only the pair that travels draws a morph: every other card on the page stays as cheap as it was.
    val travels by remember(coordinator, key) { derivedStateOf { coordinator.travels(key) } }
    if (!travels || own == other) return moving
    // Read off the page's own transition, so the corners follow a Back gesture under the finger.
    val settled = page.visibility.transition.animateFloat(
        transitionSpec = { tween(FluidPage.DURATION_MS, easing = ImmersiveMotion.Pages.fluidCurve) },
        label = "coverCorners",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    return moving.graphicsLayer {
        val at = settled.value
        // At rest the cover's own clip is enough.
        clip = at < 1f
        shape = CoverMorph(from = other, to = own, fraction = at)
    }
}
