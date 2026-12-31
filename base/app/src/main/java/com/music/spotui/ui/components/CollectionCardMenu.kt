package com.music.spotui.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.entity.ContextPageModel

/** What a card knows about the album or playlist it shows: enough for its ⋯ menu. */
data class CollectionMenu(val uri: String, val name: String, val coverUri: String)

/** The menu of a card's uri, or null when it has none: a Spotify album or playlist with an id. */
fun collectionMenu(uri: String, name: String, coverUri: String): CollectionMenu? {
    val id = uri.substringAfterLast(':')
    val known = uri.startsWith("spotify:album:") || uri.startsWith("spotify:playlist:")
    return if (known && id.isNotBlank()) CollectionMenu(uri, name, coverUri) else null
}

/**
 * The ⋯ an album or playlist card carries, so play next, queue, add to playlist, share are in
 * reach from where people browse instead of only on the collection's page. [name] is the card's,
 * for the button's screen-reader label. Over a cover ([badge]) it sits on a disc of its own; in a
 * row it is a plain icon at the row's end.
 */
@Composable
fun CollectionMoreButton(
    name: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: Boolean = true,
    tint: Color = if (badge) Color.White else com.music.spotui.ui.theme.AppMuted,
) {
    val diameter: Dp = if (badge) 36.dp else 40.dp
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(diameter)
            .clip(CircleShape)
            .then(if (badge) Modifier.background(Color.Black.copy(alpha = 0.45f)) else Modifier)
            .pressable(0.9f) { onClick() },
    ) {
        Icon(
            Icons.Default.MoreVert,
            contentDescription = stringResource(R.string.collection_more_options, name),
            tint = tint,
            modifier = Modifier.size(if (badge) 20.dp else 22.dp),
        )
    }
}

/**
 * A card's ⋯ menu, which is the collection page's own sheet (its actions are the page's, not a
 * second copy of them). A card cannot know who owns the playlist, so the rows that need the
 * page's identity (edit, delete, add songs) are the page's business; the rest are here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionOptionsSheet(card: CollectionMenu, onDismiss: () -> Unit) {
    if (card.uri.startsWith("spotify:playlist:")) {
        PlaylistOptionsSheet(
            // Not complete: a card carries no tracks, so "play next" / "queue" read the list from its uri.
            page = ContextPageModel(uri = card.uri, type = "playlist", name = card.name, coverUri = card.coverUri, complete = false),
            onDismiss = onDismiss,
            onChanged = {},
            onEdited = { _, _ -> },
            onDeleted = onDismiss,
            onProfile = {},
        )
    } else {
        AlbumOptionsSheet(albumUri = card.uri, name = card.name, coverUri = card.coverUri, onDismiss = onDismiss)
    }
}
