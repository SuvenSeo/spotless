/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.art.Artwork
import com.music.spotui.data.preferences.AppFont
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.ClearSystemBars
import com.music.spotui.ui.components.DevicesSheet
import com.music.spotui.ui.components.PlaybackSpeedNote
import com.music.spotui.ui.components.QualitySheet
import com.music.spotui.ui.components.StatsForNerdsSheet
import com.music.spotui.ui.components.playerClock
import com.music.spotui.ui.components.rememberFrameClock
import com.music.spotui.ui.immersive.components.ImmersiveExplicitBadge
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.lyrics.ImmersiveLyricsPanel
import com.music.spotui.ui.immersive.lyrics.ImmersiveQueuePanel
import com.music.spotui.ui.immersive.shell.GlassHold
import com.music.spotui.ui.immersive.sheets.ImmersiveSheet
import com.music.spotui.ui.immersive.sheets.ImmersiveSheetTitle
import com.music.spotui.ui.immersive.sheets.ImmersiveSongOptionsSheet
import com.music.spotui.ui.look.ThinSlider
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.PlayerSheet
import com.music.spotui.ui.theme.families
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Studio is a deliberately paper-white editorial experiment, not a new global theme. */
internal object StudioPlayerPaint {
    val Paper = Color.White
    val Ink = Color(0xFF242424)
    val Secondary = Color(0xFF707070)
    val Capsule = Color(0xFF2B2B2B)
    val OnCapsule = Color(0xFFFDFDFD)
    val CapsuleSecondary = Color(0xFFCACACA)
    val Active = Color(0xFFDF3038)
    val Fonts by lazy { families(AppFont.SPOTLESS) }

    val Title = TextStyle(
        fontFamily = Fonts.display, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 39.sp,
        letterSpacing = (-0.4).sp, color = Ink,
    )
    val Credits = TextStyle(
        fontFamily = Fonts.text, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 21.sp,
        color = Secondary,
    )
}

private enum class StudioPlayerPanel { NONE, MENU, SONG, QUEUE, LYRICS, QUALITY, NERD, DEVICES }

/**
 * Pure presentation around the existing controller. Never seeds a new queue, starts a second
 * player, stores a quality setting or changes the audio path. Studio eligibility is decided
 * before this view is built, so ads, episodes and radio keep their existing screen.
 */
