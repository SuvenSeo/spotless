package com.music.spotui.ui.immersive.screens

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.DataSaver
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.preferences.RecentItem
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.dimmedArt
import com.music.spotui.ui.immersive.components.rememberAway
import com.music.spotui.ui.immersive.components.saidAway
import com.music.spotui.ui.immersive.motion.CoverCorners

internal const val FRONT_ROW_HERO_KEY = "home:front-row-continue"
internal const val FRONT_ROW_RECENTS_KEY = "home:front-row-recents"

@Immutable
internal data class FrontRowSession(
    val uri: String, val title: String, val artist: String, val cover: String, val playing: Boolean,
    val pending: Boolean = false,
)

/**
 * Only offer the exact session already held by playback. An optimistic UI row whose identity
 * has not landed, a stale title, an ad, or an offline stream is not a new play request.
 */
internal fun frontRowSession(
    uri: String, songId: Int, title: String, artist: String, cover: String, playing: Boolean,
    transferring: Boolean, ad: Boolean, dataSaver: Boolean, playableLocal: Boolean,
): FrontRowSession? {
    if (uri.substringAfterLast(':').isBlank() || title.isBlank() || transferring || ad || dataSaver && !playableLocal) return null
    val identity = when {
        uri.startsWith("spotify:track:") -> "track:" + uri.removePrefix("spotify:track:")
        uri.startsWith("spotify:episode:") || uri.startsWith("local:") -> "uri:$uri"
        else -> return null
    }
    val engineId = identity.hashCode() and 0x7fffffff
    val localId = if (uri.startsWith("local:")) uri.hashCode() and 0x7fffffff else null
    if (songId != engineId && songId != localId) return null
    return FrontRowSession(uri, title, artist, cover, playing)
}

/** Retain layout through buffering only for a previously confirmed, still identical URI.
 * New destinations, ad breaks, blocked streams and identity mismatches all clear it. */
internal fun displayedFrontSession(confirmed: FrontRowSession?, candidate: FrontRowSession?): FrontRowSession? =
    if (candidate?.pending != true) candidate else confirmed?.takeIf { it.uri == candidate.uri }
        ?.copy(playing = false, pending = true)

internal fun currentFrontRowSession(includePending: Boolean = false): FrontRowSession? {
    val state = Graph.currentSongState
    val uri = SongPlayer.nowPlaying.value.uri
    val scheme = if (LocalPlayer.active.value) LocalPlayer.current()?.uri?.scheme else null
    val busy = SongPlayer.routing || SongPlayer.isBuffering
    val current = frontRowSession(uri, state.songId.value, state.title.value, state.singer.value, state.coverUri.value,
        state.playingState.value, busy && !includePending, SongPlayer.adPlaying, DataSaver.active,
        scheme == "file" || scheme == "content")
    return if (busy) current?.copy(playing = false, pending = true) else current
}

internal enum class FrontRowAction { Resume, OpenPlayer, None }

internal fun frontRowAction(displayedUri: String, current: FrontRowSession?): FrontRowAction = when {
    current == null || current.pending || current.uri != displayedUri -> FrontRowAction.None
    current.playing -> FrontRowAction.OpenPlayer
    else -> FrontRowAction.Resume
}

internal fun frontRowForFacet(enabled: Boolean, facet: String): Boolean = enabled && facet.isBlank()

/** Recent Search destinations already on this phone. No history detail or network call is needed. */
internal fun frontRowRecentItems(recent: List<RecentItem>, podcasts: Boolean): List<HomeItem> = recent.asSequence()
    .filter { it.key.isNotBlank() && it.name.isNotBlank() }
    .mapNotNull { item ->
        when (item.type) {
            // Search may save the display name as a legacy fallback when no ID was known.
            "album" -> if (item.key != item.name) HomeItem.Album(id = item.key, name = item.name,
                imageUrl = item.image, subtitle = item.singer, artists = item.singer) else null
            "artist" -> if (item.key != item.name) HomeItem.Artist(name = item.name, imageUrl = item.image, id = item.key) else null
            "playlist" -> HomeItem.Playlist(id = item.key, name = item.name, imageUrl = item.image, subtitle = item.singer)
            "show" -> if (podcasts) HomeItem.Show(id = item.key, name = item.name, imageUrl = item.image,
                subtitle = item.singer, isEpisode = false) else null
            else -> null // A Recent song would replace, not resume, the current queue.
        }?.let { (item.type to item.key) to it }
    }
    .distinctBy { it.first }
    .take(6)
    .map { it.second }
    .toList()

