package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.ImmersiveSearchField
import com.music.spotui.ui.immersive.components.ImmersiveSongRow
import com.music.spotui.ui.immersive.components.LocalPageInk
import com.music.spotui.ui.immersive.components.SectionHeader
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.immersiveSongListSkeleton

/** What the Add songs screen shows for the words typed, or for none. */
internal sealed interface AddSongsList {
    data object Loading : AddSongsList
    data object Failed : AddSongsList
    data class Songs(val songs: List<SongsModel>) : AddSongsList
}

/**
 * "Add songs" in the Immersive look: it stands in the playlist's own colour, a search field over the
 * results (or Spotify's suggestions while nothing is typed), a plus on every song, and at the foot
 * how many were added with the way back.
 */
@Composable
internal fun ImmersiveAddSongs(
    page: ContextPageModel,
    query: String,
    onQuery: (String) -> Unit,
    focus: FocusRequester,
    list: AddSongsList,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    isThere: (SongsModel) -> Boolean,
    added: Int,
    onPlay: (SongsModel) -> Unit,
    onAdd: (SongsModel) -> Unit,
    onClose: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val light = rememberPageLight(page.coverUri)
    val ink = rememberCollectionItemInk(light.palette)
    // The dialog has a window of its own: its status bar icons take the page's ink too.
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window
    val darkIcons = light.palette.darkInk
    if (window != null) SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
    }
    CompositionLocalProvider(LocalEditorialArtwork provides light.palette, LocalPageInk provides ink) {
        Column(Modifier.fillMaxSize().drawBehind { drawRect(light.ground()) }.safeDrawingPadding()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = Immersive.Gutter, top = 6.dp, bottom = 6.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.immersiveClickable(onClick = onClose, pressedScale = .9f).size(48.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.add_songs_close), tint = ink.primary, modifier = Modifier.size(24.dp))
                }
                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                    Text(stringResource(R.string.collection_add_songs), style = Immersive.Headline.copy(color = ink.primary))
                    Text(page.name, style = Immersive.Caption.copy(color = ink.secondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            ImmersiveSearchField(
                query = query,
                onQueryChange = onQuery,
                onSubmit = { keyboard?.hide() },
                focusRequester = focus,
                placeholder = stringResource(R.string.add_songs_search_hint),
                modifier = Modifier.padding(horizontal = Immersive.Gutter, vertical = 6.dp),
            )
            val searching = query.isNotBlank()
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (!searching) item(key = "suggestions-title") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionHeader(stringResource(R.string.recommended_songs), modifier = Modifier.weight(1f), itemInk = ink)
                        Text(
                            stringResource(R.string.recommended_songs_refresh),
                            style = Immersive.Subhead.copy(color = ink.accent, fontWeight = FontWeight.Medium),
                            modifier = Modifier.immersiveClickable(onClick = onRefresh).padding(horizontal = Immersive.Gutter, vertical = 14.dp),
                        )
                    }
                }
                when (list) {
                    AddSongsList.Loading -> immersiveSongListSkeleton(count = 8, keyPrefix = "skeleton:add", alpha = .4f)
                    AddSongsList.Failed -> item(key = "failed") {
                        ImmersiveMessageState(
                            stringResource(if (searching) R.string.add_songs_search_failed else R.string.add_songs_suggestions_failed),
                            actionLabel = stringResource(R.string.retry_button), onAction = onRetry,
                        )
                    }
                    is AddSongsList.Songs -> {
                        if (list.songs.isEmpty() && searching) item(key = "none") {
                            ImmersiveMessageState(stringResource(R.string.add_songs_nothing, query.trim()))
                        }
                        items(list.songs, key = { (if (searching) "r-" else "s-") + it.spotifyTrackId }, contentType = { "song" }) { song ->
                            val there = isThere(song)
                            ImmersiveSongRow(
                                song = song, playing = false, onClick = { onPlay(song) }, onMore = null, itemInk = ink,
                                trailing = {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.immersiveClickable(onClick = { onAdd(song) }, enabled = !there, pressedScale = .88f).size(48.dp),
                                    ) {
                                        Icon(
                                            if (there) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                            contentDescription = stringResource(if (there) R.string.add_songs_added else R.string.recommended_songs_add),
                                            tint = if (there) ink.accent else ink.primary, modifier = Modifier.size(26.dp),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
            if (added > 0) Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter, vertical = 10.dp),
            ) {
                Text(
                    pluralStringResource(R.plurals.add_songs_count, added, added),
                    style = Immersive.BodyStrong.copy(color = ink.primary),
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.immersiveClickable(onClick = onClose).height(46.dp).glassRim(CircleShape).clip(CircleShape)
                        .background(ink.primary).padding(horizontal = 26.dp),
                ) { Text(stringResource(R.string.done), style = Immersive.BodyStrong.copy(color = light.palette.ground)) }
            }
        }
    }
}
