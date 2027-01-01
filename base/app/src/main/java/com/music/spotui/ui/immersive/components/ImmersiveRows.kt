/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/components/Common.kt at edc1e6f. Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.components

import com.music.spotui.ui.components.secondaryClick
import com.music.spotui.ui.components.wideClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.ui.components.DownloadBadge
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.motion.CoverCorners
import com.music.spotui.ui.immersive.motion.rememberTravellingCover

/** The cover of a row, and the height that lines the rows up (4 dp above and below it make [Immersive.RowHeight]). */
private val RowCover = 52.dp

/** A numbered row's track-number column, the number centred in it: room for three digits. */
private val TrackNumberWidth = 24.dp

/** How far a row's [ImmersiveMoreButton] reaches past the content edge into the gutter. */
private val RowMoreOutset = 14.dp

/** Where a divider under a track row starts: clear of the cover. */
val ImmersiveRowDividerInset = Immersive.Gutter + RowCover + 14.dp

private val RowTitle: androidx.compose.ui.text.TextStyle
    @Composable get() = Immersive.Body.copy(fontWeight = FontWeight.Medium)

/**
 * One track row for search results, album and playlist pages, the library: a 52 dp cover (or
 * [trackNumber] in its place), the title with an explicit badge, the artist, the duration and a
 * "more" button. Tap plays, long-press (or the button) calls [onMore].
 *
 * @param song the track to show (cover, title, artist, explicit, duration).
 * @param playing this song is the one playing right now: bars over its cover, title in the accent.
 * @param onMore opens the song's menu; null hides the button (and the long press).
 * @param current this song is the loaded one, playing or paused: accent title. Defaults to [playing].
 * @param trackNumber shown in place of the cover, for an album's own listing.
 * @param showDuration the length at the end of the row.
 * @param showAlbum "artist · album" as the second line instead of just the artist.
 * @param liked the song is in Liked Songs: a small star before the more button, as the player marks it.
 * @param offline the song's download, as the Classic list shows it before the artist: nothing when it has none.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImmersiveSongRow(
    song: SongsModel,
    playing: Boolean,
    onClick: () -> Unit,
    onMore: (() -> Unit)?,
    modifier: Modifier = Modifier,
    current: Boolean = playing,
    trackNumber: Int? = null,
    showDuration: Boolean = false,
    showAlbum: Boolean = false,
    liked: Boolean = false,
    offline: OfflineStatus? = null,
    itemInk: ImmersiveItemInk? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    // A swap, not an animation: the colour changes at most twice per screenful per track, and an
    // animator per row re-armed on every track change cost more than the change is worth.
    val titleColor = if (current) itemInk?.accent ?: Immersive.AccentInk else itemInk?.primary ?: Immersive.Text
    val subtitle = if (showAlbum && song.album.isNotBlank() && song.singer.isNotBlank()) {
        "${song.singer} · ${song.album}"
    } else {
        song.singer.ifBlank { song.album }
    }
    // Whether this song is marked "Not interested", for this song alone: the hidden list is written
    // whenever one is hidden or taken back, and a row that read it plainly redrew for every write.
    val shown by remember(song.id) {
        derivedStateOf { song.playable && !com.music.spotui.data.preferences.HiddenSongs.isHidden(song.spotifyTrackId) }
    }
    // Offline, a Spotify song that is not on the phone cannot play: dimmed, and its second line says why.
    val needsConnection = rememberNeedsConnection(song)
    RowScaffold(
        title = song.title,
        subtitle = if (needsConnection) stringResource(R.string.immersive_offline_needs_connection) else subtitle,
        onClick = onClick,
        onLongClick = onMore,
        // Dimmed too when marked "Not interested": lists skip it, a tap still plays it.
        // Keep the offline hint readable over tinted artwork; dim the cover, not the type.
        modifier = modifier.alpha(if (itemInk != null || (shown && !needsConnection)) 1f else 0.45f),
        titleColor = if (itemInk != null && (!shown || needsConnection)) itemInk.secondary else titleColor,
        subtitleColor = itemInk?.secondary ?: Immersive.Subhead.color,
        explicit = song.explicit,
        leading = {
            if (trackNumber != null) {
                Box(Modifier.width(TrackNumberWidth).height(RowCover), contentAlignment = Alignment.Center) {
                    if (current) {
                        Icon(
                            imageVector = if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.immersive_shell_now_playing),
                            tint = Immersive.AccentInk,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        Text(text = "$trackNumber", style = Immersive.Body.copy(color = Immersive.TextSecondary), maxLines = 1)
                    }
                }
            } else {
                val dimCover = itemInk != null && (!shown || needsConnection)
                Box(Modifier.size(RowCover).then(if (dimCover) Modifier.alpha(0.45f) else Modifier)) {
                    ImmersiveCover(song.coverUri, Modifier.matchParentSize(), Immersive.CoverSmall)
                    if (playing) ImmersivePlayingBars(Modifier.align(Alignment.Center))
                }
            }
        },
        gapAfterLeading = if (trackNumber == null) 14.dp else Immersive.Gutter,
        trailingText = if (showDuration && song.durationMs > 0) formatDuration(song.durationMs) else null,
        onMore = onMore,
        subtitleLeading = if (offline != null) ({
            DownloadBadge(offline, size = 14.dp)
            Spacer(Modifier.width(6.dp))
        }) else null,
        trailing = if (liked) ({
            trailing?.invoke()
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Rounded.Star,
                contentDescription = stringResource(R.string.liked_song),
                tint = Immersive.AccentInk,
                modifier = Modifier.size(18.dp),
            )
        }) else trailing,
    )
}

/**
 * Offline, a Spotify song that is not on the phone cannot play: every song row of the look says so
 * from this one answer, followed for this song alone.
 */
