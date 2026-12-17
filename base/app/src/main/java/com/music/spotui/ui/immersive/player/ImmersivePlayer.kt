/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/player/NowPlayingScreen.kt at edc1e6f.
 * Modified for Myspoti, 2026-10.
 *
 * Changes: only the portrait layout is taken: the artwork with its step back on pause, the move
 * of the artwork to a small header (title beside it) when the lyrics or the queue open, the
 * title row with its round glyphs, the scrubber, transport, volume and bottom rows, and the
 * sheet's drag to close. The full-bleed banner, Canvas clips, BitChord's track-swipe on the cover,
 * version switching, the lyric strip and the dock are left out. The landscape layout (cover beside
 * the controls), the Canvas behind the player (with the cover opening into it) and the swipe
 * along the cover that changes track (the mini player's) are Myspoti's own.
 */
package com.music.spotui.ui.immersive.player

import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import com.music.spotui.ui.immersive.components.LocalInlinePlayerPlate
import com.music.spotui.ui.immersive.components.immersiveClickable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import com.music.spotui.ui.navigation.PlayerSheet
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.State
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.ui.components.DevicesSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import com.music.spotui.ui.immersive.shell.GlassClearTint
import com.music.spotui.ui.immersive.shell.LocalImmersiveBackdrop
import com.music.spotui.ui.immersive.shell.LocalImmersiveFrostPage
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.layerBackdrop
import com.music.spotui.ui.immersive.shell.backdrop.backdrops.rememberLayerBackdrop
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.lyrics.ImmersiveLyricsPanel
import com.music.spotui.ui.immersive.lyrics.ImmersiveQueuePanel
import com.music.spotui.ui.look.MeshGradientBackground
import com.music.spotui.ui.look.MeshPalette
import com.music.spotui.ui.components.SongBlend
import com.music.spotui.ui.components.SongBlendCover
import com.music.spotui.ui.components.mixSqueeze
import com.music.spotui.ui.components.mixWave
import com.music.spotui.ui.components.titleMarquee
import com.music.spotui.data.preferences.PlayerBackdrop as PlayerGround
import com.music.spotui.data.preferences.PlayerBackdropPref
import com.music.spotui.data.preferences.PlayerStylePref
import com.music.spotui.data.preferences.Spotless13LookPref
import com.music.spotui.ui.look.rememberArtworkColors
import com.music.spotui.ui.look.rememberPlayerColors
import com.music.spotui.ui.look.rememberPauseScale
import com.music.spotui.ui.components.StarAction
import com.music.spotui.ui.screens.PlayerCloseChevron
import kotlin.math.abs

/** Hoisted: Glide's Compose image remembers its request builder by this function's
 * identity, so a fresh lambda per composition re-ran the request on every recomposition. */
@Composable
private fun rememberPlayerCoverRequest(state: ImmersivePlayerState, px: Int):
    com.bumptech.glide.integration.compose.RequestBuilderTransform<android.graphics.drawable.Drawable> {
    val fallback = state.fallbackCoverUrl.takeIf { it.isNotBlank() && it != state.coverUrl }
    return remember(fallback, px) {
        { request ->
            request.override(px).apply {
                if (fallback != null) {
                    val original = clone().load(fallback).override(COVER_DECODE_PX)
                    thumbnail(original)
                    error(original.clone())
                }
            }
        }
    }
}

/** Hoisted so a volume or position recomposition cannot restart the Glide request. */
private val CoverRequest:
    com.bumptech.glide.integration.compose.RequestBuilderTransform<android.graphics.drawable.Drawable> =
    { it.override(COVER_DECODE_PX) }

// Sizes and gaps of the portrait layout, as the player this follows has them.
private val THUMB_SIZE = 54.dp
private val HEADER_HEIGHT = 60.dp
// Covers.large is 640px: the cover is always decoded at that, whatever size the box has right now.
private const val COVER_DECODE_PX = 640
/**
 * The sleeve as the page is drawn from the largest cover anyone publishes for the recording
 * (data/art/Artwork), which can be 1000-3000 px; 640 would throw that away and show the upscale
 * again. Only the song on screen is decoded at this size.
 */
private const val SLEEVE_DECODE_PX = 2048
private val ART_TITLE_GAP = 20.dp
private val ART_BOX_TOP_PAD = 8.dp
private val DISMISS_STRIP_HEIGHT = 32.dp
/** The room the chevron keeps at the top of the page, under the status bar. */
private val CLOSE_STRIP_HEIGHT = 44.dp

/** How long the sleeve takes to travel between the full player and the header. */
private const val PANEL_TRAVEL_MS = com.music.spotui.ui.immersive.motion.ImmersiveMotion.LONG_MS

private val ArtCorner = RoundedCornerShape(8.dp)
/** How far the sleeve stands off the wash: a soft shadow under its foot, as a card's. */
private val SLEEVE_SHADOW = 12.dp
/** How much bigger the cover is on an AutoMix beat (the player draws in around it meanwhile). */
private const val MIX_BEAT_GROW = 0.025f

/** What the middle of the player shows. */
private object Panel {
    const val NONE = 0
    const val LYRICS = 1
    const val QUEUE = 2
}

/**
 * The sheet the player sits in, as the player sees it: dragged down from the top of the player
 * (the handle, the artwork, the credits) it follows the finger, and lets go with its speed.
 */
internal interface PlayerSheetDrag {
    fun drag(delta: Float)
    fun release(velocity: Float)
    fun cancel()
}

internal val LocalPlayerSheetDrag = staticCompositionLocalOf<PlayerSheetDrag?> { null }

/**
 * The downward half of a vertical drag on this element, handed to the sheet. Upward is not ours:
 * the crossing of the touch slop is left alone and nothing is consumed, so a tap, a scroll or a
 * child's own gesture keeps working.
 */
@Composable
internal fun Modifier.dragToClose(): Modifier {
    val sheet = LocalPlayerSheetDrag.current ?: return this
    val current by rememberUpdatedState(sheet)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var pulled = 0f
            val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                if (overSlop > 0f) {
                    pulled = overSlop
                    change.consume()
                }
            }
            if (drag == null || pulled <= 0f) return@awaitEachGesture
            val velocity = VelocityTracker()
            velocity.addPointerInputChange(drag)
            val owner = current
            var finished = false
            owner.drag(pulled)
            try {
                finished = verticalDrag(drag.id) { change ->
                    velocity.addPointerInputChange(change)
                    owner.drag(change.positionChange().y)
                    change.consume()
                }
                if (finished) owner.release(velocity.calculateVelocity().y)
            } finally {
                // Pointer interception or removal of the dragged artwork is not a dismissal.
                if (!finished) owner.cancel()
            }
        }
    }
}

/**
 * 13.0.1 opened on the Original card over a swatch mesh, not the Classic app look.
 * Read one effective layout for the music page, episodes and the mini-player handoff.
 * Never write the user's choices: switching the preset off restores them immediately.
 */
internal val immersiveFullBleedPlayer: Boolean
    get() = !Spotless13LookPref.on && PlayerStylePref.fullBleed

internal val immersivePlayerBackdrop: PlayerGround
    get() = if (Spotless13LookPref.on) PlayerGround.MESH else PlayerBackdropPref.style

/** How far the cover is swiped along to change track (the mini player's distance). */
private val TRACK_SWIPE_THRESHOLD = 72.dp

/**
 * A swipe along the cover changes track, as on the mini player: to the left the next song, to the
 * right the previous one, past [TRACK_SWIPE_THRESHOLD]. Only a mostly sideways move is taken (and
 * consumed); a vertical one is left untouched for [dragToClose] and a tap for the cover's click.
 * Off while [enabled] is false (the cover is the header's thumbnail under an open panel).
 */
@Composable
private fun Modifier.swipeToChangeTrack(enabled: Boolean, actions: ImmersivePlayerActions): Modifier {
    val on by rememberUpdatedState(enabled)
    val current by rememberUpdatedState(actions)
    return pointerInput(Unit) {
        val threshold = TRACK_SWIPE_THRESHOLD.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!on) return@awaitEachGesture
            val slopped = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                val moved = change.position - down.position
                if (abs(moved.x) > abs(moved.y)) change.consume()
            } ?: return@awaitEachGesture
            var dragged = (slopped.position - down.position).x
            val finished = drag(slopped.id) { change ->
                dragged += change.positionChange().x
                change.consume()
            }
            if (!finished) return@awaitEachGesture
            when {
                dragged <= -threshold -> current.next()
                dragged >= threshold -> current.previous()
            }
        }
    }
}

/**
 * The Immersive look's player: the cover's colours drifting behind a large cover, the credits,
 * a scrubber, the transport, the volume and a row of lyrics, devices and queue.
 *
 * Opening the lyrics or the queue moves the cover up into a small header with the credits beside
 * it; [ImmersiveLyricsPanel] or [ImmersiveQueuePanel] takes the middle and the controls below
 * stay where they are. [navController] is for the "more" sheet (artist, album, playlists…):
 * without it the button is not shown.
 */
@OptIn(ExperimentalGlideComposeApi::class, ExperimentalFoundationApi::class)
@Composable
fun ImmersivePlayer(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    modifier: Modifier = Modifier,
    navController: NavController? = null,
    studioActive: Boolean = false,
) {
    // The player's style is a choice (Settings > Display, both looks): the sleeve as the page, or
    // the card it was. Each is its own drawing, so switching shows the other whole.
    //
    // The shape is decided here, before any of them is set up: a phone on its side draws the
    // sleeve beside the controls, and the portrait arrangement (its sleeve lookup, its own palette,
    // its volume receiver, its Canvas look-up) must not be built to be thrown away behind it.
    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight || com.music.spotui.ui.components.windowSize().twoPane
        // Full bleed portrait draws AppleMusicPlayer, Full bleed landscape draws
        // FullBleedImmersivePlayer, everything else draws OriginalImmersivePlayer.
        if (studioActive && !landscape && maxWidth >= 320.dp && !state.isEpisode && !state.adPlaying) {
            StudioPlayer(state, actions, navController = navController)
        } else if (immersiveFullBleedPlayer) {
            val panel = rememberSaveable { mutableIntStateOf(Panel.NONE) }
            if (landscape) FullBleedImmersivePlayer(state, actions, Modifier, navController, panel)
            else AppleMusicPlayer(state, actions, Modifier, navController, panel)
        } else {
            OriginalImmersivePlayer(state, actions, Modifier, navController)
        }
    }
}

/**
 * The Apple Music arrangement of the Full bleed style: the sleeve as a rounded card on the wash of
 * its own colours, the words under it, the controls beneath them, every button a capsule or a
 * circle. The lyrics and queue use the Original player's in-place collapse: the cover and
 * credits move into the header while the transport stays at the foot.
 *
 * A phone on its side (and a two-pane window) keeps the layout this player had: the cover beside
 * the controls, which is the only shape that fits there. [ImmersivePlayer] picks that shape before
 * this arrangement is set up, so it is only ever given a portrait window.
 */
