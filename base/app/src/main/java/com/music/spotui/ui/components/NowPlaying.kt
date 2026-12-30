package com.music.spotui.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.music.spotui.ui.immersive.components.immersiveClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.di.Haptics
import com.music.spotui.ui.look.ThinSlider
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Hoisted: Glide's Compose image remembers its request builder by this function's
 * identity, so a fresh lambda per composition re-ran the request on every recomposition. */
private val FadeRequest:
    com.bumptech.glide.integration.compose.RequestBuilderTransform<android.graphics.drawable.Drawable> =
    { it.override(FADE_DECODE_PX) }

/*
 * The pieces both players draw: Classic (ui/screens) and Immersive (ui/immersive/player). One
 * composition between them — the sleeve as the page, its blur continuing under the words, the
 * credits, the bar, the transport, the volume and the three glyphs at the foot — so the two looks
 * differ in how they open and how they handle a Canvas, not in what a player is.
 */

/**
 * The artwork's own foot: a soft copy of the same cover stretched over the lower part of the
 * screen and dissolved into the sleeve above it, so the page never ends on an edge and the words
 * sit on the sleeve's own light. A blurred smear is all this needs to be, which is why it is
 * decoded tiny and stretched back up instead of blurred down from the 640 px cover: it costs a
 * few kilobytes and no upscaling of detail that was never there.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun ArtworkFade(coverUrl: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        if (coverUrl.isNotBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // Its own layer, so the mask below fades this copy out and leaves the sharp
                    // sleeve under it alone.
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = FadeMask, blendMode = BlendMode.DstIn)
                    },
            ) {
                GlideImage(
                    model = app.myspoti.host.android.Covers.large(coverUrl),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    transition = CrossFade,
                    loading = placeholder(R.drawable.placeholder),
                    failure = placeholder(R.drawable.placeholder),
                    requestBuilderTransform = FadeRequest,
                    modifier = Modifier
                        .fillMaxSize()
                        // A little larger than the screen: the blur's own burnt edges stay outside it.
                        .graphicsLayer { scaleX = 1.2f; scaleY = 1.2f }
                        .blur(FADE_BLUR, edgeTreatment = BlurredEdgeTreatment.Unbounded),
                )
            }
        }
        // The dark the words read on: also the ground under a cover too small to fade from, and
        // under an ad, so the foot of the page is one colour whatever is playing.
        Box(Modifier.fillMaxSize().background(FadeDarken))
    }
}

/** Where the blurred copy takes over: nothing at half way, everything by the foot. */
private val FadeMask = Brush.verticalGradient(
    0.28f to Color.Transparent,
    0.58f to Color.Black.copy(alpha = 0.55f),
    0.84f to Color.Black,
    1f to Color.Black,
)

/** The dim under the words, gentler than the mask: the sleeve still shows through it. */
private val FadeDarken = Brush.verticalGradient(
    0f to Color.Transparent,
    0.30f to Color.Black.copy(alpha = 0.08f),
    0.58f to Color.Black.copy(alpha = 0.30f),
    0.82f to Color.Black.copy(alpha = 0.55f),
    1f to Color.Black.copy(alpha = 0.80f),
)

/** Wide enough to stretch back to a tablet's width without showing its pixels. */
private const val FADE_DECODE_PX = 160

private val FADE_BLUR = 20.dp

