/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * app/src/main/java/com/music/bitchord/ui/screens/DetailScreen.kt (the header's action pills,
 * the circle buttons, the About block, the section card) at edc1e6f. Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.screens

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import kotlinx.coroutines.CoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.music.spotui.di.rememberSpotlessHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.immersive.Immersive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Text
import androidx.compose.runtime.FloatState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.ui.components.titleMarquee
import com.music.spotui.ui.components.wideClickable
import com.music.spotui.ui.immersive.shell.ImmersiveTopBarContentHeight
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.immersive.shell.immersiveTopBarHeight
import com.music.spotui.ui.immersive.shell.scrollProjection
import androidx.compose.foundation.layout.offset

// The Apple Music collection page: its wash, its floating circles and its rows.
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.ui.components.DownloadBadge
import com.music.spotui.ui.components.GlyphSwap
import com.music.spotui.ui.components.secondaryClick
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersivePlayingBars
import com.music.spotui.ui.immersive.components.ImmersiveSongTitle
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.rememberNeedsConnection
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.music.spotui.ui.look.MeshGradientBackground
import com.music.spotui.ui.look.MeshPalette
import com.music.spotui.ui.look.rememberArtworkColors

/** How long a greyed track is given to start before the app says why it did not. */
private const val UNAVAILABLE_CHECK_MS = 4_000L

/**
 * Taps on song rows. A greyed (unavailable) row is still tried, as on the Classic pages: the
 * catalogue's playability flag is per market and can be wrong. If the player has not moved to it
 * a few seconds later, the reason is said — a tap that appears to do nothing makes the app look broken.
 */
internal class TrackTapper(private val scope: CoroutineScope, private val context: android.content.Context) {
    fun tap(song: SongsModel, play: () -> Unit) {
        play()
        if (song.playable) return
        scope.launch {
            delay(UNAVAILABLE_CHECK_MS)
            val playing = SongPlayer.nowPlaying.value.uri
            if (song.spotifyTrackId.isNotBlank() && !playing.endsWith(song.spotifyTrackId)) {
                com.music.spotui.ui.feedback.Feedback.show(context, R.string.track_unavailable_region, long = true)
            }
        }
    }
}

@Composable
internal fun rememberTrackTapper(): TrackTapper {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    return remember(scope, context) { TrackTapper(scope, context) }
}

/**
 * Swipe a song row sideways to add it to the queue: the row follows the finger over an accent
 * strip, ticks once past the threshold, and adds the song once on release before springing back.
 * The Classic pages' gesture, drawn in the Immersive look's colours.
 */
@Composable
internal fun ImmersiveSwipeToQueue(song: SongsModel, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val haptic = rememberSpotlessHapticFeedback()
    val scope = rememberCoroutineScope()
    val threshold = with(LocalDensity.current) { 96.dp.toPx() }
    val maxDrag = threshold * 1.4f
    val offset = remember { Animatable(0f) }
    var armed by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        if (offset.value != 0f) {
            Box(
                contentAlignment = if (offset.value > 0) Alignment.CenterStart else Alignment.CenterEnd,
                modifier = Modifier
                    .matchParentSize()
                    .background(if (armed) Immersive.Accent else Immersive.Accent.copy(alpha = 0.6f)),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.PlaylistAdd,
                    contentDescription = stringResource(R.string.add_to_queue_action_content_description),
                    tint = Immersive.OnAccentLabel,
                    modifier = Modifier.padding(horizontal = 24.dp).size(26.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .background(Immersive.Page)
                .pointerInput(song.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (armed && song.spotifyTrackId.isNotBlank()) {
                                SongPlayer.addToQueue(song.spotifyTrackId)
                            }
                            armed = false
                            scope.launch { offset.animateTo(0f, spring()) }
                        },
                        onDragCancel = {
                            armed = false
                            scope.launch { offset.animateTo(0f, spring()) }
                        },
                    ) { change, dx ->
                        change.consume()
                        val next = (offset.value + dx).coerceIn(-maxDrag, maxDrag)
                        scope.launch { offset.snapTo(next) }
                        val nowArmed = abs(next) >= threshold
                        if (nowArmed && !armed) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        armed = nowArmed
                    }
                },
        ) { content() }
    }
}