@OptIn(ExperimentalGlideComposeApi::class, ExperimentalFoundationApi::class)
@Composable
private fun AppleMusicPlayer(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    modifier: Modifier = Modifier,
    navController: NavController? = null,
    selectedPanel: androidx.compose.runtime.MutableIntState,
) {
    val context = LocalContext.current
    com.music.spotui.ui.components.ClearSystemBars()
    val sleeveUrl = state.coverUrl
    val palette = rememberPlayerColors(state.coverUrl.takeIf { it.isNotBlank() })
    val blend = state.blend
    val outgoingPalette = remember(blend) { palette }
    val tintPalette = if (blend?.outgoingWords == true) outgoingPalette else palette
    val tint = animateColorAsState(playerTintOf(tintPalette), tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.TINT_MS), label = "appleTint")
    val volume = rememberPlayerVolume()

    // No separate preload of the sleeve here: the page's own image asks for it at once, and a
    // preload without the image's crop was a second 2048 px bitmap (about 16 MB) under another
    // cache key that nothing ever drew.

    var panel by selectedPanel
    var showMenu by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showNerd by remember { mutableStateOf(false) }
    val lyricsOpen = panel == Panel.LYRICS
    val queueOpen = panel == Panel.QUEUE

    // The song's Canvas, in the top cover area only, never behind the credits.
    val dock = LocalFluidPlayerDock.current
    val continuity = dock?.continuousDock == true
    fun heroAlpha() = dock?.heroOpacity(state.fallbackCoverUrl) ?: 1f
    val canvas = rememberPlayerCanvas(state, panel == Panel.NONE)
    val canvasOpen = canvas.open
    LaunchedEffect(Unit) { com.music.spotui.di.SongPlayer.refreshLikedIfStale() }
    // The same in-place spring and panel reveal as the Original player. The cover and credits
    // keep their own composition, and the bottom controls are never behind a panel.
    val collapse = rememberPlayerPanelCollapse(panel) { panel = Panel.NONE }
    val sheetDrag = if (panel == Panel.NONE) Modifier.dragToClose() else Modifier
    val statusBar = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    BoxWithConstraints(modifier.fillMaxSize().then(sheetDrag)) {
        // The normal 64 + 92 + 64 dp transport and both gutters need 268 dp. Without
        // a compact treatment Row clips Next first, and the fixed bottom spacer leaves a
        // strip of cover on short windows. Never change these dimensions as a pane moves.
        val compact = maxHeight < 600.dp || maxWidth < 268.dp
        val gutter = if (maxWidth < 280.dp) 14.dp else PLAYER_GUTTER
        val extendedArt = true
        // The artwork and title share an anchor; the compact screen/font-size limit below still
        // reserves the title's room when the screen is short.
        val expandedHeight = maxHeight * (APPLE_COVER_SHARE - 0.018f) + if (extendedArt) 12.dp else 0.dp
        AppleCoverBackground(
            palette, sleeveUrl, Modifier.fillMaxSize().then(
                if (continuity) Modifier.graphicsLayer { alpha = dock?.backgroundOpacity() ?: 1f } else Modifier,
            ),
            coverShare = expandedHeight / maxHeight.coerceAtLeast(1.dp),
        )
        CompositionLocalProvider(LocalPlayerTint provides tint) {
            Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    // Reserve the compact header's actual scaled text room at larger system
                    // font sizes. Keep its approved dimensions at the standard font scale.
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val headerHeight = with(density) {
                        if (fontScale <= 1f) ORIGINAL_HEADER_HEIGHT
                        else maxOf(ORIGINAL_HEADER_HEIGHT, 22.sp.toDp() * 2 + 14.sp.toDp() + 4.dp)
                    }
                    val fullArtHeight = minOf(expandedHeight, (maxHeight - headerHeight).coerceAtLeast(1.dp))
                    val headerTop = statusBar + ORIGINAL_DISMISS_STRIP + ORIGINAL_ART_BOX_TOP_PAD
                    val contentWidth = minOf((maxWidth - gutter * 2).coerceAtLeast(1.dp), PLAYER_MAX_WIDTH)
                    val left = (maxWidth - contentWidth) / 2
                    fun p() = collapse.value.coerceIn(0f, 1f)
                    val scrolls by remember(collapse) { derivedStateOf { collapse.value < 0.01f } }

                    // The panel replaces only the middle of the same player, below the compact header.
                    PlayerPanelTransition(
                        targetState = panel,
                        modifier = Modifier.fillMaxSize()
                            .padding(top = headerTop + headerHeight)
                            .graphicsLayer { alpha = ((p() - 0.6f) / 0.4f).coerceIn(0f, 1f) },
                        label = "fullBleedInlinePanel",
                    ) { shown ->
                        // Both lists already own a 20 dp gutter. Do not double it on small windows.
                        val side = if (maxWidth < 320.dp) 0.dp else left
                        val inset = PaddingValues(start = side, end = side, top = 12.dp, bottom = 12.dp)
                        val shade = remember(tintPalette) { inlinePlayerPlateShade(artLuminance(tintPalette)) }
                        CompositionLocalProvider(LocalInlinePlayerPlate provides shade) {
                            when (shown) {
                                Panel.LYRICS -> ImmersiveLyricsPanel(Modifier.fillMaxSize().testTag("fullBleedInlineLyrics"), inset, blend = state.blend)
                                Panel.QUEUE -> ImmersiveQueuePanel(Modifier.fillMaxSize().testTag("fullBleedInlineQueue"), inset, state, actions)
                                else -> Box(Modifier.fillMaxSize())
                            }
                        }
                    }

                    Box(
                        Modifier
                            .offset {
                                IntOffset(
                                    lerp(0.dp, left, p()).roundToPx(),
                                    lerp(0.dp, headerTop, p()).roundToPx(),
                                )
                            }
                            .layout { measurable, constraints ->
                                val width = lerp(maxWidth, ORIGINAL_THUMB_SIZE, p()).roundToPx().coerceIn(1, constraints.maxWidth.coerceAtLeast(1))
                                val height = lerp(fullArtHeight, ORIGINAL_THUMB_SIZE, p()).roundToPx().coerceIn(1, constraints.maxHeight.coerceAtLeast(1))
                                val artwork = measurable.measure(Constraints.fixed(width, height))
                                layout(width, height) { artwork.placeRelative(0, 0) }
                            }
                            .dockSleeve(dock, { lerp(0.dp, left, p()).toPx() }, { lerp(0.dp, headerTop, p()).toPx() })
                            .graphicsLayer {
                                clip = p() > 0f
                                shape = RoundedCornerShape(lerp(0.dp, 7.dp, p()))
                            }
                            .swipeToChangeTrack(enabled = panel == Panel.NONE, actions = actions)
                            .then(if (panel != Panel.NONE) Modifier.immersiveClickable(
                                pressedScale = 0.97f, onClick = { panel = Panel.NONE },
                            ) else Modifier),
                    ) {
                        Box(
                            Modifier.fillMaxSize().appleCoverArtworkFade(extended = extendedArt) {
                                (1f - p()) * (dock?.let { playerBlend(it.expansion(), 0.15f, 0.75f) } ?: 1f)
                            }.then(if (continuity && dock != null) Modifier.drawWithContent {
                                with(dock) { drawContinuityArtwork(state.fallbackCoverUrl) }
                                drawContent()
                            } else Modifier),
                        ) {
                            GlideImage(
                                model = sleeveUrl.takeIf { it.isNotBlank() },
                                contentDescription = stringResource(R.string.fullbleed_artwork_description),
                                contentScale = ContentScale.Crop,
                                transition = CrossFade,
                                loading = if (continuity) null else placeholder(R.drawable.placeholder),
                                failure = if (continuity) null else placeholder(R.drawable.placeholder),
                                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = (1f - canvasOpen.value) * heroAlpha() },
                                requestBuilderTransform = rememberPlayerCoverRequest(state, SLEEVE_DECODE_PX),
                            )
                            PlayerCanvasFrame(
                                canvas = canvas,
                                playing = PlayerSheet.open.value && state.playing && !state.buffering && panel == Panel.NONE,
                                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = canvasOpen.value * heroAlpha() },
                            )
                            com.music.spotui.ui.components.SongBlendCover(
                                state.blend,
                                Modifier.fillMaxSize().then(if (continuity) Modifier.graphicsLayer { alpha = heroAlpha() } else Modifier),
                            ) { it.override(COVER_DECODE_PX) }
                        }
                        if (Immersive.light) Box(
                            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(140.dp)
                                .graphicsLayer { alpha = (1f - p()) * (dock?.controlsOpacity() ?: 1f) }
                                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.65f), Color.Transparent))),
                        )
                    }

                    Row(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    left.roundToPx(),
                                    lerp(fullArtHeight, headerTop - (ORIGINAL_HEADER_HEIGHT - ORIGINAL_THUMB_SIZE) / 2, p()).roundToPx(),
                                )
                            }
                            .width(contentWidth)
                            .layout { measurable, constraints ->
                                val start = lerp(0.dp, ORIGINAL_THUMB_SIZE + 12.dp, p()).roundToPx().coerceAtMost(constraints.maxWidth - 1).coerceAtLeast(0)
                                val title = measurable.measure(constraints.offset(horizontal = -start))
                                layout(constraints.constrainWidth(title.width + start), constraints.constrainHeight(title.height)) {
                                    title.placeRelative(start, 0)
                                }
                            }
                            .heightIn(min = headerHeight)
                            .dockCredits(dock, { left.toPx() }, {
                                lerp(fullArtHeight, headerTop - (ORIGINAL_HEADER_HEIGHT - ORIGINAL_THUMB_SIZE) / 2, p()).toPx()
                            }, panel != Panel.NONE)
                            .testTag("fullBleedTitleHeader"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OriginalPlayerCredits(
                            state = state, actions = actions, tint = tint, scrolls = scrolls, collapse = { p() },
                            onMore = if (navController != null && state.song != null) ({ showMenu = true }) else null,
                            onSource = { showQuality = true },
                            onSourceLong = { showNerd = true },
                            sourceInCredits = false,
                        )
                    }

                    // Keep the approved visual handle; make its surrounding area a named button.
                    val dismissLabel = stringResource(
                        if (panel == Panel.NONE) R.string.immersive_player_dismiss else R.string.immersive_player_return
                    )
                    // At the start the player handle sits over the old mini's tap
                    // target, but its glyph is not visible. Don't let it reverse an
                    // opening on the same coordinates when someone taps twice.
                    val dismissReady by remember(dock) {
                        derivedStateOf { (dock?.controlsOpacity() ?: 1f) >= 0.30f }
                    }
                    Box(
                        Modifier.align(Alignment.TopCenter).safeTopPadding()
                            .size(width = 72.dp, height = 48.dp)
                            .semantics { contentDescription = dismissLabel }
                            .clickable(
                                enabled = dismissReady,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                            ) { if (panel != Panel.NONE) panel = Panel.NONE else actions.close() },
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        Box(Modifier.padding(top = 8.dp).size(width = 36.dp, height = 5.dp)
                            .then(if (continuity) Modifier.graphicsLayer { alpha = dock?.controlsOpacity() ?: 1f } else Modifier)
                            .clip(CircleShape).background(Immersive.OnArtwork.copy(alpha = 0.32f)))
                    }
                }

                Column(
                    Modifier.widthIn(max = PLAYER_MAX_WIDTH + gutter * 2).fillMaxWidth()
                        .align(Alignment.CenterHorizontally).padding(horizontal = gutter)
                        .then(if (continuity) Modifier.graphicsLayer {
                            alpha = dock?.controlsOpacity() ?: 1f
                            translationY = if (panel == Panel.NONE) -(dock?.transportLift() ?: 0f) else 0f
                        } else Modifier),
                ) {
                    OriginalControlsBlock(
                        state = state, actions = actions, volume = volume, lyricsOpen = lyricsOpen, queueOpen = queueOpen,
                        showVolume = com.music.spotui.data.preferences.PlayerVolumePref.on,
                        onToggleLyrics = { panel = if (lyricsOpen) Panel.NONE else Panel.LYRICS },
                        onToggleQueue = { panel = if (queueOpen) Panel.NONE else Panel.QUEUE },
                        onOpenDevices = { showDevices = true },
                        fullBleed = true, compact = compact,
                        onSource = { showQuality = true },
                        onSourceLong = { showNerd = true },
                    )
                }
            }
        }
    }

    if (showDevices) DevicesSheet { showDevices = false }
    if (showQuality) com.music.spotui.ui.components.QualitySheet { showQuality = false }
    if (showNerd) com.music.spotui.ui.components.StatsForNerdsSheet { showNerd = false }
    val song = state.song
    if (showMenu && song != null && navController != null) {
        ImmersiveSongOptionsSheet(
            song = song, navController = navController, context = context,
            onDismiss = { showMenu = false },
            onOpenQueue = { panel = Panel.QUEUE },
            onOpenLyrics = { panel = Panel.LYRICS },
            lyricsOpen = lyricsOpen,
            nowPlaying = true,
        )
    }
}