@Composable
internal fun StudioPlayer(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    modifier: Modifier = Modifier,
    navController: NavController? = null,
) {
    ClearSystemBars(darkIcons = true)
    val context = LocalContext.current
    val queue by SongPlayer.engineQueue
    val adjacent = (queue.queued.firstOrNull() ?: queue.nextUp.firstOrNull())?.song
        ?: SongPlayer.nowPlaying.value.next
    val nextArtwork = adjacent?.takeIf { it.playable && !it.isEpisode }?.coverUri.orEmpty()
        .let { if (it.isBlank()) it else Artwork.cover(null, it) }
    var panel by remember { mutableStateOf(StudioPlayerPanel.NONE) }
    fun dismiss() { panel = StudioPlayerPanel.NONE }
    // Liked state is restored by the same host as the existing portrait player.
    LaunchedEffect(Unit) { SongPlayer.refreshLikedIfStale() }

    StudioPlayerCanvas(
        state, actions, nextArtwork, modifier = modifier,
        onQueue = { panel = StudioPlayerPanel.QUEUE },
        onMore = { panel = StudioPlayerPanel.MENU },
        status = { PlayerStatusLine(style = StudioPlayerPaint.Credits.copy(fontSize = 12.sp, lineHeight = 16.sp)) },
    ) {
        // Anchored to the double-dot control. The menu preserves the routes usually reachable
        // through other buttons in the current player without cluttering Studio's five controls.
        DropdownMenu(
            expanded = panel == StudioPlayerPanel.MENU,
            onDismissRequest = ::dismiss,
            containerColor = StudioPlayerPaint.Paper,
        ) {
            if (navController != null && state.song != null) {
                StudioMenuItem(R.string.immersive_player_more) { panel = StudioPlayerPanel.SONG }
            }
            StudioMenuItem(R.string.immersive_player_lyrics) { panel = StudioPlayerPanel.LYRICS }
            StudioMenuItem(R.string.immersive_player_devices) { panel = StudioPlayerPanel.DEVICES }
            StudioMenuItem(R.string.quality_sheet_title) { panel = StudioPlayerPanel.QUALITY }
            StudioMenuItem(R.string.nerd_title) { panel = StudioPlayerPanel.NERD }
        }
    }

    when (panel) {
        StudioPlayerPanel.QUEUE, StudioPlayerPanel.LYRICS -> {
            val lyrics = panel == StudioPlayerPanel.LYRICS
            ImmersiveSheet(onDismiss = ::dismiss, imageUrl = state.coverUrl, expand = true, scrollable = false) {
                ImmersiveSheetTitle(stringResource(if (lyrics) R.string.immersive_player_lyrics else R.string.immersive_queue_title))
                if (lyrics) ImmersiveLyricsPanel(Modifier.fillMaxSize(), blend = state.blend)
                else ImmersiveQueuePanel(Modifier.fillMaxSize(), fullBleedState = state, fullBleedActions = actions)
            }
        }
        StudioPlayerPanel.SONG -> if (state.song != null && navController != null) {
            ImmersiveSongOptionsSheet(
                song = state.song, navController = navController, context = context,
                onDismiss = ::dismiss,
                onOpenQueue = { panel = StudioPlayerPanel.QUEUE },
                onOpenLyrics = { panel = StudioPlayerPanel.LYRICS },
                nowPlaying = true,
            )
        }
        StudioPlayerPanel.DEVICES -> DevicesSheet(::dismiss)
        StudioPlayerPanel.QUALITY -> QualitySheet(::dismiss)
        StudioPlayerPanel.NERD -> StatsForNerdsSheet(::dismiss)
        else -> Unit
    }
}

@Composable
private fun StudioMenuItem(label: Int, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label), style = StudioPlayerPaint.Credits.copy(color = StudioPlayerPaint.Ink)) },
        onClick = onClick,
    )
}