/**
 * "About" under an artist page: a title and a few lines of [text] that open on a tap, with a
 * More / Less link in the accent once the text has been seen to overflow. Whether there is
 * anything to expand is only known after layout at the collapsed line count, so the link waits
 * for that measurement — a two-line bio gets no toggle with nothing behind it.
 */
@Composable
internal fun ImmersiveAboutText(
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
) {
    var expanded by remember(text) { mutableStateOf(false) }
    var clipped by remember(text) { mutableStateOf(false) }
    Column(modifier) {
        Text(
            text = com.music.spotui.ui.components.rememberLinkedText(text, Immersive.AccentInk),
            style = Immersive.Body.copy(color = Immersive.TextSecondary),
            maxLines = if (expanded) Int.MAX_VALUE else maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result -> if (!expanded) clipped = result.hasVisualOverflow },
            modifier = Modifier
                .fillMaxWidth()
                .then(if (com.music.spotui.ui.look.rememberReduceMotion()) Modifier else Modifier.animateContentSize())
                .let { m -> if (clipped || expanded) m.clickable { expanded = !expanded } else m },
        )
        if (clipped || expanded) {
            Text(
                text = stringResource(if (expanded) R.string.immersive_detail_less else R.string.immersive_detail_more),
                style = Immersive.Subhead.copy(color = Immersive.AccentInk),
                modifier = Modifier
                    .clickable { expanded = !expanded }
                    .padding(vertical = 6.dp),
            )
        }
    }
}

/** A hairline between two rows, starting [inset] from the edge. */
@Composable
internal fun ImmersiveRowDivider(inset: Dp) {
    val separator = LocalEditorialArtwork.current?.ink?.copy(alpha = .12f) ?: Immersive.Separator
    Box(
        Modifier
            .padding(start = inset)
            .fillMaxWidth()
            .height(0.5.dp)
            .background(separator),
    )
}

/**
 * The cover of an album or playlist, full bleed up under the bar and dissolved into the page at
 * its foot. Drawn behind the list, as [ArtistBackdrop] is on the artist page, and following the
 * scroll rather than scrolling: the offset is read in layout, so a scroll moves it without
 * recomposing anything.
 *
 * A page with no cover of its own (Liked Songs, a new playlist) is drawn in colour: its gradient
 * or its tint fills the bleed, so the art never gives way to a plain strip.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
internal fun AlbumBackdrop(
    coverUrl: String?,
    tint: Color,
    isLiked: Boolean,
    artHeight: Dp,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    /** The tapped card's picture, held under [coverUrl] while the page's own is fetched. */
    previewUrl: String? = null,
) {
    val model = spotifyImageUrl(coverUrl)
    val preview = spotifyImageUrl(previewUrl)
    val artHeightPx = with(LocalDensity.current) { artHeight.toPx() }
    val headerTop = listState.rememberHeaderTop(artHeightPx)
    Box(modifier.clip(androidx.compose.ui.graphics.RectangleShape)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(artHeight)
                .offset { IntOffset(0, headerTop().roundToInt()) },
        ) {
            Box(
                Modifier.matchParentSize().background(
                    if (isLiked) com.music.spotui.ui.immersive.ImmersiveIdentity.LikedSleeve
                    // This is the 13.0.1 full-bleed page, not the editorial colour wash.
                    else Brush.verticalGradient(listOf(lerp(tint, Immersive.Scrim, 0.1f), lerp(tint, Immersive.Scrim, 0.62f), Immersive.Page)),
                ),
            )
            when {
                isLiked -> Icon(
                    Icons.Rounded.Favorite, contentDescription = null, tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(artHeight * 0.28f),
                )
                model != null -> Box(Modifier.matchParentSize().then(artworkModifier)) {
                    if (preview != null) GlideImage(
                        model = preview,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                    GlideImage(
                        model = model,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        transition = CrossFade,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            // Dark over the status bar for the bar's controls, clear across the art, then the page
            // colour at full strength at the foot: no line where the artwork stops.
            val ground = Immersive.Page
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0.00f to Immersive.Scrim.copy(alpha = 0.42f),
                        0.20f to Color.Transparent,
                        0.55f to ground.copy(alpha = 0.28f),
                        0.82f to ground.copy(alpha = 0.82f),
                        1.00f to ground,
                    ),
                ),
            )
        }
    }
}