/** The sleeve-as-page player: the cover under every control, cropped to the screen, edge to edge. */
@OptIn(ExperimentalGlideComposeApi::class, ExperimentalFoundationApi::class)
@Composable
private fun FullBleedImmersivePlayer(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    modifier: Modifier = Modifier,
    navController: NavController? = null,
    selectedPanel: androidx.compose.runtime.MutableIntState,
) {
    val context = LocalContext.current
    // The sleeve reaches every edge, both system bars included: they are painted over it while
    // this player is up, and put back by the effect when it leaves.
    com.music.spotui.ui.components.ClearSystemBars()
    // What the player's own glass refracts: the mesh, a Canvas, the sleeve and its scrims, recorded
    // apart from the controls. A surface sampling the recording it is inside of would draw itself
    // into itself, which is why the page behind is recorded on its own here.
    val sleevePage = rememberLayerBackdrop()
    val outerGlass = LocalImmersiveBackdrop.current
    val outerFrost = LocalImmersiveFrostPage.current
    val glassSampled = outerGlass != null || outerFrost != null
    val sleeveUrl = state.coverUrl
    val palette = rememberPlayerColors(state.coverUrl.takeIf { it.isNotBlank() })
    // A crossfade: the colours of the song going out, as they were when it began (the new cover's
    // own come once it is loaded, and rememberArtworkColors keeps the old ones until then).
    val blend = state.blend
    val outgoingPalette = remember(blend) { palette }
    // The tint is the words' colour: it changes with them, half way.
    val tintPalette = if (blend?.outgoingWords == true) outgoingPalette else palette
    val tint = animateColorAsState(playerTintOf(tintPalette), tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.TINT_MS), label = "playerTint")

    var panel by selectedPanel
    var showMenu by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showNerd by remember { mutableStateOf(false) }
    val lyricsOpen = panel == Panel.LYRICS
    val queueOpen = panel == Panel.QUEUE

    // 0 with the full player, 1 with the cover in the header. Read at measure, placement and draw.
    val collapse = rememberPlayerPanelCollapse(panel) { panel = Panel.NONE }
    val pauseScale = rememberPauseScale(state.playing)
    val volume = rememberPlayerVolume()

    // The song's Canvas, behind the player once its first frame is drawn. The cover opens into it:
    // the clip fades in from a little closer while the sleeve grows and fades away. The lyrics or
    // the queue close it the same way back: the clip (paused under them) fades out to the cover's
    // backdrop and the sleeve returns as the header's thumbnail, rather than a still clip showing
    // around the panel; closing the panel opens the cover into the clip again.
    val canvas = rememberPlayerCanvas(state, panel == Panel.NONE)
    val canvasOpen = canvas.open
    val canvasOn = canvas.url != null && canvas.shown && panel == Panel.NONE
    LaunchedEffect(Unit) { com.music.spotui.di.SongPlayer.refreshLikedIfStale() }

    // The wave that leaves the cover when a mix is over, over everything.
    // Not over an open panel: the lyrics or the queue drawing in and springing back with the mix
    // moved the lines being read (reported as particularly bad on the lyrics). Nor over a Canvas:
    // the clip stays full screen, so the controls sprang about over it and the wave crossed the
    // video (reported as the end of the mix bugging on a Canvas).
    val mixMotion = state.mixPulse.takeIf { panel == Panel.NONE && !canvasOn }
    BoxWithConstraints(modifier.fillMaxSize().background(Immersive.Page).mixWave(mixMotion, Immersive.OnArtwork).dragToClose()) {
        // Wider than tall (a phone on its side, a tablet), or a large portrait tablet: the cover
        // beside the controls. Very wide windows (DeX, large tablets): the lyrics and the queue
        // open in a third pane instead of over the cover.
        val window = com.music.spotui.ui.components.windowSize()
        val landscape = maxWidth > maxHeight || window.twoPane
        val sidePane = window.large && maxWidth >= SIDE_PANE_MIN_WIDTH
        Box(Modifier.fillMaxSize().then(if (glassSampled) Modifier.layerBackdrop(sleevePage) else Modifier)) {
        PlayerBackdrop(palette, outgoingPalette, blend, state.coverUrl)
        if (canvas.url != null) {
            PlayerCanvasFrame(
                canvas = canvas,
                // Still while the sheet is closed, the song paused or a panel covers it.
                playing = PlayerSheet.open.value && state.playing && !state.buffering && panel == Panel.NONE,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val o = canvasOpen.value
                    alpha = o
                    // Settles from slightly closer as it opens.
                    val s = 1f + CANVAS_OPEN_ZOOM * (1f - o)
                    scaleX = s
                    scaleY = s
                },
            )
            // The words and the controls read over any clip; darker again under an open panel.
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = canvasOpen.value * (0.55f + 0.45f * collapse.value) }
                    .background(CanvasShade),
            )
        }
        // The sleeve is the page now: cropped to the screen, under both bars, behind every
        // control. The mesh stays behind it as the fill that shows while it steps back.
        PlayerArtwork(
            state = state, sleeveUrl = sleeveUrl, actions = actions, pauseScale = pauseScale, panel = panel,
            canvasOpen = { canvasOpen.value }, collapse = { collapse.value },
            onTap = { if (panel != Panel.NONE) panel = Panel.NONE },
        )
        // The sleeve's own foot: a blurred copy of it continuing under the words, gone while the
        // Canvas is the page (the clip has a shade of its own).
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - canvasOpen.value }) {
            com.music.spotui.ui.components.ArtworkFade(state.coverUrl)
        }
        // Under an open panel the sleeve steps back: the list needs a quieter field than its art.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 0.45f * collapse.value }.background(Immersive.Scrim))
        // On the light palette the chevron over the sleeve needs a pale field: the words and
        // glyphs there are near-black, and a dark cover would swallow them.
        if (Immersive.light) Box(
            Modifier.fillMaxWidth().height(190.dp)
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.80f), Color.Transparent))),
        )
        }
        // An AutoMix mix: the content draws in with it and springs back after it, the backdrop stays.
        Box(Modifier.fillMaxSize().mixSqueeze(mixMotion)) {
        CompositionLocalProvider(
            LocalPlayerTint provides tint,
            // Everything the player draws in glass (the control plate, the share bar of the
            // lyrics, a sheet opened over it) samples what is behind it, not the player itself.
            LocalImmersiveBackdrop provides outerGlass?.let { sleevePage },
            LocalImmersiveFrostPage provides outerFrost?.let { sleevePage },
        ) {
            if (landscape) LandscapePlayer(
                state = state,
                actions = actions,
                tint = tint,
                panel = panel,
                pauseScale = pauseScale,
                volume = volume,
                onToggleLyrics = { panel = if (lyricsOpen) Panel.NONE else Panel.LYRICS },
                onToggleQueue = { panel = if (queueOpen) Panel.NONE else Panel.QUEUE },
                onOpenDevices = { showDevices = true },
                onMore = if (navController != null && state.song != null) ({ showMenu = true }) else null,
                onSource = { showQuality = true },
                onSourceLong = { showNerd = true },
                sidePane = sidePane,
                onDismissPanel = { panel = Panel.NONE },
            ) else Column(Modifier.fillMaxSize().navigationBarsPadding()) {
                // No handle and no bar over the sleeve: the artwork and the credits are what the
                // finger pulls, and the chevron at the top is the way out.
                Box(Modifier.fillMaxWidth().safeTopPadding().height(CLOSE_STRIP_HEIGHT)) { PlayerCloseChevron { actions.close() } }

                // Everything between the top and the controls: the credits sit over the
                // sleeve's foot while the player is whole, and become the header of an open panel.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val contentWidth = minOf(maxWidth - PLAYER_GUTTER * 2, PLAYER_MAX_WIDTH)
                    val left = (maxWidth - contentWidth) / 2
                    // Functions of the collapse, called at placement and draw: composition never reads them.
                    fun p() = collapse.value
                    // The credits' measured height: a wrapped title makes the block taller, and it
                    // still has to hang from the sleeve's foot (or head the panel, when collapsed).
                    var creditsHeight by remember { mutableStateOf(HEADER_HEIGHT) }
                    fun creditsTop(): Dp = (maxHeight - creditsHeight - 8.dp) * (1f - p())
                    // The credits only crawl while they are the screen: over a list they would pull the eye.
                    val scrolls by remember(collapse) { derivedStateOf { collapse.value < 0.01f } }

                    // ---- The panel, under the header ----
                    val panelAlpha = { ((p() - 0.6f) / 0.4f).coerceIn(0f, 1f) }
                    PlayerPanelTransition(
                        targetState = panel,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = HEADER_HEIGHT + 8.dp)
                            .graphicsLayer { alpha = panelAlpha() },
                        label = "playerPanel",
                    ) { shown ->
                        val inset = PaddingValues(start = left, end = left, top = 12.dp, bottom = 12.dp)
                        when (shown) {
                            Panel.LYRICS -> ImmersiveLyricsPanel(Modifier.fillMaxSize(), inset, blend = state.blend)
                            Panel.QUEUE -> ImmersiveQueuePanel(Modifier.fillMaxSize(), inset, state, actions)
                            else -> Box(Modifier.fillMaxSize())
                        }
                    }

                    // ---- Title + round glyphs, over the sleeve ----
                    Row(
                        modifier = Modifier
                            .offset { IntOffset(left.roundToPx(), creditsTop().roundToPx()) }
                            .width(contentWidth)
                            .heightIn(min = HEADER_HEIGHT)
                            .onSizeChanged { creditsHeight = with(density) { it.height.toDp() } }
                            .dragToClose(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlayerCredits(
                            state = state, actions = actions, tint = tint, scrolls = scrolls, collapse = { p() },
                            onMore = if (navController != null && state.song != null) ({ showMenu = true }) else null,
                            onSource = { showQuality = true },
                            onSourceLong = { showNerd = true },
                        )
                    }
                }

                // ---- Bottom: scrubber, transport, volume, toggles ----
                // One block, measured at its natural height and pinned to the foot of the player.
                Column(
                    modifier = Modifier
                        .widthIn(max = PLAYER_MAX_WIDTH + PLAYER_GUTTER * 2)
                        .fillMaxWidth()
                        .padding(horizontal = PLAYER_GUTTER)
                        .align(Alignment.CenterHorizontally),
                ) {
                    PlayerControlsBlock(
                        state = state, actions = actions, volume = volume, lyricsOpen = lyricsOpen, queueOpen = queueOpen,
                        showVolume = com.music.spotui.data.preferences.PlayerVolumePref.on,
                        // Lyrics and the queue are two things to show in one place: opening one closes the other.
                        onToggleLyrics = { panel = if (lyricsOpen) Panel.NONE else Panel.LYRICS },
                        onToggleQueue = { panel = if (queueOpen) Panel.NONE else Panel.QUEUE },
                        onOpenDevices = { showDevices = true },
                    )
                }
            }
        }
        }
    }

    if (showDevices) DevicesSheet { showDevices = false }
    if (showQuality) com.music.spotui.ui.components.QualitySheet { showQuality = false }
    if (showNerd) com.music.spotui.ui.components.StatsForNerdsSheet { showNerd = false }
    val song = state.song
    if (showMenu && song != null && navController != null) {
        ImmersiveSongOptionsSheet(
            song = song,
            navController = navController,
            context = context,
            onDismiss = { showMenu = false },
            nowPlaying = true,
            onOpenQueue = { panel = Panel.QUEUE },
            // Where the lyrics and queue buttons lead once they are turned off in Settings.
            onOpenLyrics = { panel = Panel.LYRICS },
            lyricsOpen = lyricsOpen,
        )
    }
}