/** m:ss — the clock both players show. */
internal fun playerClock(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * The bar and its two clocks: elapsed on the left, what is left on the right, both small and dim.
 * [fraction] is read in the draw, [positionMs] by a ticker, so the page itself is not recomposed
 * for either.
 */
@Composable
fun PlayerProgress(
    fraction: () -> Float,
    positionMs: () -> Long,
    durationMs: Long,
    playing: Boolean,
    loading: Boolean,
    onDrag: (Float) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
    mixZone: () -> ClosedFloatingPointRange<Float>? = { null },
    mixColor: Color = Color.White,
    /** m:ss for a song, h:mm:ss for an episode. */
    format: (Long) -> String = ::playerClock,
    /** The clocks' size and dim, as each player had them before the shared composition. */
    timeSize: TextUnit = 11.sp,
    timeAlpha: Float = 0.55f,
) {
    val seekDescription = stringResource(R.string.playback_seek_description)
    // TalkBack reads a rounded value, not the frame's: one update a percent, not sixty a second.
    val readValue = remember(fraction) {
        derivedStateOf {
            val f = fraction()
            if (f.isFinite()) (f.coerceIn(0f, 1f) * 100f).roundToInt() / 100f else 0f
        }
    }
    Column(modifier.fillMaxWidth()) {
        ThinSlider(
            value = fraction,
            onValueChange = onDrag,
            onValueChangeFinished = onRelease,
            loading = loading,
            idleHeight = 4.dp,
            activeHeight = 7.dp,
            mixZone = mixZone,
            mixColor = mixColor,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = seekDescription
                    progressBarRangeInfo = ProgressBarRangeInfo(readValue.value, 0f..1f)
                    setProgress { requested ->
                        if (!requested.isFinite()) return@setProgress false
                        onDrag(requested.coerceIn(0f, 1f))
                        onRelease()
                        true
                    }
                },
        )
        PlayerTimes(
            positionMs = positionMs,
            durationMs = durationMs,
            playing = playing,
            format = format,
            size = timeSize,
            alpha = timeAlpha,
            // The slider's touch band is taller than its bar: the clocks sit back up under it.
            modifier = Modifier.offset(y = (-8).dp),
        )
    }
}

@Composable
private fun PlayerTimes(
    positionMs: () -> Long,
    durationMs: Long,
    playing: Boolean,
    format: (Long) -> String,
    size: TextUnit,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    val at by rememberUpdatedState(positionMs)
    var now by remember { mutableStateOf(at()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Its own clock, slower while paused: a seek under a stopped song still lands on the label.
    LaunchedEffect(playing, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = at()
                delay(if (playing) 250L else 1_000L)
            }
        }
    }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(format(now), color = Color.White.copy(alpha = alpha), fontSize = size, lineHeight = size * 1.1f)
        Text(
            "-" + format((durationMs - now).coerceAtLeast(0L)),
            color = Color.White.copy(alpha = alpha),
            fontSize = size,
            lineHeight = size * 1.1f,
        )
    }
}

/**
 * Previous, play/pause (the largest thing on the page), next: white glyphs, evenly spread.
 * Each player passes the sizes it had (so neither shrinks the other's); [playDisc] puts
 * play/pause on the white disc the Classic player gives it, with the dark glyph that reads on it.
 */
@Composable
fun NowPlayingTransport(
    isPlaying: Boolean,
    isLoading: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    skipSize: Dp = 34.dp,
    playSize: Dp = 54.dp,
    playDisc: Boolean = false,
) {
    // The disc is a step smaller than the bare glyph's footprint: the disc itself is the button.
    val playFootprint = if (playDisc) 64.dp else 76.dp
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (playDisc) 30.dp else 28.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TransportGlyph(
            icon = Icons.Rounded.SkipPrevious,
            contentDescription = stringResource(R.string.immersive_player_previous),
            size = skipSize,
            heightScale = 0.9f,
            onClick = onPrevious,
        )
        // The spinner and the glyph hand over in a fade, in the same footprint: nothing below moves.
        LoadedFade(isLoading, Modifier.size(playFootprint)) { loading ->
            if (loading) {
                Box(Modifier.size(playFootprint), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(if (playDisc) 34.dp else 38.dp))
                }
            } else {
                TransportGlyph(
                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(if (isPlaying) R.string.immersive_player_pause else R.string.immersive_player_play),
                    size = playSize,
                    touchSize = playFootprint,
                    tint = if (playDisc) Color.Black else Color.White,
                    disc = playDisc,
                    onClick = onPlayPause,
                )
            }
        }
        TransportGlyph(
            icon = Icons.Rounded.SkipNext,
            contentDescription = stringResource(R.string.immersive_player_next),
            size = skipSize,
            heightScale = 0.9f,
            onClick = onNext,
        )
    }
}