/**
 * How far a page's bar has folded in: 0 while the large title is still below it, 1 once the title
 * has gone under it. [titleTop] is that title's top in window coordinates, written by its layout,
 * so a long title or a description under it moves the moment rather than a guessed height.
 */
/**
 * The ground of an Apple Music style page: the cover's colour, darkened only as far as the white
 * text on it needs. Never black, which is what the page behind the list used to fall to.
 */
internal fun applePagePage(tint: Color): Color = lerp(tint, Immersive.Scrim, 0.72f)

@Composable
internal fun rememberImmersiveArtworkCollapse(
    titleTop: FloatState,
    fade: Dp = 30.dp,
    listState: LazyListState? = null,
): () -> Float {
    val footPx = with(LocalDensity.current) { immersiveTopBarHeight().toPx() }
    val fadePx = with(LocalDensity.current) { fade.toPx() }
    return remember(titleTop, footPx, fadePx, listState) {
        scrollProjection {
            // A restored scroll or a jump can skip the hero's last layout pass entirely.
            if (listState != null && listState.firstVisibleItemIndex > 0) return@scrollProjection 1f
            val top = titleTop.floatValue
            if (top.isNaN()) 0f else ((footPx - top) / fadePx).coerceIn(0f, 1f)
        }
    }
}

/** Keeps a touch on the bar from reaching the page under it: being hit is what stops the page being hit. */
private fun Modifier.holdsPageTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent() }
}

/**
 * The top bar of a full-bleed page: the way back and the page's controls always on show, on glass
 * discs so they read over a bright cover, and — once the large title has gone under it — the bar's
 * own surface, a small copy of the cover and the title. [collapse] (0..1) is read while drawing,
 * so a scroll fades them in without recomposing the page.
 */
@Composable
internal fun ImmersiveArtworkBar(
    title: String,
    collapse: () -> Float,
    onBack: () -> Unit,
    cover: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** The page's own colour, read while drawing; null for the look's plain page. */
    ground: (() -> Color)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val plain = Immersive.Page
    Box(modifier.fillMaxWidth().holdsPageTouches()) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = collapse() }.drawBehind { drawRect(ground?.invoke() ?: plain) })
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .safeTopPadding()
                .height(ImmersiveTopBarContentHeight)
                .padding(start = Immersive.Gutter, end = Immersive.Gutter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    // Taps around the disc count too, out to the screen edge and the bar's height.
                    .wideClickable(horizontal = Immersive.Gutter, vertical = 12.dp, onClick = onBack)
                    .size(44.dp)
                    .immersiveGlassSurface(CircleShape),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.immersive_shell_back),
                    tint = Immersive.Text,
                    // Apple's chevron stands about 18 dp tall in its 44 dp disc.
                    modifier = Modifier.size(36.dp),
                )
            }
            Box(Modifier.graphicsLayer { alpha = collapse() }.padding(start = 12.dp)) { cover() }
            Text(
                text = title,
                style = Immersive.Headline.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp, end = 8.dp)
                    .graphicsLayer { alpha = collapse() }
                    .titleMarquee(iterations = 3),
            )
            if (actions != null) Row(
                modifier = Modifier.immersiveGlassSurface(CircleShape),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The Apple Music collection page (Settings > Display > Apple Music style pages).
//
// The reference is the Apple Music app's playlist page on iOS: a square sleeve inset from the
// screen's edges on a wash of its own colours, three floating glass discs instead of a bar, one
// white Play capsule between two round buttons, and a list of thumbnails with no rules in it.
// Every piece here is drawn only while the setting is on; the page this app had is ContextHeader
// below and is untouched.
// ---------------------------------------------------------------------------------------------

/** The sleeve's corners on the Apple page: small, so the art meets the wash at its own edge. */
internal val AppleSleeveShape = RoundedCornerShape(8.dp)

/** The cover of a row on the Apple page: a thumbnail beside the words, not the row's own tile. */
private val AppleRowCover = 44.dp
internal val EditorialTrackLeadingSize = 50.dp
internal val EditorialTrackGap = 12.dp
private val AppleRowCoverShape = RoundedCornerShape(5.dp)

/** A row's title and artist, as the Apple Music app sets them: quieter than the page's titles. */
private val AppleRowTitle: androidx.compose.ui.text.TextStyle
    @Composable get() = Immersive.Body.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
private val AppleRowSubtitle: androidx.compose.ui.text.TextStyle
    @Composable get() = Immersive.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp, color = Immersive.Text.copy(alpha = 0.55f))