/** Keep the standard tint until a sleeve becomes bright enough to wash out its glyphs. */
internal fun inlinePlayerPlateShade(peak: Float): Float =
    ((peak - .68f) / .12f).coerceIn(0f, 1f) * .36f +
        ((peak - .80f) / .20f).coerceIn(0f, 1f) * .20f

/** The sleeve's brightest sampled colour (0..1): how much scrim its words need over it. */
private fun artLuminance(palette: MeshPalette): Float =
    palette.colors.maxOfOrNull { it.luminance() } ?: 0.5f

/**
 * The sleeve as the page itself: cropped to the screen, with no card and no rounding, running
 * under both system bars. It steps back while the song is paused and opens into the Canvas, as
 * the inset sleeve did; a swipe along it changes track and a tap closes an open panel.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun PlayerArtwork(
    state: ImmersivePlayerState,
    /** The sleeve to draw, at the largest size found for the recording (see rememberSleeveUrl). */
    sleeveUrl: String,
    actions: ImmersivePlayerActions,
    pauseScale: State<Float>,
    panel: Int,
    canvasOpen: () -> Float,
    collapse: () -> Float,
    onTap: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                // With a Canvas the sleeve opens into the clip: it grows and fades as the clip
                // comes in. The pause's step back is given up while a panel is up.
                val opened = canvasOpen() * (1f - collapse())
                val beat = 1f + MIX_BEAT_GROW * (state.mixPulse?.level() ?: 0f) * (1f - collapse())
                val scale = (pauseScale.value + (1f - pauseScale.value) * collapse()) *
                    (1f + CANVAS_COVER_GROW * opened) * beat
                scaleX = scale
                scaleY = scale
                alpha = 1f - opened
            }
            .background(Immersive.Page)
            .dragToClose()
            .swipeToChangeTrack(enabled = panel == Panel.NONE, actions = actions)
            .then(if (panel != Panel.NONE) Modifier.playerDismissAction(true, onTap) else Modifier),
    ) {
        GlideImage(
            model = sleeveUrl.takeIf { it.isNotBlank() },
            contentDescription = if (panel == Panel.NONE) stringResource(R.string.fullbleed_artwork_description) else null,
            contentScale = ContentScale.Crop,
            transition = CrossFade,
            loading = placeholder(R.drawable.placeholder),
            failure = placeholder(R.drawable.placeholder),
            modifier = Modifier.fillMaxSize(),
            // The sleeve is the page: decoded at the size the sleeve is (the palette keeps its own
            // small copy), so a cover found larger than Spotify's 640 is drawn sharp.
            requestBuilderTransform = rememberPlayerCoverRequest(state, SLEEVE_DECODE_PX),
        )
        SongBlendCover(state.blend, Modifier.fillMaxSize()) { it.override(COVER_DECODE_PX) }
    }
}

/** The cover opening into the Canvas, and the clip's fade in. */
private const val CANVAS_OPEN_MS = 720/** How much closer the clip starts as it opens. */
private const val CANVAS_OPEN_ZOOM = 0.08f
/** How much the sleeve grows as it opens into the clip. */
private const val CANVAS_COVER_GROW = 0.12f
/** Over a Canvas: the handle and the credits at the top, the controls at the foot. */
private val CanvasShade: Brush get() = Brush.verticalGradient(
    listOf(Immersive.Scrim.copy(alpha = 0.45f), Immersive.Scrim.copy(alpha = 0.05f), Immersive.Scrim.copy(alpha = 0.35f), Immersive.Scrim.copy(alpha = 0.8f)),
)

/** A new track, decoder, or surface starts on the poster, not STATE_READY from a prior view. */
private class PlayerCanvas(val url: String?) {
    var shown by mutableStateOf(false)
    val open = androidx.compose.animation.core.Animatable(0f)
}

@Composable
private fun PlayerCanvasFrame(canvas: PlayerCanvas, playing: Boolean, modifier: Modifier) {
    val url = canvas.url ?: return
    androidx.compose.runtime.key(canvas) {
        com.music.spotui.ui.screens.CanvasVideo(
            url = url,
            onFirstFrame = { canvas.shown = true },
            playing = playing,
            modifier = modifier,
        )
    }
}

/**
 * Keep the paused surface only through its exit fade. A skip behind lyrics or queue must
 * neither resolve a new clip nor prepare its decoder. A lifecycle stop invalidates the old
 * surface immediately, before the shared player's release can cause a background rebind.
 */
@Composable
private fun rememberPlayerCanvas(state: ImmersivePlayerState, unobscured: Boolean): PlayerCanvas {
    val context = LocalContext.current
    val lifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val energy by app.myspoti.power.EnergySettings.state.collectAsStateWithLifecycle()
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    val trackId = state.trackId
    val allowed = !reduce && !state.adPlaying && trackId.isNotBlank() &&
        lifecycle.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
        energy.policy.allowCanvas && !com.music.spotui.data.DataSaver.active &&
        !(com.music.spotui.data.DataSaver.metered && com.music.spotui.data.preferences.isCanvasWifiOnly(context))
    if (!allowed) return remember { PlayerCanvas(null) }
    val generation = com.music.spotui.ui.components.CanvasPlayer.generation
    val visible = unobscured && PlayerSheet.open.value
    var retained by remember(trackId, generation) { mutableStateOf<String?>(null) }
    val url = if (visible) {
        val vm: com.music.spotui.ui.viewmodel.PlayerViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
        androidx.compose.runtime.DisposableEffect(vm) {
            onDispose { vm.loadCanvas("", allowFetch = false) }
        }
        LaunchedEffect(vm, trackId, state.buffering) { vm.loadCanvas(trackId, allowFetch = !state.buffering) }
        val current = vm.canvasState.value
        val known = remember(trackId) { com.music.spotui.di.Graph.api.knownCanvas(trackId)?.getOrNull() }
        if (current.trackId == trackId) current.url else known
    } else retained
    val canvas = remember(trackId, generation, url) { PlayerCanvas(url) }
    LaunchedEffect(canvas, visible, canvas.shown) {
        if (visible) retained = url
        val target = if (visible && canvas.shown) 1f else 0f
        val left = kotlin.math.abs(target - canvas.open.value)
        val ms = if (visible) CANVAS_OPEN_MS else PANEL_TRAVEL_MS
        if (left > 0f) canvas.open.animateTo(target, tween((ms * left).toInt(), easing = FastOutSlowInEasing))
        if (!visible) retained = null
    }
    return canvas
}

/**
 * The mesh behind the player. During a crossfade its colours go from [outgoing] to [palette] with
 * the fade's progress, read at draw time rather than recomposing the player or its backdrop.
 */
@Composable
internal fun PlayerBackdrop(palette: MeshPalette, outgoing: MeshPalette, blend: SongBlend?, trackKey: String) {
    BackdropGround(palette = palette, outgoing = outgoing, blend = blend, trackKey = trackKey)
}

/**
 * The credits row of the player: title (with its explicit badge), artist and the source line,
 * then the like glyph and, when [onMore] is given, the more glyph. [collapse] is the cover's
 * travel to the header (0 whole, 1 collapsed); the credits shrink with it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.PlayerCredits(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    tint: State<Color>,
    scrolls: Boolean,
    collapse: () -> Float,
    onMore: (() -> Unit)?,
    onSource: () -> Unit,
    onSourceLong: () -> Unit = {},
) {
    // The header is a fixed HEADER_HEIGHT: the three lines are set tighter, so none is
    // clipped at the bottom. The source line's room is kept from the start (it is only known
    // a moment after the song starts), so its arrival fades in below the title and artist
    // instead of moving them.
    var showLossless by remember { mutableStateOf(false) }
    val sourceShown = com.music.spotui.data.preferences.PlayerSourceLinePref.shown
    val sourceLabel = if (sourceShown && !state.adPlaying) playerQualityCaption(state) else ""
    val hasSource = sourceLabel.isNotBlank() && !state.adPlaying
    val sourceAlpha by animateFloatAsState(if (hasSource) 1f else 0f, tween(250), label = "sourceLine")
    val lineH = if (state.adPlaying) 24.sp else 22.sp
    Column(
        Modifier
            .weight(1f)
            // Measured at its own height and centred on the header's: held to HEADER_HEIGHT, the
            // source line was cut at the bottom with a larger font (reported twice).
            .wrapContentHeight(unbounded = true)
            // Scaling the already measured type is a draw-only operation.
            .graphicsLayer {
                val scale = 1f - 0.2f * collapse()
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
                // A crossfade: the outgoing song's words fade out, the new one's in, once.
                alpha = state.blend?.wordsAlpha() ?: 1f
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (state.adPlaying) stringResource(R.string.immersive_player_ad) else state.title,
                style = Immersive.Title.copy(fontSize = 22.sp, lineHeight = lineH),
                // Whole, over the sleeve, a long title wraps to two lines; in the panel's header
                // there is no room for that, so it crawls instead.
                maxLines = if (scrolls) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    // The marquee inside the tap target: scrolling leaves the target as it was.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { actions.openAlbum() }
                    .titleMarquee(enabled = !scrolls, iterations = Int.MAX_VALUE),
            )
            if (state.explicit && !state.adPlaying) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(16.dp).clip(RoundedCornerShape(3.dp)).then(tintBackground(0.5f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.explicit_badge),
                        style = Immersive.Caption.copy(fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold),
                        color = Immersive.OnPlayerTint,
                    )
                }
            }
            if (!state.adPlaying && state.blend == null) LosslessBadge(onClick = { showLossless = true })
        }
        if (showLossless) LosslessSheet(onDismiss = { showLossless = false })
        if (!state.adPlaying) {
            // The sleeve keeps a slightly brighter link than its separators; isolate the link
            // colour read so it cannot recompose the title, source badge, or credit layout.
            SleeveArtistCredit(state, actions, tint, lineH, scrolls = !scrolls)
        }
        // What the sound is when Myspoti's own player plays it (an extension's stream, a
        // download); a tap opens what plays and its quality. Same state as the Classic player.
        if (!state.adPlaying && sourceShown) Text(
            text = sourceLabel.ifEmpty { " " },
            style = Immersive.Caption.copy(lineHeight = 14.sp),
            color = ColorProducer { tint.value.copy(alpha = 0.6f) },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .graphicsLayer { alpha = sourceAlpha }
                .then(
                    if (hasSource) Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        role = Role.Button, onClickLabel = stringResource(R.string.quality_sheet_title),
                        onLongClick = onSourceLong, onClick = onSource,
                    )
                    else Modifier,
                ),
        )
    }
    Spacer(Modifier.width(4.dp))
    // Beside the credits rather than at the foot: liking is about this song.
    if (!state.adPlaying) StarAction(liked = state.liked, onClick = actions.toggleLike)
    if (onMore != null) Icon(
        imageVector = Icons.Rounded.MoreHoriz,
        contentDescription = stringResource(R.string.immersive_player_more),
        tint = Immersive.OnArtwork,
        modifier = Modifier
            .size(39.dp)
            .clip(CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onMore() }
            .padding(7.dp),
    )
}

/** The legacy sleeve's links and separators use distinct alphas, so only this line reads the link tint in composition. */
@Composable
private fun SleeveArtistCredit(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    tint: State<Color>,
    lineHeight: androidx.compose.ui.unit.TextUnit,
    scrolls: Boolean,
) {
    val credit = com.music.spotui.ui.components.rememberArtistCredit(
        state.trackId, state.artist, tint.value.copy(alpha = 0.75f),
    ) { a -> actions.openArtistRef(a) }
    val plain = remember(state.artist) { androidx.compose.ui.text.AnnotatedString(state.artist) }
    Text(
        text = credit ?: plain,
        style = Immersive.Title.copy(fontSize = 20.sp, lineHeight = lineHeight, fontWeight = FontWeight.W500),
        color = ColorProducer { tint.value.copy(alpha = 0.72f) },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { actions.openArtist() }
            .titleMarquee(enabled = scrolls, iterations = Int.MAX_VALUE),
    )
}