@Composable
internal fun rememberNeedsConnection(song: SongsModel): Boolean {
    val needs by remember(song.id, song.spotifyTrackId, song.url) {
        derivedStateOf {
            com.music.spotui.data.Connection.offline && song.spotifyTrackId.isNotBlank() &&
                !song.url.startsWith("content:") && !song.url.startsWith("file:") &&
                !com.music.spotui.data.offline.OfflineStore.tracks.containsKey(song.spotifyTrackId)
        }
    }
    return needs
}

/**
 * A generic row: a 52 dp cover (a circle when [round], for artists), a title, a subtitle and an
 * optional "more" button. For playlists, albums, artists, shows and library entries.
 *
 * @param imageUrl the cover; null/blank draws the placeholder glyph.
 * @param playing bars over the cover and the title in the accent (the playing context).
 * @param current this is the loaded one, playing or paused: accent title. Defaults to [playing].
 * @param onMore opens the item's menu; null hides the button (and the long press).
 * @param trailing extra content before the more button (a pin, a download badge, a chevron).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImmersiveListRow(
    title: String,
    subtitle: String?,
    imageUrl: String?,
    round: Boolean,
    onClick: () -> Unit,
    onMore: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    playing: Boolean = false,
    itemInk: ImmersiveItemInk? = null,
    trailing: (@Composable () -> Unit)? = null,
    current: Boolean = playing,
) {
    val titleColor = if (current) itemInk?.accent ?: Immersive.AccentInk else itemInk?.primary ?: Immersive.Text
    val travel = rememberTravellingCover(imageUrl, if (round) CoverCorners.Circle else CoverCorners(6.dp))
    RowScaffold(
        title = title,
        subtitle = subtitle.orEmpty(),
        onClick = travel?.opening(onClick) ?: onClick,
        onLongClick = onMore,
        modifier = modifier,
        titleColor = titleColor,
        subtitleColor = itemInk?.secondary ?: Immersive.Subhead.color,
        explicit = false,
        leading = {
            Box(Modifier.size(RowCover)) {
                ImmersiveCover(
                    imageUrl,
                    Modifier.matchParentSize().then(travel?.artworkModifier() ?: Modifier),
                    if (round) CircleShape else Immersive.CoverSmall,
                )
                if (playing) ImmersivePlayingBars(Modifier.align(Alignment.Center))
            }
        },
        gapAfterLeading = 14.dp,
        trailingText = null,
        trailing = trailing,
        onMore = onMore,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScaffold(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier,
    titleColor: Color,
    subtitleColor: Color,
    explicit: Boolean,
    leading: @Composable () -> Unit,
    gapAfterLeading: Dp,
    trailingText: String?,
    onMore: (() -> Unit)?,
    subtitleLeading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // A mouse's right click opens the same menu as the long press (DeX, tablets).
            .secondaryClick(onLongClick)
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick, // combinedClickable already supplies the long-press tick.
            )
            .padding(horizontal = Immersive.Gutter, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(gapAfterLeading))
        Column(Modifier.weight(1f)) {
            ImmersiveSongTitle(title = title, explicit = explicit, style = RowTitle, color = titleColor)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    subtitleLeading?.invoke()
                    Text(
                        text = subtitle,
                        style = Immersive.Subhead,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        trailing?.invoke()
        if (trailingText != null) {
            Spacer(Modifier.width(8.dp))
            Text(text = trailingText, style = Immersive.Caption)
        }
        if (onMore != null) ImmersiveMoreButton(onClick = onMore)
    }
}

/**
 * The ⋮ at the end of a row. Its circle is a touch target nobody sees, so it hangs [RowMoreOutset]
 * into the page gutter: the dots end at the row's content edge, mirroring the cover on the left,
 * rather than a whole button's width short of it — and the row's text gets that width back.
 */
@Composable
fun ImmersiveMoreButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Immersive.TextSecondary,
    iconSize: Dp = 20.dp,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .hangIntoGutter(RowMoreOutset)
            .wideClickable(
                horizontal = 6.dp,
                vertical = 6.dp,
                interactionSource = source,
                role = Role.Button,
                onClick = onClick,
            )
            .size(36.dp)
            .clip(CircleShape)
            .indication(source, ripple()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.MoreVert,
            contentDescription = stringResource(R.string.immersive_shell_more),
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Lays a trailing control out [outset] narrower than it draws, so it overhangs its row's end edge
 * by that much: for buttons whose glyph is far smaller than their touch target.
 */
fun Modifier.hangIntoGutter(outset: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val width = (placeable.width - outset.roundToPx()).coerceAtLeast(0)
    layout(width, placeable.height) { placeable.place(0, 0) }
}

// A row coming on screen should not parse a format string and box each number. Keep
// Formatter's original behavior for locales with other digits, even after a locale switch.
private class DurationDigits(val locale: Locale) {
    val latin = "%d".format(locale, 0) == "0"
}

@Volatile
private var durationDigits: DurationDigits? = null

/** 213000 ms -> "3:33". */
internal fun formatDuration(ms: Int): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    val locale = Locale.getDefault(Locale.Category.FORMAT)
    val digits = durationDigits?.takeIf { it.locale == locale }
        ?: DurationDigits(locale).also { durationDigits = it }
    if (!digits.latin || ms < 0) {
        return if (h > 0) "%d:%02d:%02d".format(locale, h, m, s) else "%d:%02d".format(locale, m, s)
    }
    return buildString(9) {
        if (h > 0) {
            append(h).append(':')
            if (m < 10) append('0')
        }
        append(m).append(':')
        if (s < 10) append('0')
        append(s)
    }
}