/**
 * The ground of an Apple Music page: the sleeve's own colours blurred into a wash that runs the
 * whole height of the page, top to bottom, instead of a full-width cover fading the list to black.
 *
 * The same mesh the player draws, so the two pages of one album are lit alike. It drifts once on
 * arriving and then rests: the page scrolls over it, and re-blurring a full screen every frame
 * would be the most expensive thing on a list that never changes colour.
 */
@Composable
internal fun ApplePageWash(coverUrl: String?, isLiked: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val palette = if (isLiked) {
        val wash = com.music.spotui.ui.immersive.ImmersiveIdentity.LikedWash
        remember(wash) { MeshPalette(wash) }
    } else rememberArtworkColors(coverUrl?.takeIf { it.isNotBlank() })
    ApplePageWash(palette = palette, trackKey = coverUrl, tint = tint, modifier = modifier)
}

/**
 * The same wash over a palette the caller already holds: the artist page takes its colours from
 * the photo the header already shows, so the mesh and the full-bleed backdrop share one read of
 * the image.[trackKey] is what a palette change is keyed on, as on an album page.
 */
@Composable
internal fun ApplePageWash(palette: MeshPalette, trackKey: Any?, tint: Color, modifier: Modifier = Modifier) {
    Box(modifier) {
        MeshGradientBackground(
            palette = palette,
            trackKey = trackKey,
            // A page rather than a song change: the colours settle in rather than snap, long enough
            // that the first extraction landing a moment later is a deepening, not a flash.
            colorFadeMillis = 900,
            modifier = Modifier.fillMaxSize(),
        )
        // The list stands on the wash, so it deepens towards the foot of the page: the sleeve's own
        // colour, darkened, which keeps white rows legible over a pale cover without the ground
        // ever turning black.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.35f to Color.Transparent, 1f to applePagePage(tint).copy(alpha = 0.72f)),
            ),
        )
    }
}

/**
 * A round glass control of the Apple page, for the discs floating over the wash and for the two
 * either side of the Play capsule. The glass is the app's own material, so a bright sleeve shows
 * through it exactly as it does through the bars.
 */
@Composable
internal fun AppleGlassCircle(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    tint: Color = LocalEditorialArtwork.current?.ink ?: Immersive.Text,
    enabled: Boolean = true,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .immersiveGlassSurface(CircleShape, tint = pageGlassTint())
            .immersiveClickable(onClick = onClick, enabled = enabled),
    ) {
        // Apple's chevron stands about 19 dp tall in its disc; the other glyphs are smaller.
        val share = if (icon == Icons.AutoMirrored.Rounded.KeyboardArrowLeft) 0.82f else 0.46f
        GlyphSwap(icon) { Icon(it, contentDescription = contentDescription, tint = if (enabled) tint else tint.copy(alpha = .4f), modifier = Modifier.size(size * share)) }
    }
}

/** How far under the bar the page's colour takes to clear. */
private val SCROLL_EDGE = 20.dp

/**
 * The Apple Music page's top bar, which is no bar at all: the way back in a disc at the top left,
 * the share and the page's menu in two at the top right, all three over the wash. As the large
 * title scrolls underneath, cover the moving content before fading the small title in.
 */