/**
 * The landscape layout: the cover on the left (the lyrics or the queue take its place when they
 * are up), on the right the credits, the scrubber, every transport control and the bottom row.
 * The right side scrolls if a small window cannot hold it, so no control is out of reach.
 */
@Composable
private fun Modifier.playerDismissAction(panelOpen: Boolean, onClick: () -> Unit): Modifier {
    val label = stringResource(if (panelOpen) R.string.immersive_player_return else R.string.immersive_player_dismiss)
    return semantics { contentDescription = label }
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
            role = Role.Button, onClick = onClick)
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun LandscapePlayer(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    tint: State<Color>,
    panel: Int,
    pauseScale: State<Float>,
    volume: PlayerVolume,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    onOpenDevices: () -> Unit,
    onMore: (() -> Unit)?,
    onSource: () -> Unit,
    onSourceLong: () -> Unit = {},
    sidePane: Boolean = false,
    onDismissPanel: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().safeTopPadding().navigationBarsPadding()) {
        // The handle: always hands its drags to the sheet.
        Box(
            Modifier.fillMaxWidth().height(DISMISS_STRIP_HEIGHT).dragToClose()
                .playerDismissAction(panel != Panel.NONE) { if (panel != Panel.NONE) onDismissPanel() else actions.close() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.width(36.dp).height(5.dp).clip(CircleShape).then(tintBackground(0.35f)))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // A phone on its side has room for the sleeve and one column beside it: the lyrics or the
            // queue take the controls' column and the sleeve stays where it is, rather than the two
            // swapping places. Very short windows (a split screen) keep the swap: there is no width
            // there for a sleeve and a panel at once.
            val beside = !sidePane && panel != Panel.NONE &&
                maxWidth >= BESIDE_PANE_MIN_WIDTH && maxHeight >= BESIDE_PANE_MIN_HEIGHT
            Row(
                Modifier.fillMaxSize().padding(start = PLAYER_GUTTER, end = PLAYER_GUTTER, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(PLAYER_GUTTER),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    // With a side pane, or a panel beside it, the cover stays.
                    PlayerPanelTransition(targetState = if (sidePane || beside) Panel.NONE else panel, modifier = Modifier.fillMaxSize(), label = "playerLandscapePanel") { shown ->
                        when (shown) {
                            Panel.LYRICS -> ImmersiveLyricsPanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp), blend = state.blend)
                            Panel.QUEUE -> ImmersiveQueuePanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp), state, actions)
                            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier
                                        // The sleeve fills its half of a window on its side, edge to
                                        // edge: no card on a backdrop, nothing to crop it round.
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            // The pause step back, as in the portrait layout, and the mix's beat.
                                            val beat = 1f + MIX_BEAT_GROW * (state.mixPulse?.level() ?: 0f)
                                            scaleX = pauseScale.value * beat
                                            scaleY = pauseScale.value * beat
                                        }
                                        .dragToClose()
                                        .swipeToChangeTrack(enabled = true, actions = actions)
                                        // A panel open beside the sleeve has no glyph of its own to
                                        // close it: a tap on the sleeve does what the portrait's does.
                                        .then(if (panel != Panel.NONE) Modifier.playerDismissAction(true, onDismissPanel) else Modifier),
                                ) {
                                    GlideImage(
                                        model = state.coverUrl.takeIf { it.isNotBlank() },
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        transition = CrossFade,
                                        loading = placeholder(R.drawable.placeholder),
                                        failure = placeholder(R.drawable.placeholder),
                                        modifier = Modifier.fillMaxSize(),
                                        requestBuilderTransform = CoverRequest,
                                    )
                                    SongBlendCover(state.blend, Modifier.fillMaxSize()) { it.override(COVER_DECODE_PX) }
                                }
                            }
                        }
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    // The volume bar is the first thing to go when the window is low: the hardware keys do it too.
                    val compact = maxHeight < 350.dp
                    val showVolume = !compact && com.music.spotui.data.preferences.PlayerVolumePref.on &&
                        maxHeight >= LANDSCAPE_VOLUME_MIN_HEIGHT
                    PlayerPanelTransition(targetState = if (beside) panel else Panel.NONE, modifier = Modifier.fillMaxSize(), label = "playerBesidePanel") { shown ->
                        when (shown) {
                            Panel.LYRICS -> ImmersiveLyricsPanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp), blend = state.blend)
                            Panel.QUEUE -> ImmersiveQueuePanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp), state, actions)
                            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                val controls: @Composable () -> Unit = {
                                    Row(Modifier.fillMaxWidth().heightIn(min = HEADER_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
                                        PlayerCredits(state, actions, tint, scrolls = true, collapse = { 0f },
                                            onMore = onMore, onSource = onSource, onSourceLong = onSourceLong)
                                    }
                                    Spacer(Modifier.height(if (compact) 2.dp else 8.dp))
                                    PlayerControlsBlock(
                                        state = state, actions = actions, volume = volume,
                                        lyricsOpen = panel == Panel.LYRICS, queueOpen = panel == Panel.QUEUE, showVolume = showVolume,
                                        onToggleLyrics = onToggleLyrics, onToggleQueue = onToggleQueue, onOpenDevices = onOpenDevices,
                                        compact = compact, showFooter = !compact, showTransport = !compact,
                                    )
                                }
                                if (compact) Column(Modifier.widthIn(max = PLAYER_MAX_WIDTH).fillMaxWidth().fillMaxHeight()) {
                                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                                        controls()
                                    }
                                    PlayerControlsTransport(state, actions, compact = true)
                                    PlayerControlsFooter(volume, panel == Panel.LYRICS, panel == Panel.QUEUE,
                                        onToggleLyrics, onToggleQueue, onOpenDevices, compact = true)
                                } else Column(Modifier.widthIn(max = PLAYER_MAX_WIDTH).verticalScroll(rememberScrollState())) {
                                    controls()
                                }
                            }
                        }
                    }
                }
                if (sidePane && panel != Panel.NONE) Box(Modifier.weight(1.1f).fillMaxHeight()) {
                    PlayerPanelTransition(targetState = panel, modifier = Modifier.fillMaxSize(), label = "playerSidePane") { shown ->
                        when (shown) {
                            Panel.LYRICS -> ImmersiveLyricsPanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp), blend = state.blend)
                            Panel.QUEUE -> ImmersiveQueuePanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp), state, actions)
                            else -> Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
            }
    }
}

/** A window at least this wide shows the lyrics and the queue beside the cover and the controls. */
private val SIDE_PANE_MIN_WIDTH = 1100.dp

/** A window at least this wide, and this tall, puts the lyrics or the queue beside the sleeve on its side. */
private val BESIDE_PANE_MIN_WIDTH = 520.dp
private val BESIDE_PANE_MIN_HEIGHT = 300.dp

/** The right-hand column needs about this much height to show the volume bar as well. */
private val LANDSCAPE_VOLUME_MIN_HEIGHT = 400.dp

/*
 * The Original player of this look (Settings > Display, Player style > Original): the card the
 * look opened with before 2.9 — the cover on the mesh backdrop with its rounded corners and its
 * shadow, the credits under it, the controls on the glass plate, and the compact row of shuffle,
 * repeat, lyrics, devices and queue at the foot.
 */
private val ORIGINAL_THUMB_SIZE = 54.dp
private val ORIGINAL_HEADER_HEIGHT = 60.dp
// Covers.large is 640px: the cover is always decoded at that, whatever size the box has right now.
private const val ORIGINAL_COVER_DECODE_PX = 640
private fun originalCoverSize(state: ImmersivePlayerState): Int =
    if (state.fallbackCoverUrl.isNotBlank() && state.fallbackCoverUrl != state.coverUrl) 1080
    else ORIGINAL_COVER_DECODE_PX
private val ORIGINAL_ART_TITLE_GAP = 20.dp
private val ORIGINAL_ART_BOX_TOP_PAD = 8.dp
private val ORIGINAL_DISMISS_STRIP = 32.dp

/** The player's side margin. Scrollable panels reach back across it. */
internal val ORIGINAL_PLAYER_GUTTER = 30.dp

/** How much of the player's page the Cover ground's artwork takes: a crop across its top. */
private const val ORIGINAL_COVER_ART_SHARE = 0.56f

/** The same share in the Apple arrangement (the sleeve has the whole weighted box there). */
private const val COVER_ART_SHARE = 0.62f

private val OriginalArtCorner = RoundedCornerShape(8.dp)
/** How much bigger the cover is on an AutoMix beat (the player draws in around it meanwhile). */
private const val ORIGINAL_MIX_BEAT_GROW = 0.025f

/** What the middle of the player shows. */
private object OriginalPanel {
    const val NONE = 0
    const val LYRICS = 1
    const val QUEUE = 2
}

/**
 * The sheet the player sits in, as the player sees it: dragged down from the top of the player
 * (the handle, the artwork, the credits) it follows the finger, and lets go with its speed.
 */

private val ORIGINAL_TRACK_SWIPE_THRESHOLD = 72.dp

/**
 * A swipe along the cover changes track, as on the mini player: to the left the next song, to the
 * right the previous one, past [ORIGINAL_TRACK_SWIPE_THRESHOLD]. Only a mostly sideways move is taken (and
 * consumed); a vertical one is left untouched for [dragToClose] and a tap for the cover's click.
 * Off while [enabled] is false (the cover is the header's thumbnail under an open panel).
 */
@Composable
private fun Modifier.originalSwipeToChangeTrack(enabled: Boolean, actions: ImmersivePlayerActions): Modifier {
    val on by rememberUpdatedState(enabled)
    val current by rememberUpdatedState(actions)
    return pointerInput(Unit) {
        val threshold = ORIGINAL_TRACK_SWIPE_THRESHOLD.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!on) return@awaitEachGesture
            val slopped = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                val moved = change.position - down.position
                if (abs(moved.x) > abs(moved.y)) change.consume()
            } ?: return@awaitEachGesture
            var dragged = (slopped.position - down.position).x
            val finished = drag(slopped.id) { change ->
                dragged += change.positionChange().x
                change.consume()
            }
            if (!finished) return@awaitEachGesture
            when {
                dragged <= -threshold -> current.next()
                dragged >= threshold -> current.previous()
            }
        }
    }
}

/**
 * The Immersive look's player: the cover's colours drifting behind a large cover, the credits,
 * a scrubber, the transport, the volume and a row of lyrics, devices and queue.
 *
 * Opening the lyrics or the queue moves the cover up into a small header with the credits beside
 * it; [ImmersiveLyricsPanel] or [ImmersiveQueuePanel] takes the middle and the controls below
 * stay where they are. [navController] is for the "more" sheet (artist, album, playlists…):
 * without it the button is not shown.
 */