/** The same renderer is used by the proof test with supplied data and no live playback. */
@Composable
internal fun StudioPlayerCanvas(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    nextArtwork: String,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    /** The quiet line that says where the sound goes and when the sleep timer ends it. */
    status: @Composable () -> Unit = {},
    menu: @Composable BoxScope.() -> Unit = {},
) {
    val reduce = rememberReduceMotion()
    val dock = LocalFluidPlayerDock.current
    val swipe = rememberTrackSwipe { "${state.title}|${state.artist}|${state.fallbackCoverUrl}" }
    // A tap on the cover leaves the sleeves and the title, a thin line and where the music plays from.
    var coverOnly by remember { mutableStateOf(false) }
    val away = rememberCoverOnly(coverOnly)
    val coverReady = rememberCoverReady()
    val sheetOpen = PlayerSheet.open.value
    LaunchedEffect(sheetOpen) { if (!sheetOpen) coverOnly = false }
    val tint = remember { mutableStateOf(StudioPlayerPaint.Ink) }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier.fillMaxSize().clipToBounds()
            .studioPaper(dock)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .testTag("studio_player"),
    ) {
        // At 390x844: 27, 155, 270, then credits at 485 and controls centred on 744.
        // Preserve safe touch targets when a shorter portrait has to scroll the upper half.
        val gutter = (maxWidth * 0.06923f).coerceIn(18.dp, 38.dp)
        val side = minOf(maxWidth * 0.6923f, maxHeight * 0.385f, 340.dp)
        val headerTop = maxOf(insets.calculateTopPadding() + 17.dp, maxHeight * 0.0758f)
        val artTop = maxOf(headerTop + 91.dp, maxHeight * 0.184f)
        val creditGap = (maxHeight * 0.071f).coerceIn(28.dp, 60.dp)
        val waveGap = (maxHeight * 0.051f).coerceIn(23.dp, 43.dp)
        val transportTop = minOf(maxHeight * 0.845f, maxHeight - insets.calculateBottomPadding() - 74.dp)
            .coerceAtLeast(0.dp)
        val scroll = rememberScrollState()
        val titleLabel = stringResource(R.string.immersive_player_dismiss)
        val moreLabel = stringResource(R.string.immersive_player_more)
        val headerSpace = with(LocalDensity.current) { maxOf(91.dp, 52.sp.toDp() + 20.dp) }
        val extraHeader = (headerSpace - 91.dp).coerceAtLeast(0.dp)
        // From the controls' top to the system bar. The status line goes under the controls when
        // the rest of it holds a line of text, and otherwise ends what scrolls above them.
        val footHeight = (maxHeight - insets.calculateBottomPadding() - transportTop).coerceAtLeast(60.dp)
        val statusRoom = minOf(footHeight - 60.dp, 38.dp)
        val statusBelow = statusRoom >= with(LocalDensity.current) { 16.sp.toDp() } + 4.dp
        CompositionLocalProvider(LocalPlayerTint provides tint, LocalPlayerQuiet provides .68f) {
        Column(
            Modifier.fillMaxWidth().height(transportTop).verticalScroll(scroll),
        ) {
            Spacer(Modifier.height(headerTop))
            Row(
                Modifier.fillMaxWidth().padding(start = gutter, end = 18.dp).dragToClose(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    Modifier.heightIn(min = 48.dp)
                        .semantics { contentDescription = titleLabel }
                        .halfStopAction(enabled = true)
                        .immersiveClickable(onClick = actions.close)
                        .studioFade(dock),
                ) {
                    Text(stringResource(R.string.immersive_player_play), style = StudioPlayerPaint.Title)
                    Row(
                        Modifier.padding(start = 2.dp, top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(6.dp).background(Color(0xFFA6A6A6), CircleShape))
                        Box(Modifier.size(17.dp, 6.dp).background(Color(0xFF404040), CircleShape))
                    }
                }
                Box {
                    StudioButton(moreLabel, onMore, Modifier.studioFade(dock).testTag("studio_more")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            repeat(2) { Box(Modifier.size(6.dp).background(StudioPlayerPaint.Ink, CircleShape)) }
                        }
                    }
                    menu()
                }
            }
            Spacer(Modifier.height((artTop + extraHeader - headerTop - 49.dp).coerceAtLeast(0.dp)))
            StudioSleeves(
                state = state, actions = actions, nextArtwork = nextArtwork, side = side,
                left = gutter, artTop = artTop + extraHeader, scroll = scroll, dock = dock, swipe = swipe,
                onCover = Modifier.coverOnlyTap(enabled = coverReady, on = coverOnly) { coverOnly = !coverOnly },
            )
            Spacer(Modifier.height(creditGap))
            StudioCredits(state, actions, gutter, reduce, dock, swipe)
            Spacer(Modifier.height(waveGap - if (fontScale > 1.25f) 12.dp else 0.dp))
            Box(Modifier.fillMaxWidth()) {
                StudioSeek(
                    state, actions.seekTo,
                    Modifier.padding(horizontal = 21.dp).studioFade(dock).graphicsLayer { alpha = 1f - away.value },
                )
                if (coverOnly) CoverOnlyShield { coverOnly = false }
            }
            if (!statusBelow) Box(
                Modifier.fillMaxWidth().padding(start = gutter, end = gutter, top = 8.dp)
                    .studioFade(dock).graphicsLayer { alpha = 1f - away.value },
                contentAlignment = Alignment.Center,
            ) { status() }
            Spacer(Modifier.height(12.dp))
        }
        // Its own row means the controls stay tappable and have their OS inset even at large type.
        Box(Modifier.offset(y = transportTop).fillMaxWidth().height(footHeight).dragToClose()) {
            StudioTransport(
                state = state, actions = actions, onQueue = onQueue,
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .widthIn(max = 480.dp).padding(horizontal = 22.dp).studioFade(dock)
                    .graphicsLayer { alpha = 1f - away.value },
            )
            if (statusBelow) Box(
                Modifier.padding(start = gutter, end = gutter, top = 60.dp).fillMaxWidth().height(statusRoom)
                    .studioFade(dock).graphicsLayer { alpha = 1f - away.value },
                contentAlignment = Alignment.Center,
            ) { status() }
            CoverOnlyFoot(
                state, coverOnly, away, gutter, top = 4.dp, gap = 12.dp, ink = StudioPlayerPaint.Ink,
                fromStyle = StudioPlayerPaint.Credits.copy(fontSize = 12.sp, lineHeight = 16.sp),
                nameStyle = StudioPlayerPaint.Credits.copy(lineHeight = 19.sp),
            ) { coverOnly = false }
        }
        }
    }
}