@Composable
internal fun AppleFloatingBar(
    title: String,
    collapse: () -> Float,
    onBack: () -> Unit,
    onShare: (() -> Unit)?,
    onMore: (() -> Unit)?,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 44.dp,
    /** The page's colour, read while drawing: it can be cross-fading. */
    ground: () -> Color = (LocalEditorialArtwork.current?.ground ?: Immersive.Page).let { fixed -> { fixed } },
) {
    val ink = LocalEditorialArtwork.current?.ink ?: Immersive.Text
    val titleShown by remember(collapse) { derivedStateOf { collapse() >= 0.99f } }
    Box(modifier.fillMaxWidth().holdsPageTouches()) {
        // At rest the discs still float on the art. Once collapsed the page's own colour stands
        // behind the bar at full strength, so nothing shows through the smaller title, and eases
        // out just under it: the rows dissolve into the bar instead of being cut by a line.
        Box(
            Modifier.matchParentSize().drawBehind {
                val strength = (collapse() * 2f).coerceIn(0f, 1f)
                if (strength > 0f) {
                    val colour = ground().copy(alpha = strength)
                    val edge = SCROLL_EDGE.toPx()
                    drawRect(colour)
                    drawRect(
                        Brush.verticalGradient(
                            0f to colour, .5f to colour.copy(alpha = strength * .55f), 1f to colour.copy(alpha = 0f),
                            startY = size.height, endY = size.height + edge,
                        ),
                        topLeft = Offset(0f, size.height), size = Size(size.width, edge),
                    )
                }
            },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .safeTopPadding()
                .height(ImmersiveTopBarContentHeight)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleGlassCircle(
                icon = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.immersive_shell_back),
                onClick = onBack,
                size = buttonSize,
            )
            // Row measures both button groups first. Centre in the remaining lane, not the
            // window: Share and More together are wider than Back, in either layout direction.
            Box(
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp).clipToBounds(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = title,
                    style = Immersive.Headline.copy(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .graphicsLayer { alpha = (collapse() * 2f - 1f).coerceIn(0f, 1f) }
                        .titleMarquee(enabled = titleShown, iterations = 3),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onShare != null) AppleGlassCircle(
                    icon = Icons.Rounded.IosShare,
                    contentDescription = stringResource(R.string.context_menu_share),
                    onClick = onShare,
                    size = buttonSize,
                )
                if (onMore != null) Box {
                    AppleGlassCircle(
                        icon = Icons.Rounded.MoreHoriz,
                        contentDescription = stringResource(R.string.content_description_context_menu),
                        onClick = onMore,
                        modifier = Modifier.testTag("collection-top-more"),
                        size = buttonSize,
                    )
                }
            }
        }
    }
}

