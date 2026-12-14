package com.music.spotui.ui.immersive.motion

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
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
) {
    val visit = mutableStateOf<AlbumArtworkVisit?>(null)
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
    content: @Composable () -> Unit,
) {
    val latestEnabled = rememberUpdatedState(enabled)
    SharedTransitionLayout {
        val sharedScope = this
        val coordinator = remember(sharedScope) { AlbumArtworkCoordinator(sharedScope, latestEnabled) }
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
) {
    @Composable
    fun artworkModifier(): Modifier = artworkElement(coordinator, page, key)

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
            coordinator.visit.value = AlbumArtworkVisit(key, coverUrl, to.id)
        }
    }
}

@Composable
internal fun rememberImmersiveHomeAlbumCover(albumId: String?, coverUrl: String?): ImmersiveHomeAlbumCover? {
    val coordinator = LocalAlbumArtworkCoordinator.current ?: return null
    if (!coordinator.enabled.value || coverUrl.isNullOrBlank()) return null
    val page = LocalAlbumArtworkPage.current?.takeIf { it.route == Routes.Home.route } ?: return null
    val uri = albumArtworkUri(albumId) ?: return null
    val token = rememberSaveable(uri) { UUID.randomUUID().toString() }
    return remember(coordinator, page, uri, token, coverUrl) {
        ImmersiveHomeAlbumCover(coordinator, page, AlbumArtworkKey(uri, page.entry, token), coverUrl)
    }
}

internal class ImmersiveAlbumDestinationCover(
    private val visit: AlbumArtworkVisit,
    private val coordinator: AlbumArtworkCoordinator,
    private val page: AlbumArtworkPage,
) {
    val coverUrl: String get() = visit.coverUrl

    @Composable
    fun artworkModifier(): Modifier = artworkElement(coordinator, page, visit.key)
}

@Composable
internal fun rememberImmersiveAlbumDestinationCover(albumId: String): ImmersiveAlbumDestinationCover? {
    val coordinator = LocalAlbumArtworkCoordinator.current ?: return null
    if (!coordinator.enabled.value) return null
    val page = LocalAlbumArtworkPage.current ?: return null
    val visit = coordinator.visit.value?.takeIf { it.matches(albumArtworkUri(albumId), page.entry) } ?: return null
    return remember(visit, coordinator, page) { ImmersiveAlbumDestinationCover(visit, coordinator, page) }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun artworkElement(
    coordinator: AlbumArtworkCoordinator,
    page: AlbumArtworkPage,
    key: AlbumArtworkKey,
): Modifier = with(coordinator.transition) {
    // Keep the original per-card token, even when the same album appears twice in a shelf.
    val state = rememberSharedContentState(key)
    if (LocalFluidNavigation.current) {
        Modifier.sharedElement(state, page.visibility, boundsTransform = fluidArtworkBounds)
    } else {
        Modifier.sharedElement(state, page.visibility)
    }
}