@OptIn(ExperimentalGlideComposeApi::class, ExperimentalFoundationApi::class)
@Composable
fun OriginalImmersivePlayer(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    modifier: Modifier = Modifier,
    navController: NavController? = null,
) {
    val context = LocalContext.current
    val cover = state.coverUrl.takeIf { it.isNotBlank() }
    val palette = if (Spotless13LookPref.on) rememberArtworkColors(cover) else rememberPlayerColors(cover)
    // A crossfade: the colours of the song going out, as they were when it began (the new cover's
    // own come once it is loaded, and rememberArtworkColors keeps the old ones until then).
    val blend = state.blend
    val outgoingPalette = remember(blend) { palette }
    // The tint is the words' colour: it changes with them, half way.
    val tintPalette = if (blend?.outgoingWords == true) outgoingPalette else palette
    val tint = animateColorAsState(playerTintOf(tintPalette), tween(com.music.spotui.ui.immersive.motion.ImmersiveMotion.TINT_MS), label = "playerTint")

    var panel by rememberSaveable { mutableIntStateOf(OriginalPanel.NONE) }
    var showMenu by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showNerd by remember { mutableStateOf(false) }
    val lyricsOpen = panel == OriginalPanel.LYRICS
    val queueOpen = panel == OriginalPanel.QUEUE
    // "Cover": the sleeve is a full-width crop of the page rather than a card (see the layout below).
    // 10.4.1: always false here. The Settings row that set Player background is gone, but a phone
    // that had Cover stored still carries that value, and it used to turn this restored Original
    // into the cover crop variant. Original is the 10.3.2 card player, so the stored value is
    // ignored in this player. The pref itself is left alone, so Classic, which this release does
    // not touch, keeps reading it as it did in 10.4.0.
    val coverPage = false

    // 0 with the full player, 1 with the cover in the header. Read at measure, placement and draw.
    val collapse = rememberPlayerPanelCollapse(panel) { panel = OriginalPanel.NONE }
    val pauseScale = rememberPauseScale(state.playing)
    val volume = rememberPlayerVolume()

    // The song's Canvas, behind the player once its first frame is drawn. The cover opens into it:
    // the clip fades in from a little closer while the sleeve grows and fades away. The lyrics or
    // the queue close it the same way back: the clip (paused under them) fades out to the cover's
    // backdrop and the sleeve returns as the header's thumbnail, rather than a still clip showing
    // around the panel; closing the panel opens the cover into the clip again.
    val canvas = rememberPlayerCanvas(state, panel == OriginalPanel.NONE)
    val canvasOpen = canvas.open
    val canvasOn = canvas.url != null && canvas.shown && panel == OriginalPanel.NONE
    LaunchedEffect(Unit) { com.music.spotui.di.SongPlayer.refreshLikedIfStale() }

    // The wave that leaves the cover when a mix is over, over everything.
    // Not over an open panel: the lyrics or the queue drawing in and springing back with the mix
    // moved the lines being read (reported as particularly bad on the lyrics). Nor over a Canvas:
    // the clip stays full screen, so the controls sprang about over it and the wave crossed the
    // video (reported as the end of the mix bugging on a Canvas).
    val mixMotion = state.mixPulse.takeIf { panel == OriginalPanel.NONE && !canvasOn }
    BoxWithConstraints(modifier.fillMaxSize().background(Immersive.Page).mixWave(mixMotion, Immersive.OnArtwork).dragToClose()) {
        // Wider than tall (a phone on its side, a tablet), or a large portrait tablet: the cover
        // beside the controls. Very wide windows (DeX, large tablets): the lyrics and the queue
        // open in a third pane instead of over the cover.
        val window = com.music.spotui.ui.components.windowSize()
        val landscape = maxWidth > maxHeight || window.twoPane
        val sidePane = window.large && maxWidth >= ORIGINAL_SIDE_PANE_MIN_WIDTH
        OriginalPlayerBackdrop(palette, outgoingPalette, blend, state.coverUrl)
        // The mesh is tuned to carry white words; in the light appearance it is washed pale so the
        // near-black credits and controls can read on it. A full-bleed sleeve is a picture, and
        // washing it white would erase exactly what the Cover ground is for. The coverPage here
        // is the local false above, never the stored Player background value, see above.
        if (Immersive.light && !coverPage) {
            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.72f)))
        }
        if (canvas.url != null) {
            PlayerCanvasFrame(
                canvas = canvas,
                // Still while the sheet is closed, the song paused or a panel covers it.
                playing = PlayerSheet.open.value && state.playing && !state.buffering && panel == OriginalPanel.NONE,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val o = canvasOpen.value
                    alpha = o
                    // Settles from slightly closer as it opens.
                    val s = 1f + ORIGINAL_CANVAS_OPEN_ZOOM * (1f - o)
                    scaleX = s
                    scaleY = s
                },
            )
            // The words and the controls read over any clip; darker again under an open panel.
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = canvasOpen.value * (0.55f + 0.45f * collapse.value) }
                    .background(OriginalCanvasShade),
            )
        }
        // An AutoMix mix: the content draws in with it and springs back after it, the backdrop stays.
        Box(Modifier.fillMaxSize().mixSqueeze(mixMotion)) {
        CompositionLocalProvider(LocalPlayerTint provides tint) {
            if (landscape) OriginalLandscapePlayer(
                state = state,
                actions = actions,
                tint = tint,
                panel = panel,
                pauseScale = pauseScale,
                volume = volume,
                onToggleLyrics = { panel = if (lyricsOpen) OriginalPanel.NONE else OriginalPanel.LYRICS },
                onToggleQueue = { panel = if (queueOpen) OriginalPanel.NONE else OriginalPanel.QUEUE },
                onOpenDevices = { showDevices = true },
                onMore = if (navController != null && state.song != null) ({ showMenu = true }) else null,
                onSource = { showQuality = true },
                onSourceLong = { showNerd = true },
                sidePane = sidePane,
                onDismissPanel = { panel = OriginalPanel.NONE },
            ) else Column(Modifier.fillMaxSize().safeTopPadding().navigationBarsPadding()) {
                // The handle: always hands its drags to the sheet.
                Box(
                    Modifier.fillMaxWidth().height(ORIGINAL_DISMISS_STRIP).dragToClose()
                        .playerDismissAction(panel != OriginalPanel.NONE) {
                            if (panel != OriginalPanel.NONE) panel = OriginalPanel.NONE else actions.close()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.width(36.dp).height(5.dp).clip(CircleShape).then(tintBackground(0.35f)))
                }

                // Everything that changes between the full player and the panels lives in this
                // one weighted box, so the controls below it never move.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val dock = LocalFluidPlayerDock.current
                    val safeTop = if (dock != null) WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() else 0.dp
                    val contentWidth = minOf(maxWidth - ORIGINAL_PLAYER_GUTTER * 2, PLAYER_MAX_WIDTH)
                    val left = (maxWidth - contentWidth) / 2
                    val fullArt = minOf(contentWidth, maxHeight - ORIGINAL_ART_BOX_TOP_PAD - ORIGINAL_ART_TITLE_GAP - ORIGINAL_HEADER_HEIGHT - 16.dp)
                        .coerceAtLeast(ORIGINAL_THUMB_SIZE)
                    // While the player is whole the credits sit just above the scrubber and the cover is
                    // centred in the room above them (centred as a pair, the spare height of a tall
                    // phone all went between the credits and the scrubber: reported as the like and
                    // more glyphs sitting far too high).
                    val spare = (maxHeight - ORIGINAL_ART_BOX_TOP_PAD - fullArt - ORIGINAL_ART_TITLE_GAP - ORIGINAL_HEADER_HEIGHT - 16.dp)
                        .coerceAtLeast(0.dp)
                    val groupTop = spare / 2
                    // Functions of the collapse, called at placement and measure: composition never reads them.
                    fun p() = collapse.value
                    // The Cover ground is not a card: the artwork is a full-width crop across the top
                    // of the page whose foot dissolves into the wash, the way a full-bleed player
                    // shows it, so the words and the controls sit on the colour and never on the
                    // picture. Its height is a share of the page rather than the sleeve's square.
                    val coverArt = if (coverPage) maxHeight * ORIGINAL_COVER_ART_SHARE else fullArt
                    fun artSize(): Dp = if (coverPage) maxWidth else lerp(fullArt, ORIGINAL_THUMB_SIZE, p())
                    fun artHeight(): Dp = if (coverPage) coverArt else artSize()
                    fun artTop(): Dp = if (coverPage) 0.dp else ORIGINAL_ART_BOX_TOP_PAD + lerp(groupTop, 0.dp, p())
                    fun artStart(): Dp = if (coverPage) 0.dp else left + lerp((contentWidth - fullArt) / 2, 0.dp, p())
                    fun titleTop(): Dp = if (coverPage) coverArt + ORIGINAL_ART_TITLE_GAP else ORIGINAL_ART_BOX_TOP_PAD + lerp(spare + fullArt + ORIGINAL_ART_TITLE_GAP, 0.dp, p())
                    fun titleStart(): Dp = lerp(0.dp, ORIGINAL_THUMB_SIZE + 12.dp, p())
                    // The credits only crawl while they are the screen: over a list they would pull the eye.
                    val scrolls by remember(collapse) { derivedStateOf { collapse.value < 0.01f } }

                    // ---- The panel, under the header ----
                    val panelAlpha = { ((p() - 0.6f) / 0.4f).coerceIn(0f, 1f) }
                    PlayerPanelTransition(
                        targetState = panel,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = ORIGINAL_ART_BOX_TOP_PAD + ORIGINAL_HEADER_HEIGHT)
                            .graphicsLayer { alpha = panelAlpha() },
                        label = "playerPanel",
                    ) { shown ->
                        val inset = PaddingValues(start = left, end = left, top = 12.dp, bottom = 12.dp)
                        when (shown) {
                            OriginalPanel.LYRICS -> ImmersiveLyricsPanel(Modifier.fillMaxSize(), inset, blend = state.blend)
                            OriginalPanel.QUEUE -> ImmersiveQueuePanel(Modifier.fillMaxSize(), inset)
                            else -> Box(Modifier.fillMaxSize())
                        }
                    }

                    // ---- The cover: the whole sleeve, then the header's thumbnail ----
                    // On the Cover ground the sleeve is no longer a card: it runs the full width of
                    // the page from its very top, square-cornered and without a shadow, and its foot
                    // fades into the wash so the words below sit on colour rather than on a picture
                    // that stops at a line.
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(artStart().roundToPx(), artTop().roundToPx()) }
                            .layout { measurable, _ ->
                                val side = artSize().roundToPx()
                                val tall = artHeight().roundToPx()
                                val placeable = measurable.measure(Constraints.fixed(side, tall))
                                layout(side, tall) { placeable.place(0, 0) }
                            }
                            .dockSleeve(dock, { artStart().toPx() }, { (safeTop + ORIGINAL_DISMISS_STRIP + artTop()).toPx() })
                            .graphicsLayer {
                                // The pause step back, let go of as the cover collapses into the header.
                                // With a Canvas, the sleeve opens into the clip: it grows and fades as the
                                // clip comes in, and is the thumbnail again in the header.
                                val expanded = dock?.let { playerBlend(it.expansion(), 0f, 0.90f) } ?: 1f
                                val opened = canvasOpen.value * (1f - p()) * expanded
                                val beat = 1f + ORIGINAL_MIX_BEAT_GROW * (state.mixPulse?.level() ?: 0f) * (1f - p())
                                val scale = (pauseScale.value + (1f - pauseScale.value) * p()) * (1f + ORIGINAL_CANVAS_COVER_GROW * opened) * beat
                                scaleX = if (dock == null) scale else 1f + (scale - 1f) * expanded
                                scaleY = scaleX
                                alpha = 1f - opened
                                shadowElevation = if (coverPage) 0f else 10.dp.toPx() * (1f - p()) * (1f - opened)
                                shape = if (coverPage) RectangleShape else OriginalArtCorner
                                clip = true
                            }
                            .background(Color.Black.copy(alpha = 0.18f))
                            .dragToClose()
                            .originalSwipeToChangeTrack(enabled = panel == OriginalPanel.NONE, actions = actions)
                            .then(if (panel != OriginalPanel.NONE) Modifier.playerDismissAction(true) { panel = OriginalPanel.NONE } else Modifier),
                    ) {
                        GlideImage(
                            model = state.coverUrl.takeIf { it.isNotBlank() },
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            transition = CrossFade,
                            loading = placeholder(R.drawable.placeholder),
                            failure = placeholder(R.drawable.placeholder),
                            modifier = Modifier.fillMaxSize(),
                            // The box shrinks to the 60dp header thumbnail and grows back: Glide sizes the
                            // request from the constraints it first sees, so without a fixed size a cover
                            // first measured (or reloaded) while collapsed stays a small bitmap.
                            requestBuilderTransform = rememberPlayerCoverRequest(state, originalCoverSize(state)),
                        )
                        SongBlendCover(blend, Modifier.fillMaxSize()) { it.override(ORIGINAL_COVER_DECODE_PX) }
                        if (coverPage) Box(
                            Modifier.fillMaxSize().background(
                                Brush.verticalGradient(
                                    0.55f to Color.Transparent,
                                    0.78f to Immersive.Page.copy(alpha = 0.55f),
                                    0.92f to Immersive.Page.copy(alpha = 0.92f),
                                    1.00f to Immersive.Page,
                                ),
                            ),
                        )
                    }

                    // ---- Title + round glyphs ----
                    Row(
                        modifier = Modifier
                            .offset {
                                // Collapsed, the row shares the header with the thumbnail and the two
                                // are not the same height: centred on it.
                                IntOffset(
                                    left.roundToPx(),
                                    (titleTop() - lerp(0.dp, (ORIGINAL_HEADER_HEIGHT - ORIGINAL_THUMB_SIZE) / 2, p())).roundToPx(),
                                )
                            }
                            .width(contentWidth)
                            .layout { measurable, constraints ->
                                val start = titleStart().roundToPx()
                                val placeable = measurable.measure(constraints.offset(horizontal = -start))
                                layout(
                                    constraints.constrainWidth(placeable.width + start),
                                    constraints.constrainHeight(placeable.height),
                                ) { placeable.placeRelative(start, 0) }
                            }
                            .heightIn(min = ORIGINAL_HEADER_HEIGHT)
                            .dockCredits(dock, { left.toPx() }, {
                                (safeTop + ORIGINAL_DISMISS_STRIP + titleTop() -
                                    lerp(0.dp, (ORIGINAL_HEADER_HEIGHT - ORIGINAL_THUMB_SIZE) / 2, p())).toPx()
                            }, panel != OriginalPanel.NONE)
                            .dragToClose(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OriginalPlayerCredits(
                            state = state, actions = actions, tint = tint, scrolls = scrolls, collapse = { p() },
                            onMore = if (navController != null && state.song != null) ({ showMenu = true }) else null,
                            onSource = { showQuality = true },
                            onSourceLong = { showNerd = true },
                        )
                    }
                }

                // ---- Bottom: scrubber, transport, volume, toggles ----
                // One block, measured at its natural height and pinned to the foot of the player.
                Column(
                    modifier = Modifier
                        .widthIn(max = PLAYER_MAX_WIDTH + ORIGINAL_PLAYER_GUTTER * 2)
                        .fillMaxWidth()
                        .padding(horizontal = ORIGINAL_PLAYER_GUTTER)
                        .align(Alignment.CenterHorizontally),
                ) {
                    OriginalControlsBlock(
                        state = state, actions = actions, volume = volume, lyricsOpen = lyricsOpen, queueOpen = queueOpen,
                        showVolume = com.music.spotui.data.preferences.PlayerVolumePref.on,
                        // Lyrics and the queue are two things to show in one place: opening one closes the other.
                        onToggleLyrics = { panel = if (lyricsOpen) OriginalPanel.NONE else OriginalPanel.LYRICS },
                        onToggleQueue = { panel = if (queueOpen) OriginalPanel.NONE else OriginalPanel.QUEUE },
                        onOpenDevices = { showDevices = true },
                    )
                }
            }
        }
        }
    }

    if (showDevices) DevicesSheet { showDevices = false }
    if (showQuality) com.music.spotui.ui.components.QualitySheet { showQuality = false }
    if (showNerd) com.music.spotui.ui.components.StatsForNerdsSheet { showNerd = false }
    val song = state.song
    if (showMenu && song != null && navController != null) {
        ImmersiveSongOptionsSheet(
            song = song,
            navController = navController,
            context = context,
            onDismiss = { showMenu = false },
            nowPlaying = true,
            onOpenQueue = { panel = OriginalPanel.QUEUE },
            lyricsOpen = lyricsOpen,
        )
    }
}

