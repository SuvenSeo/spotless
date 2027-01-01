/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * app/src/main/java/com/music/bitchord/ui/screens/DetailScreen.kt (ArtistShelfGridPage, the
 * page's section headings) at edc1e6f. Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.ui.immersive.shell.immersiveGlassPlate
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.AlbumsModel
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveListRow
import com.music.spotui.ui.immersive.components.ImmersiveSongRowSkeleton
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveLargeTitle
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.viewmodel.ArtistViewModel

/**
 * All of an artist's releases, in the Immersive look: filter chips (albums, singles and EPs,
 * featured on) over the latest release and then the releases grouped by kind, newest first.
 * Same data as the Classic releases page.
 */
@Composable
fun ImmersiveArtistReleasesScreen(navController: NavController, artistName: String, artistId: String) {
    val artistViewModel: ArtistViewModel = viewModel()
    val overview by artistViewModel.overview.collectAsState()

    LaunchedEffect(artistName, artistId) { artistViewModel.loadArtistOverview(artistName, artistId) }

    val data = (overview as? Response.Success)?.data
    val releases = data?.popularReleases ?: emptyList()
    val featuredOn = data?.appearsOn ?: emptyList()
    // Releases grouped by kind, split once per page load rather than at every recomposition of the
    // page (the artist page splits the same list the same way). The catalogue names the kinds in
    // capitals ("ALBUM", "SINGLE"…): compared without case.
    val (albums, singles, untyped) = remember(releases) {
        Triple(
            releases.filter { it.type.lowercase() == "album" || it.type.lowercase() == "compilation" },
            releases.filter { it.type.lowercase() == "single" || it.type.lowercase() == "ep" },
            releases.filter { it.type.lowercase() !in setOf("album", "compilation", "single", "ep") },
        )
    }
    val latest = remember(releases) { releases.maxByOrNull { it.time } }
    var filter by rememberSaveable { mutableStateOf("") } // "" | "albums" | "singles" | "featured"
    val listState = rememberLazyListState()
    val releasesTitle = stringResource(R.string.releases_title)

    fun openAlbum(album: AlbumsModel) {
        navController.navigate(albumRoute(album.name, album.artists.ifBlank { artistName }, album.spotifyId))
    }

    Box(Modifier.fillMaxSize().background(Immersive.Page)) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
        ) {
            immersiveLargeTitle(title = releasesTitle, subtitle = data?.name?.ifBlank { artistName } ?: artistName)
            item(key = "chips") {
                Row(
                    modifier = Modifier.padding(horizontal = Immersive.Gutter).padding(top = 4.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReleaseFilterChip(stringResource(R.string.artist_releases_albums), filter == "albums") {
                        filter = if (filter == "albums") "" else "albums"
                    }
                    ReleaseFilterChip(stringResource(R.string.artist_releases_singles), filter == "singles") {
                        filter = if (filter == "singles") "" else "singles"
                    }
                    if (featuredOn.isNotEmpty()) {
                        ReleaseFilterChip(stringResource(R.string.immersive_detail_featured_on), filter == "featured") {
                            filter = if (filter == "featured") "" else "featured"
                        }
                    }
                }
            }
            if (overview is Response.Error) item(key = "error") {
                ImmersiveMessageState(
                    message = stringResource(R.string.page_load_failed),
                    actionLabel = stringResource(R.string.retry_button),
                    onAction = { artistViewModel.loadArtistOverview(artistName, artistId) },
                )
            }
            if (overview is Response.Loading) {
                items(6, key = { "skeleton:release:$it" }) { index -> ImmersiveSongRowSkeleton(index) }
            }
            when (filter) {
                "albums" -> releaseRows("albums", albums, ::openAlbum)
                "singles" -> releaseRows("singles", singles, ::openAlbum)
                "featured" -> releaseRows("featured", featuredOn, ::openAlbum)
                else -> {
                    latest?.let {
                        item(key = "latest-header") { SectionHeader(stringResource(R.string.latest_release_title)) }
                        releaseRows("latest", listOf(it), ::openAlbum)
                    }
                    if (albums.isNotEmpty()) {
                        item(key = "albums-header") { SectionHeader(stringResource(R.string.artist_releases_albums)) }
                        releaseRows("albums", albums, ::openAlbum)
                    }
                    if (singles.isNotEmpty()) {
                        item(key = "singles-header") { SectionHeader(stringResource(R.string.artist_releases_singles)) }
                        releaseRows("singles", singles, ::openAlbum)
                    }
                    if (untyped.isNotEmpty()) {
                        if (albums.isEmpty() && singles.isEmpty()) {
                            item(key = "untyped-header") { SectionHeader(stringResource(R.string.popular_releases_section_title)) }
                        }
                        releaseRows("other", untyped, ::openAlbum)
                    }
                }
            }
        }
        ImmersiveTopBar(
            title = releasesTitle,
            listState = listState,
            onBack = { navController.navigateUp() },
        )
    }
}

/** A release's row key within one [section]: the latest release is also in the list of its own kind. */
internal fun releaseRowKey(section: String, album: AlbumsModel): String =
    "release:$section:" + album.spotifyId.ifBlank { album.name }

/** One [ImmersiveListRow] per release; [section] keeps a release listed in two sections apart. */
private fun androidx.compose.foundation.lazy.LazyListScope.releaseRows(
    section: String,
    releases: List<AlbumsModel>,
    onOpen: (AlbumsModel) -> Unit,
) {
    items(releases.distinctBy { releaseRowKey(section, it) }, key = { releaseRowKey(section, it) }, contentType = { "release" }) { album ->
        ReleaseRow(album) { onOpen(album) }
    }
}

@Composable
private fun ReleaseRow(album: AlbumsModel, onClick: () -> Unit) {
    ImmersiveListRow(
        title = album.name,
        subtitle = releaseDetail(album).ifBlank { album.artists },
        imageUrl = album.coverUri,
        round = false,
        onClick = onClick,
    )
}

/** A filter pill: the accent when it is on, a clear glass plate when it is not. */
@Composable
private fun ReleaseFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .immersiveClickable(onClick = onClick)
            .then(
                if (selected) Modifier.glassRim(CircleShape).clip(CircleShape).background(Immersive.Accent)
                else Modifier.immersiveGlassPlate(CircleShape),
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = Immersive.Subhead.copy(
                color = if (selected) Immersive.OnAccentLabel else Immersive.Text,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}