/**
 * One song on an Apple Music page: the sleeve's thumbnail (the track's number instead on an
 * album, which is the one page Apple numbers), the title over the artist, and the ⋯ that opens
 * the song's menu. No rule under it: every row stands on the wash.
 *
 * The playing indication is the page's own: the title in the accent and, over the thumbnail, the
 * dancing bars — or the bars in place of the number on an album.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AppleTrackRow(
    song: SongsModel,
    playing: Boolean,
    current: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    trackNumber: Int? = null,
    duration: String? = null,
    compactAlbum: Boolean = false,
    editorial: Boolean = false,
    liked: Boolean = false,
    offline: OfflineStatus? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val adaptive = LocalEditorialArtwork.current
    val ink = adaptive?.ink ?: Immersive.Text
    val leadingSize = if (editorial) EditorialTrackLeadingSize else AppleRowCover
    val trackTitleStyle = if (editorial) AppleRowTitle.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold)
        else AppleRowTitle
    val trackSubtitleStyle = if (editorial) AppleRowSubtitle.copy(fontSize = 13.sp, lineHeight = 18.sp)
        else AppleRowSubtitle
    val lightEditorial = editorial && Immersive.light
    val subtitleStyle = if (adaptive != null) trackSubtitleStyle.copy(color = adaptive.secondary)
        else if (lightEditorial) trackSubtitleStyle.copy(color = Immersive.Text.copy(alpha = 0.78f))
        else trackSubtitleStyle
    // The pale tint beneath these rows is darker than the standard white row surface.
    val playingInk = if (lightEditorial) lerp(Immersive.AccentInk, Immersive.Text, 0.28f) else Immersive.AccentInk
    val titleColor by androidx.compose.animation.animateColorAsState(
        targetValue = if (current) adaptive?.readable(Immersive.AccentInk) ?: playingInk else ink,
        label = "apple row title",
    )
    val subtitle = if (song.album.isNotBlank() && song.singer.isNotBlank()) "${song.singer} · ${song.album}" else song.singer.ifBlank { song.album }
    // Whether this song is marked "Not interested", for this song alone: the hidden list is a
    // snapshot read, and a row that read it plainly redrew for every write of it (as
    // ImmersiveSongRow's own rows do not).
    val shown by remember(song.id) {
        derivedStateOf { song.playable && !com.music.spotui.data.preferences.HiddenSongs.isHidden(song.spotifyTrackId) }
    }
    val needsConnection = rememberNeedsConnection(song)
    // Offline and not on the phone: the cover (or number) dims and the second line says why. The
    // words stay at full strength, because they are the explanation.
    val leadingDim = if (needsConnection) Modifier.alpha(0.45f) else Modifier
    Row(
        modifier = modifier
            .fillMaxWidth()
            // A mouse's right click opens the same menu as the long press (DeX, tablets).
            .secondaryClick(onMore)
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onMore, // combinedClickable already supplies the long-press tick.
            )
            // Dimmed when marked "Not interested" or unplayable, as every other list of the look.
            .alpha(if (shown) 1f else 0.45f)
            .heightIn(min = if (editorial) 64.dp else 0.dp)
            .padding(horizontal = Immersive.Gutter, vertical = if (editorial) 7.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (trackNumber != null) {
            Box(Modifier.size(leadingSize).then(leadingDim), contentAlignment = Alignment.Center) {
                if (current) Icon(
                    imageVector = if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.immersive_shell_now_playing),
                    tint = adaptive?.readable(Immersive.Accent, 3f) ?: Immersive.Accent,
                    modifier = Modifier.size(20.dp),
                ) else Text(
                    text = "$trackNumber",
                    style = subtitleStyle.copy(fontSize = 14.sp, color = adaptive?.secondary ?: Immersive.Text.copy(alpha = if (lightEditorial) 0.78f else if (editorial) 0.68f else 0.6f)),
                    maxLines = 1,
                )
            }
        } else {
            Box(Modifier.size(leadingSize).then(leadingDim)) {
                ImmersiveCover(song.coverUri, Modifier.matchParentSize(), AppleRowCoverShape, border = false)
                if (playing) ImmersivePlayingBars(Modifier.align(Alignment.Center))
            }
        }
        Spacer(Modifier.width(EditorialTrackGap))
        Column(Modifier.weight(1f)) {
            ImmersiveSongTitle(title = song.title, explicit = song.explicit, style = trackTitleStyle,
                color = if (needsConnection && !current) subtitleStyle.color else titleColor)
            if (!compactAlbum && subtitle.isNotBlank() || offline != null || needsConnection) {
                Spacer(Modifier.height(if (editorial) 2.dp else 1.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (offline != null) {
                        DownloadBadge(offline, size = 14.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    if (needsConnection) Text(stringResource(R.string.immersive_offline_needs_connection), style = subtitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else if (!compactAlbum) Text(text = subtitle, style = subtitleStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        trailing?.invoke()
        if (duration != null) {
            Spacer(Modifier.width(10.dp))
            Text(text = duration, style = subtitleStyle, maxLines = 1)
        }
        if (liked) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Rounded.Star,
                contentDescription = stringResource(R.string.liked_song),
                tint = adaptive?.readable(Immersive.Accent, 3f) ?: Immersive.Accent,
                modifier = Modifier.size(16.dp),
            )
        }
        Box(
            modifier = Modifier
                .size(if (editorial) 48.dp else 36.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onMore),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.MoreHoriz,
                contentDescription = stringResource(R.string.immersive_shell_more),
                tint = adaptive?.secondary ?: ink.copy(alpha = .6f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