private fun Modifier.studioPaper(dock: FluidPlayerDock?): Modifier = drawWithCache {
    onDrawBehind { drawRect(StudioPlayerPaint.Paper, alpha = dock?.backgroundOpacity() ?: 1f) }
}

internal fun Modifier.studioFade(dock: FluidPlayerDock?): Modifier =
    if (dock == null) this else graphicsLayer { alpha = dock.controlsOpacity() }

@Composable
private fun StudioCredits(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    gutter: Dp,
    reduce: Boolean,
    dock: FluidPlayerDock?,
    swipe: TrackSwipe,
) {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val like = animateFloatAsState(
        if (state.liked) 1f else 0f,
        if (reduce) snap() else spring(dampingRatio = .58f, stiffness = 440f),
        label = "studioHeart",
    )
    Row(
        Modifier.fillMaxWidth().padding(start = gutter, end = 17.dp).studioFade(dock)
            .graphicsLayer { alpha = state.blend?.wordsAlpha() ?: 1f },
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            Modifier.weight(1f).padding(end = 8.dp).graphicsLayer {
                // The words go aside with the sleeve, a little less far, and the new song's come in.
                alpha = swipe.wordsAlpha()
                translationX = swipe.offset * .6f * direction
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.title.uppercase(),
                    modifier = Modifier.weight(1f, fill = false).clearAndSetSemantics { contentDescription = state.title },
                    style = StudioPlayerPaint.Title.copy(fontSize = 27.sp, lineHeight = 36.sp,
                        letterSpacing = (if (state.title.length > 9) 3 else 7).sp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (state.explicit) ImmersiveExplicitBadge(StudioPlayerPaint.Secondary, Modifier.padding(start = 6.dp))
            }
            if (state.artist.isNotBlank()) Text(
                state.artist, style = StudioPlayerPaint.Credits,
                modifier = Modifier.padding(top = 3.dp).immersiveClickable(onClick = actions.openArtist),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        StudioButton(
            stringResource(if (state.liked) R.string.immersive_player_unlike else R.string.immersive_player_like),
            actions.toggleLike, Modifier.semantics { selected = state.liked }.testTag("studio_like"),
        ) {
            Box(Modifier.size(29.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize().graphicsLayer { alpha = like.value.coerceIn(0f, 1f) }) {
                    drawCircle(Brush.radialGradient(listOf(StudioPlayerPaint.Active.copy(alpha = .26f), Color.Transparent)),
                        radius = size.minDimension / 2f, center = center + Offset(0f, 3.dp.toPx()))
                }
                Icon(
                    if (state.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null,
                    tint = if (state.liked) StudioPlayerPaint.Active else StudioPlayerPaint.Secondary,
                    modifier = Modifier.size(28.dp).graphicsLayer {
                        val amount = if (reduce) 0f else like.value.coerceIn(-.3f, 1.3f)
                        scaleX = 1f + .22f * sin(amount * PI.toFloat()) * sin(amount * PI.toFloat())
                        scaleY = scaleX
                    },
                )
            }
        }
    }
}

/** Read only current engine timing; Studio's decorative shape is not a waveform analysis. */
@Composable
private fun StudioSeek(state: ImmersivePlayerState, seekTo: (Long) -> Unit, modifier: Modifier) {
    val scrub = rememberPlayerScrub(state.occurrenceKey, state.positionMs, state.durationMs)
    val clock = rememberFrameClock(state.playing && !state.buffering && !GlassHold.held, fps = 15)
    val seekDescription = stringResource(R.string.playback_seek_description)
    val enabled = state.durationMs > 0L
    val readPosition = {
        clock.value
        scrub.shown(state.positionMs(), state.durationMs)
    }
    fun commit() = scrub.release { fraction ->
        val length = (state.seekLengthMs?.invoke() ?: state.durationMs).coerceAtLeast(0L)
        if (length > 0L) seekTo((fraction * length).toLong())
    }
    val percent by remember(state, scrub) { derivedStateOf { (readPosition() * 100f).roundToInt() / 100f } }
    val seconds by remember(state, scrub) { derivedStateOf { (readPosition() * state.durationMs).toLong() / 1_000L } }
    val dimmer = state.blend
    val flick = rememberScrubFlick(scrub, state.durationMs, ::commit)
    Column(modifier.fillMaxWidth().graphicsLayer { alpha = dimmer?.let { .3f + .7f * it.wordsAlpha() } ?: 1f }) {
        Box(
            Modifier.fillMaxWidth().height(48.dp).drawWithCache {
                val amplitude = 8.65.dp.toPx()
                val mid = size.height * .5f
                val curve = Path()
                for (step in 0..128) {
                    val f = step / 128f
                    val y = studioWaveY(f, mid, amplitude)
                    if (step == 0) curve.moveTo(0f, y) else curve.lineTo(f * size.width, y)
                }
                val ink = Brush.horizontalGradient(0f to Color(0xFFDBDBDB), .42f to Color(0xFF4E4E4E),
                    .7f to StudioPlayerPaint.Ink, 1f to StudioPlayerPaint.Ink, endX = size.width)
                val inactive = Brush.horizontalGradient(listOf(Color(0xFFE4E4E4), Color(0xFFF2F2F2)), endX = size.width)
                val idleStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                val playingStroke = Stroke(width = 3.4.dp.toPx(), cap = StrokeCap.Round)
                onDrawBehind {
                    drawPath(curve, inactive, style = idleStroke)
                    if (!enabled) return@onDrawBehind
                    val value = readPosition()
                    val x = value * size.width
                    val y = studioWaveY(value, mid, amplitude)
                    clipRect(right = x) { drawPath(curve, ink, style = playingStroke) }
                    val radius = (if (scrub.scrubbing) 8.dp else 6.dp).toPx()
                    drawCircle(StudioPlayerPaint.Ink.copy(alpha = .13f), radius + 2.dp.toPx(), Offset(x, y + 1.5.dp.toPx()))
                    drawCircle(Color.White, radius + 1.dp.toPx(), Offset(x, y))
                    drawCircle(StudioPlayerPaint.Ink, radius, Offset(x, y))
                }
            },
        ) {
            if (enabled) ThinSlider(
                value = readPosition,
                onValueChange = scrub::drag,
                onValueChangeFinished = ::commit,
                onValueChangeCancelled = scrub::cancel,
                onGrab = flick.grab,
                onFling = flick.fling,
                gestureKey = scrub,
                touchHeight = 48.dp,
                activeColor = Color.Transparent,
                inactiveColor = Color.Transparent,
                modifier = Modifier.semantics {
                    contentDescription = seekDescription
                    progressBarRangeInfo = ProgressBarRangeInfo(percent, 0f..1f)
                    setProgress {
                        if (!it.isFinite()) return@setProgress false
                        scrub.drag(it.coerceIn(0f, 1f))
                        commit()
                        true
                    }
                }.testTag("studio_seek"),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val timeStyle = StudioPlayerPaint.Credits.copy(fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum")
            Text(studioClock(seconds * 1_000L), style = timeStyle)
            Text(studioClock(state.durationMs), style = timeStyle)
        }
        PlaybackSpeedNote(StudioPlayerPaint.Secondary, StudioPlayerPaint.Ink, Modifier.align(Alignment.CenterHorizontally))
    }
}

internal fun studioWaveY(fraction: Float, middle: Float, amplitude: Float): Float =
    middle + amplitude * sin(fraction.coerceIn(0f, 1f) * 4f * PI.toFloat() - 1.19f) *
        sin(.51f + fraction.coerceIn(0f, 1f) * 2.48f)

private fun studioClock(ms: Long): String {
    val clock = playerClock(ms.coerceAtLeast(0L))
    return if (clock.length == 4) "0$clock" else clock
}

@Composable
private fun StudioTransport(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    onQueue: () -> Unit,
    modifier: Modifier,
) {
    Row(modifier.height(60.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        val repeatRes = when (state.repeatMode) {
            ImmersiveRepeat.ALL -> R.string.immersive_player_repeat_all
            ImmersiveRepeat.ONE -> R.string.immersive_player_repeat_one
            ImmersiveRepeat.ONCE -> R.string.immersive_player_repeat_once
            else -> R.string.immersive_player_repeat_off
        }
        val repeating = state.repeatMode != ImmersiveRepeat.OFF
        StudioButton(stringResource(repeatRes), actions.cycleRepeat, Modifier.semantics { selected = repeating }) {
            Box(
                Modifier.size(34.dp).background(if (repeating) Color(0xFFF0F0F0) else Color.Transparent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (state.repeatMode >= ImmersiveRepeat.ONE) StudioIcon(Icons.Rounded.RepeatOne)
                else StudioGlyphIcon(StudioGlyph.LOOP)
            }
        }
        StudioButton(stringResource(R.string.immersive_player_previous), actions.previous) { StudioGlyphIcon(StudioGlyph.PREVIOUS) }
        StudioPlayButton(state.playing, state.buffering, state.playbackRequested, actions.playPause)
        StudioButton(stringResource(R.string.immersive_player_next), actions.next) { StudioGlyphIcon(StudioGlyph.NEXT) }
        StudioButton(stringResource(R.string.immersive_player_queue), onQueue, Modifier.testTag("studio_queue")) {
            StudioGlyphIcon(StudioGlyph.QUEUE)
        }
    }
}

@Composable
internal fun StudioPlayButton(
    playing: Boolean,
    buffering: Boolean,
    playbackRequested: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    mini: Boolean = false,
) {
    val foreground = if (mini) StudioPlayerPaint.Capsule else StudioPlayerPaint.Paper
    val background = if (mini) StudioPlayerPaint.OnCapsule else StudioPlayerPaint.Ink
    val disc = if (mini) 31.dp else 52.dp
    if (buffering) {
        BufferingTransportTarget(
            requested = playbackRequested, onPause = onToggle,
            modifier = modifier.size(if (mini) 48.dp else disc)
                .then(if (mini) Modifier else Modifier.background(background, CircleShape)), tint = if (mini) background else foreground,
            indicatorSize = if (mini) 20.dp else 23.dp, strokeWidth = 2.dp,
        )
    } else {
        StudioButton(
            stringResource(if (playing) R.string.immersive_player_pause else R.string.immersive_player_play),
            onToggle, modifier.testTag(if (mini) "studio_mini_play" else "studio_play"),
            size = if (mini) 48.dp else disc,
        ) {
            Box(
                Modifier.size(disc)
                    .then(if (mini) Modifier else Modifier.shadow(12.dp, CircleShape, clip = false))
                    .background(background, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                com.music.spotui.ui.components.GlyphSwap(playing) { on ->
                    StudioGlyphIcon(if (on) StudioGlyph.PAUSE else StudioGlyph.PLAY, foreground,
                        if (mini) 21.dp else 30.dp)
                }
            }
        }
    }
}

@Composable
internal fun StudioButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier.size(size).semantics {
            contentDescription = label
            role = androidx.compose.ui.semantics.Role.Button
        }.immersiveClickable(onClick = onClick, pressedScale = .9f),
        contentAlignment = Alignment.Center, content = content,
    )
}

@Composable
internal fun StudioIcon(image: ImageVector, tint: Color = StudioPlayerPaint.Ink, size: Dp = 25.dp) {
    Icon(image, contentDescription = null, tint = tint, modifier = Modifier.size(size))
}