/** A transport glyph: the touch target takes the press, the icon itself is never clipped. */
@Composable
private fun TransportGlyph(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    onClick: () -> Unit,
    touchSize: Dp = size + 24.dp,
    heightScale: Float = 1f,
    tint: Color = Color.White,
    disc: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(touchSize)
            .clip(CircleShape)
            .then(if (disc) Modifier.background(Color.White) else Modifier)
            // Press feedback on the transport: the glyph takes the finger's press and springs back.
            .immersiveClickable(pressedScale = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        GlyphSwap(icon) { glyph ->
            Icon(
                imageVector = glyph,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier
                    .size(size)
                    .graphicsLayer { scaleY = heightScale },
            )
        }
    }
}

/** The thin volume bar between its two speakers. */
@Composable
fun NowPlayingVolume(
    value: () -> Float,
    onDrag: (Float) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.AutoMirrored.Rounded.VolumeDown,
            contentDescription = stringResource(R.string.immersive_player_volume_down),
            tint = Color.White.copy(alpha = 0.5f),
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(12.dp))
        ThinSlider(
            value = value,
            onValueChange = onDrag,
            onValueChangeFinished = onRelease,
            idleHeight = 4.dp,
            activeHeight = 7.dp,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Icon(
            Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = stringResource(R.string.immersive_player_volume_up),
            tint = Color.White.copy(alpha = 0.5f),
            modifier = Modifier.size(15.dp),
        )
    }
}

/** The star: a song liked is a filled star, a song not liked an outlined one. */
@Composable
fun StarAction(liked: Boolean, onClick: () -> Unit, size: Dp = 25.dp) {
    // Pop on change (a tap, or the state arriving from Spotify): shrink, then spring back.
    val scale = remember { androidx.compose.animation.core.Animatable(1f) }
    val firstShown = remember { booleanArrayOf(true) }
    val reduce = com.music.spotui.ui.look.rememberReduceMotion()
    LaunchedEffect(liked) {
        if (firstShown[0]) { firstShown[0] = false; return@LaunchedEffect }
        if (reduce) return@LaunchedEffect
        scale.snapTo(0.6f)
        scale.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f, stiffness = 600f))
    }
    Box(
        modifier = Modifier
            .size(size + 14.dp)
            .clip(CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (liked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            contentDescription = stringResource(
                if (liked) R.string.remove_from_liked else R.string.aligned_curation_context_menu_item_add_to_liked_songs,
            ),
            tint = Color.White,
            modifier = Modifier
                .size(size)
                .graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        )
    }
}

/** One of the row of glyphs at the foot of the page; lit while what it opens is up. */
@Composable
fun PlayerFootGlyph(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    highlighted: Boolean = false,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                Haptics.click()
                onClick()
            }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = if (highlighted) 1f else 0.72f),
            modifier = Modifier.size(22.dp),
        )
    }
}

/** The foot of the page: lyrics, the output (cast), the queue — and nothing else. */
@Composable
fun NowPlayingActionRow(
    lyricsOpen: Boolean,
    queueOpen: Boolean,
    onLyrics: () -> Unit,
    onDevices: () -> Unit,
    onQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerFootGlyph(
            icon = Icons.Rounded.Lyrics,
            contentDescription = stringResource(if (lyricsOpen) R.string.immersive_player_lyrics_close else R.string.immersive_player_lyrics),
            onClick = onLyrics,
            highlighted = lyricsOpen,
        )
        PlayerFootGlyph(
            icon = Icons.Rounded.Cast,
            contentDescription = stringResource(R.string.immersive_player_devices),
            onClick = onDevices,
        )
        PlayerFootGlyph(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            contentDescription = stringResource(if (queueOpen) R.string.immersive_player_queue_close else R.string.immersive_player_queue),
            onClick = onQueue,
            highlighted = queueOpen,
        )
    }
}