/** How much closer the clip starts as it opens. */
private const val ORIGINAL_CANVAS_OPEN_ZOOM = 0.08f

/** How much the sleeve grows as it opens into the clip. */
private const val ORIGINAL_CANVAS_COVER_GROW = 0.12f
/** Over a Canvas: the handle and the credits at the top, the controls at the foot. */
private val OriginalCanvasShade: Brush get() = Brush.verticalGradient(
    listOf(Immersive.Scrim.copy(alpha = 0.45f), Immersive.Scrim.copy(alpha = 0.05f), Immersive.Scrim.copy(alpha = 0.35f), Immersive.Scrim.copy(alpha = 0.8f)),
)

/**
 * The mesh behind the player. During a crossfade its colours go from [outgoing] to [palette] with
 * the fade's progress, read at draw time rather than recomposing the player or its backdrop.
 */
@Composable
private fun OriginalPlayerBackdrop(palette: MeshPalette, outgoing: MeshPalette, blend: SongBlend?, trackKey: String) {
    BackdropGround(palette = palette, outgoing = outgoing, blend = blend, trackKey = trackKey)
}

/**
 * The player's page behind the sleeve, in whichever of the three grounds Settings > Display asks
 * for: the app's four-blob mesh (the default, and what every earlier version drew), the artwork
 * itself seen through a 96 px decode, or the mesh laid over that artwork.
 *
 * The colours follow a crossfade when one is running (a short smoothing only), and with "Playlist
 * colours" on they also carry a quarter of the colours of the page the song was played from, read
 * once per context from the page cache — so a playlist has a colour of its own and not only the
 * sleeve of whatever is playing.
 */
@Composable
private fun BackdropGround(palette: MeshPalette, outgoing: MeshPalette, blend: SongBlend?, trackKey: String) {
    val style = immersivePlayerBackdrop
    val washOn = PlayerBackdropPref.contextWash
    val progress: (() -> Float)? = remember(blend) { blend?.let { it::progress } }

    // The context's colours: one read per context, and none at all while the wash is off.
    val contextUri = com.music.spotui.di.SongPlayer.nowPlaying.value.contextUri
    var contextPalette by remember { mutableStateOf<MeshPalette?>(null) }
    LaunchedEffect(contextUri, washOn) {
        contextPalette = if (washOn) com.music.spotui.ui.look.PlayerContextWash.palette(contextUri) else null
    }
    val wash = contextPalette.takeIf { washOn }
    val colors = remember(palette, wash) { com.music.spotui.ui.look.PlayerContextWash.blended(palette, wash) }
    val source = remember(outgoing, wash, blend) {
        if (blend == null) null else com.music.spotui.ui.look.PlayerContextWash.blended(outgoing, wash)
    }
    when (style) {
        com.music.spotui.data.preferences.PlayerBackdrop.ARTWORK ->
            com.music.spotui.ui.look.PlayerArtworkGround(trackKey.takeIf { it.isNotBlank() })
        com.music.spotui.data.preferences.PlayerBackdrop.ARTWORK_MESH -> androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxSize(),
        ) {
            com.music.spotui.ui.look.PlayerArtworkGround(trackKey.takeIf { it.isNotBlank() })
            MeshGradientBackground(
                palette = colors,
                trackKey = trackKey,
                alpha = 0.72f,
                blendFrom = source,
                blendProgress = progress,
            )
        }
        // The Cover page draws the artwork itself, as a crop across its top that fades into this
        // wash (see the two player arrangements); the ground under it is the cover's colours, so
        // the fade lands on the sleeve's own light instead of on the page's grey.
        com.music.spotui.data.preferences.PlayerBackdrop.COVER ->
            MeshGradientBackground(palette = colors, trackKey = trackKey, blendFrom = source, blendProgress = progress)
        com.music.spotui.data.preferences.PlayerBackdrop.MESH -> MeshGradientBackground(
            palette = colors,
            trackKey = trackKey,
            blendFrom = source,
            blendProgress = progress,
        )
    }
}