/** A static artwork crop and one contrast scrim. No timed fade, animated colour, or live backdrop. */
@Composable
internal fun FrontRowContinueCard(session: FrontRowSession, onOpen: () -> Unit, onToggle: () -> Unit) {
    val shape = Immersive.Card
    Box(
        Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(bottom = 16.dp)
            .heightIn(min = 228.dp).clip(shape).background(Immersive.Raised)
            .clickable(enabled = !session.pending, role = Role.Button, onClick = onOpen).testTag("sonnet_front_row_continue"),
    ) {
        ImmersiveCover(session.cover, Modifier.matchParentSize(), shape = shape, border = false)
        Box(
            Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.08f),
                0.40f to Color.Black.copy(alpha = 0.20f),
                0.72f to Color.Black.copy(alpha = 0.78f),
                1f to Color.Black.copy(alpha = 0.94f),
            )),
        )
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.immersive_front_row_continue), style = Immersive.Subhead.copy(
                    color = Color.White.copy(alpha = 0.92f), fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp,
                ))
                Text(session.title, style = Immersive.Headline.copy(color = Color.White, fontSize = 28.sp,
                    lineHeight = 31.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (session.artist.isNotBlank()) {
                    Text(session.artist, style = Immersive.Subhead.copy(color = Color.White.copy(alpha = 0.85f)),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(
                Modifier.size(50.dp).clip(CircleShape).background(Color.White)
                    .clickable(enabled = !session.pending, role = Role.Button, onClick = onToggle).testTag("sonnet_front_row_toggle"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (session.playing) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(if (session.playing) R.string.immersive_front_row_open else R.string.immersive_front_row_resume),
                    tint = Color.Black,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
    }
}

/** Full-bleed album art floats over the same still frost as the Home stage. */
@Composable
internal fun FrontRowGlassContinueCard(
    session: FrontRowSession,
    frost: Bitmap?,
    onArtworkReady: () -> Unit,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
) {
    val shape = RoundedCornerShape(30.dp)
    val footerShape = RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp)
    val transitionColor = Color(0xFF17161D)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter).padding(top = 8.dp, bottom = 20.dp)
            .clip(shape).background(Color(0xFF17161C))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.32f),
                Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.22f))), shape)
            .clickable(enabled = !session.pending, role = Role.Button, onClick = onOpen).testTag("sonnet_front_row_continue"),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.73f).padding(1.dp).clip(
            RoundedCornerShape(topStart = 29.dp, topEnd = 29.dp, bottomStart = 2.dp, bottomEnd = 2.dp))) {
            FrontRowSharpArtwork(session.cover, onArtworkReady, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.40f), 0.36f to Color.Transparent,
                0.67f to Color.Transparent, 0.86f to transitionColor.copy(alpha = 0.38f),
                1f to transitionColor,
            )))
            Text(
                stringResource(R.string.immersive_front_row_continue),
                style = Immersive.Subhead.copy(color = Color.White, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp),
                modifier = Modifier.align(Alignment.TopStart).padding(15.dp)
                    .background(Color(0xC716151A), CircleShape).border(1.dp, Color.White.copy(alpha = 0.30f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
        Box(Modifier.fillMaxWidth().clip(footerShape)) {
            frost?.let { bitmap ->
                androidx.compose.foundation.Image(
                    androidx.compose.runtime.remember(bitmap) { bitmap.asImageBitmap() }, null,
                    Modifier.matchParentSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                )
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to transitionColor, 0.28f to transitionColor.copy(alpha = 0.74f), 1f to Color(0xDC141319),
            )))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 19.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(session.title, style = Immersive.Headline.copy(color = Color.White, fontSize = 28.sp,
                        lineHeight = 32.sp, fontWeight = FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (session.artist.isNotBlank()) {
                        Text(session.artist, style = Immersive.Subhead.copy(color = Color.White.copy(alpha = 0.84f)),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Box(
                    Modifier.size(54.dp).frontRowGlass(CircleShape, selected = true, onArtwork = true)
                        .clickable(enabled = !session.pending, role = Role.Button, onClick = onToggle).testTag("sonnet_front_row_toggle"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (session.playing) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (session.playing) R.string.immersive_front_row_open else R.string.immersive_front_row_resume),
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun FrontRowRecents(navController: NavController, recent: List<HomeItem>, onOpen: (HomeItem) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp).testTag("sonnet_front_row_recents")) {
        SectionHeader(stringResource(R.string.immersive_search_recently_opened))
        LazyRow(
            contentPadding = PaddingValues(horizontal = Immersive.Gutter),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(recent, key = { item ->
                when (item) {
                    is HomeItem.Album -> "album:${item.id}"
                    is HomeItem.Artist -> "artist:${item.id}"
                    is HomeItem.Playlist -> "playlist:${item.id}"
                    is HomeItem.Show -> "show:${item.id}"
                }
            }) { item ->
                val continuity = rememberHomeItemCover(item, CoverCorners(10.dp))
                val away = rememberAway(item)
                Column(
                    Modifier.width(82.dp).saidAway(away).clip(Immersive.CoverMedium)
                        .clickable(role = Role.Button, onClick = {
                            if (continuity != null) openHomeItem(navController, item, continuity) else onOpen(item)
                        }),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ImmersiveCover(item.imageUrl, Modifier.size(82.dp).dimmedArt(away).then(continuity?.artworkModifier() ?: Modifier),
                        shape = if (item is HomeItem.Artist) CircleShape else Immersive.CoverMedium, border = false)
                    Text(item.name, style = Immersive.Subhead, color = Immersive.Text, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