/**
 * The credits row of the player: title (with its explicit badge), artist and the source line,
 * then the like glyph and, when [onMore] is given, the more glyph. [collapse] is the cover's
 * travel to the header (0 whole, 1 collapsed); the credits shrink with it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.OriginalPlayerCredits(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    tint: State<Color>,
    scrolls: Boolean,
    collapse: () -> Float,
    onMore: (() -> Unit)?,
    onSource: () -> Unit,
    onSourceLong: () -> Unit = {},
    sourceInCredits: Boolean = true,
) {
    // The header is a fixed ORIGINAL_HEADER_HEIGHT: the three lines are set tighter, so none is
    // clipped at the bottom. The source line's room is kept from the start (it is only known
    // a moment after the song starts), so its arrival fades in below the title and artist
    // instead of moving them.
    val sourceShown = sourceInCredits && com.music.spotui.data.preferences.PlayerSourceLinePref.shown
    val sourceLabel = if (sourceShown && !state.adPlaying) playerQualityCaption(state) else ""
    val hasSource = sourceLabel.isNotBlank() && !state.adPlaying
    val sourceAlpha by animateFloatAsState(if (hasSource) 1f else 0f, tween(250), label = "sourceLine")
    val lineH = if (state.adPlaying) 24.sp else 22.sp
    Column(
        Modifier
            .weight(1f)
            // Measured at its own height and centred on the header's: held to ORIGINAL_HEADER_HEIGHT, the
            // source line was cut at the bottom with a larger font (reported twice).
            .wrapContentHeight(unbounded = true)
            // Scaling the already measured type is a draw-only operation.
            .graphicsLayer {
                val scale = 1f - 0.2f * collapse()
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
                // A crossfade: the outgoing song's words fade out, the new one's in, once.
                alpha = state.blend?.wordsAlpha() ?: 1f
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (state.adPlaying) stringResource(R.string.immersive_player_ad) else state.title,
                style = Immersive.Title.copy(fontSize = 20.sp, lineHeight = lineH),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    // The marquee inside the tap target: scrolling leaves the target as it was.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { actions.openAlbum() }
                    .titleMarquee(enabled = scrolls, iterations = Int.MAX_VALUE),
            )
            if (state.explicit && !state.adPlaying) {
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(16.dp).clip(RoundedCornerShape(3.dp)).then(tintBackground(0.5f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.explicit_badge),
                        style = Immersive.Caption.copy(fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold),
                        color = Immersive.OnPlayerTint,
                    )
                }
            }
        }
        if (!state.adPlaying) {
            // One tap per artist when the song's artists are known; the whole line otherwise.
            // Links and the rest of the line use the same tint here. Unspecified link colours
            // inherit the draw-time text colour, without rebuilding links on every tint frame.
            val credit = com.music.spotui.ui.components.rememberArtistCredit(state.trackId, state.artist, Color.Unspecified) { a -> actions.openArtistRef(a) }
            val plain = remember(state.artist) { androidx.compose.ui.text.AnnotatedString(state.artist) }
            Text(
                text = credit ?: plain,
                style = Immersive.Title.copy(fontSize = 20.sp, lineHeight = lineH, fontWeight = FontWeight.W500),
                color = ColorProducer { tint.value.copy(alpha = 0.55f) },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { actions.openArtist() }
                    .titleMarquee(enabled = scrolls, iterations = Int.MAX_VALUE),
            )
        }
        // What the sound is when Myspoti's own player plays it (an extension's stream, a
        // download); a tap opens what plays and its quality. Same state as the Classic player.
        if (!state.adPlaying && sourceShown) Text(
            text = sourceLabel.ifEmpty { " " },
            style = Immersive.Caption.copy(lineHeight = 14.sp),
            color = ColorProducer { tint.value.copy(alpha = 0.45f) },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .graphicsLayer { alpha = sourceAlpha }
                .then(
                    if (hasSource) Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        role = Role.Button, onClickLabel = stringResource(R.string.quality_sheet_title),
                        onLongClick = onSourceLong, onClick = onSource,
                    )
                    else Modifier,
                ),
        )
    }
    Spacer(Modifier.width(10.dp))
    // Beside the credits rather than in the toggle row: liking is about this song.
    CircleGlyph(
        icon = if (state.liked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
        contentDescription = stringResource(if (state.liked) R.string.immersive_player_unlike else R.string.immersive_player_like),
        onClick = actions.toggleLike,
        active = state.liked,
        feedback = false,
    )
    if (onMore != null) {
        Spacer(Modifier.width(8.dp))
        CircleGlyph(
            icon = Icons.Rounded.MoreHoriz,
            contentDescription = stringResource(R.string.immersive_player_more),
            onClick = onMore,
        )
    }
}

/** Scrubber, transport, volume, the bottom row and the extensions' buttons: the controls under the cover. */
@Composable
private fun OriginalControlsBlock(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    volume: PlayerVolume,
    lyricsOpen: Boolean,
    queueOpen: Boolean,
    showVolume: Boolean,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    onOpenDevices: () -> Unit,
    fullBleed: Boolean = false,
    compact: Boolean = false,
    onSource: () -> Unit = {},
    onSourceLong: () -> Unit = {},
    showTransport: Boolean = true,
    showActions: Boolean = true,
) {
    val sourceUnderSeek: (@Composable () -> Unit)? =
        if (fullBleed && !state.adPlaying && com.music.spotui.data.preferences.PlayerSourceLinePref.shown) {
            { FullBleedSourceCaption(state, onSource, onSourceLong) }
        } else null
    OriginalScrubber(state = state, onSeek = actions.seekTo, centerLabel = sourceUnderSeek)
    if (showTransport) {
        Spacer(Modifier.height(if (fullBleed) 3.dp else 8.dp))
        OriginalTransportRow(
            isPlaying = state.playing,
            isLoading = state.buffering,
            playbackRequested = state.playbackRequested,
            onPrevious = actions.previous,
            onPlayPause = actions.playPause,
            onNext = actions.next,
            hold = rememberPlayerHoldSeek(state, actions.seekTo),
            appleSkipIcons = fullBleed, compact = compact,
        )
        Spacer(Modifier.height(if (fullBleed) 4.dp else if (showVolume) 12.dp else 4.dp))
    }
    if (showVolume) {
        OriginalVolumeRow(volume)
        // The volume slider already has room below its drawn track.
        Spacer(Modifier.height(if (fullBleed) 3.dp else 6.dp))
    }
    if (showActions) {
        if (fullBleed) FullBleedFooter(
            lyricsOpen = lyricsOpen,
            queueOpen = queueOpen,
            output = rememberOutputGlyph(muted = rememberMuted(volume)),
            onLyrics = onToggleLyrics,
            onOutput = onOpenDevices,
            onQueue = onToggleQueue,
        )
        else OriginalControlsActions(state, actions, volume, lyricsOpen, queueOpen, onToggleLyrics, onToggleQueue, onOpenDevices)
    }
    // Buttons from extensions (player.buttons), under the player's own controls.
    val extTrack = remember(state.title, state.artist) { com.music.spotui.extensions.Extensions.currentTrack() }
    com.music.spotui.extensions.MirrorIndicator()
    com.music.spotui.extensions.ExtensionPlayerButtons(extTrack)
    // Keep the polished Full Bleed controls away from the gesture area, on the same page.
    Spacer(Modifier.height(if (compact) 8.dp else if (fullBleed) 38.dp else 18.dp))
}

@Composable
private fun OriginalControlsActions(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    volume: PlayerVolume,
    lyricsOpen: Boolean,
    queueOpen: Boolean,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    onOpenDevices: () -> Unit,
) {
    OriginalActionRow(
        lyricsOpen = lyricsOpen,
        queueOpen = queueOpen,
        shuffleEnabled = state.shuffle || state.smart,
        smartEnabled = state.smart,
        repeatMode = state.repeatMode,
        deviceActive = state.deviceName != null,
        // The output segment says where the sound goes, and when it is muted.
        output = rememberOutputGlyph(muted = rememberMuted(volume)),
        onToggleLyrics = onToggleLyrics,
        onToggleQueue = onToggleQueue,
        onToggleShuffle = actions.toggleShuffle,
        onCycleRepeat = actions.cycleRepeat,
        onOpenDevices = onOpenDevices,
    )
}

/**
 * The landscape layout: the cover on the left (the lyrics or the queue take its place when they
 * are up), on the right the credits, the scrubber, every transport control and the bottom row.
 * The right side scrolls if a small window cannot hold it, so no control is out of reach.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun OriginalLandscapePlayer(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    tint: State<Color>,
    panel: Int,
    pauseScale: State<Float>,
    volume: PlayerVolume,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    onOpenDevices: () -> Unit,
    onMore: (() -> Unit)?,
    onSource: () -> Unit,
    onSourceLong: () -> Unit = {},
    sidePane: Boolean = false,
    onDismissPanel: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().safeTopPadding().navigationBarsPadding()) {
        // The handle: always hands its drags to the sheet.
        Box(
            Modifier.fillMaxWidth().height(ORIGINAL_DISMISS_STRIP).dragToClose()
                .playerDismissAction(panel != OriginalPanel.NONE) {
                    if (panel != OriginalPanel.NONE) onDismissPanel() else actions.close()
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.width(36.dp).height(5.dp).clip(CircleShape).then(tintBackground(0.35f)))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // A phone on its side has room for the sleeve and one column beside it: the lyrics or the
            // queue take the controls' column, as in the Full bleed player; very short windows keep the
            // swap, having no width for a sleeve and a panel at once.
            val beside = !sidePane && panel != OriginalPanel.NONE &&
                maxWidth >= BESIDE_PANE_MIN_WIDTH && maxHeight >= BESIDE_PANE_MIN_HEIGHT
            Row(
                Modifier.fillMaxSize().padding(start = ORIGINAL_PLAYER_GUTTER, end = ORIGINAL_PLAYER_GUTTER, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(ORIGINAL_PLAYER_GUTTER),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    val side = minOf(maxWidth, maxHeight)
                    // With a side pane, or a panel beside it, the cover stays.
                    PlayerPanelTransition(targetState = if (sidePane || beside) OriginalPanel.NONE else panel, modifier = Modifier.fillMaxSize(), label = "playerLandscapePanel") { shown ->
                        when (shown) {
                            OriginalPanel.LYRICS -> ImmersiveLyricsPanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp), blend = state.blend)
                            OriginalPanel.QUEUE -> ImmersiveQueuePanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp))
                            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier
                                        .size(side)
                                        .graphicsLayer {
                                            // The pause step back, as in the portrait layout, and the mix's beat.
                                            val beat = 1f + ORIGINAL_MIX_BEAT_GROW * (state.mixPulse?.level() ?: 0f)
                                            scaleX = pauseScale.value * beat
                                            scaleY = pauseScale.value * beat
                                            shadowElevation = 10.dp.toPx()
                                            shape = OriginalArtCorner
                                            clip = true
                                        }
                                        .background(Color.Black.copy(alpha = 0.18f))
                                        .dragToClose()
                                        .originalSwipeToChangeTrack(enabled = true, actions = actions)
                                        // A panel open beside the sleeve has no glyph of its own to
                                        // close it: a tap on the sleeve does what the portrait's does.
                                        .then(if (panel != OriginalPanel.NONE) Modifier.playerDismissAction(true, onDismissPanel) else Modifier),
                                ) {
                                    GlideImage(
                                        model = state.coverUrl.takeIf { it.isNotBlank() },
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        transition = CrossFade,
                                        loading = placeholder(R.drawable.placeholder),
                                        failure = placeholder(R.drawable.placeholder),
                                        modifier = Modifier.fillMaxSize(),
                                        requestBuilderTransform = rememberPlayerCoverRequest(state, originalCoverSize(state)),
                                    )
                                    SongBlendCover(state.blend, Modifier.fillMaxSize()) { it.override(ORIGINAL_COVER_DECODE_PX) }
                                }
                            }
                        }
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    // The volume bar is the first thing to go when the window is low: the hardware keys do it too.
                    val compact = maxHeight < 350.dp
                    val showVolume = !compact && com.music.spotui.data.preferences.PlayerVolumePref.on &&
                        maxHeight >= ORIGINAL_LANDSCAPE_VOLUME_MIN_HEIGHT
                    PlayerPanelTransition(targetState = if (beside) panel else OriginalPanel.NONE, modifier = Modifier.fillMaxSize(), label = "playerBesidePanel") { shown ->
                        when (shown) {
                            OriginalPanel.LYRICS -> ImmersiveLyricsPanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp), blend = state.blend)
                            OriginalPanel.QUEUE -> ImmersiveQueuePanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp))
                            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                val controls: @Composable () -> Unit = {
                                    Row(Modifier.fillMaxWidth().heightIn(min = ORIGINAL_HEADER_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
                                        OriginalPlayerCredits(state, actions, tint, scrolls = true, collapse = { 0f },
                                            onMore = onMore, onSource = onSource, onSourceLong = onSourceLong)
                                    }
                                    Spacer(Modifier.height(if (compact) 2.dp else 8.dp))
                                    OriginalControlsBlock(
                                        state = state, actions = actions, volume = volume,
                                        lyricsOpen = panel == OriginalPanel.LYRICS, queueOpen = panel == OriginalPanel.QUEUE, showVolume = showVolume,
                                        onToggleLyrics = onToggleLyrics, onToggleQueue = onToggleQueue, onOpenDevices = onOpenDevices,
                                        compact = compact, showTransport = !compact, showActions = !compact,
                                    )
                                }
                                if (compact) Column(Modifier.widthIn(max = PLAYER_MAX_WIDTH).fillMaxWidth().fillMaxHeight()) {
                                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                                        controls()
                                    }
                                    PlayerControlsTransport(state, actions, compact = true)
                                    OriginalControlsActions(state, actions, volume, panel == OriginalPanel.LYRICS, panel == OriginalPanel.QUEUE,
                                        onToggleLyrics, onToggleQueue, onOpenDevices)
                                } else Column(Modifier.widthIn(max = PLAYER_MAX_WIDTH).verticalScroll(rememberScrollState())) {
                                    controls()
                                }
                            }
                        }
                    }
                }
                if (sidePane && panel != OriginalPanel.NONE) Box(Modifier.weight(1.1f).fillMaxHeight()) {
                    PlayerPanelTransition(targetState = panel, modifier = Modifier.fillMaxSize(), label = "playerSidePane") { shown ->
                        when (shown) {
                            OriginalPanel.LYRICS -> ImmersiveLyricsPanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp), blend = state.blend)
                            OriginalPanel.QUEUE -> ImmersiveQueuePanel(Modifier.fillMaxSize(), PaddingValues(vertical = 4.dp))
                            else -> Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
            }
    }
}

/** A window at least this wide shows the lyrics and the queue beside the cover and the controls. */
private val ORIGINAL_SIDE_PANE_MIN_WIDTH = 1100.dp

/** The right-hand column needs about this much height to show the volume bar as well. */
private val ORIGINAL_LANDSCAPE_VOLUME_MIN_HEIGHT = 400.dp
