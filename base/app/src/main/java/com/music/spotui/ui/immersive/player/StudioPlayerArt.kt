/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import android.graphics.drawable.Drawable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.bumptech.glide.integration.compose.RequestBuilderTransform
import com.bumptech.glide.integration.compose.placeholder
import com.music.spotui.data.art.Artwork
import com.music.spotui.ui.components.SongBlendCover
import com.music.spotui.ui.look.rememberArtworkColors
import com.music.spotui.ui.look.rememberReduceMotion
import kotlin.math.abs
import kotlin.math.roundToInt

private const val STUDIO_ART_PX = 1024
private val PeekRequest: RequestBuilderTransform<Drawable> = { it.override(640) }
private val BlendRequest: RequestBuilderTransform<Drawable> = { it.override(STUDIO_ART_PX) }
private val SleeveShape = RoundedCornerShape(14.dp)
private val Graphite = Color(0xFF171019)

@Composable
internal fun StudioSleeves(
    state: ImmersivePlayerState,
    actions: ImmersivePlayerActions,
    nextArtwork: String,
    side: Dp,
    left: Dp,
    artTop: Dp,
    scroll: ScrollState,
    dock: FluidPlayerDock?,
    swipe: TrackSwipe,
    /** The tap on the front sleeve: the cover alone, and back. */
    onCover: Modifier = Modifier,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val direction = if (rtl) -1 else 1
    // From the middle of this sleeve to the middle of the next one: a landed pull goes exactly there.
    val step = side * SLEEVE_STEP
    val stepPx = with(LocalDensity.current) { step.toPx() }
    swipe.stageWidth = stepPx.roundToInt()
    val frontInset = side * .14444f
    val sleeveWidth = side - frontInset * 2f
    val playableArtwork = state.coverUrl.ifBlank { state.fallbackCoverUrl }.takeIf(String::isNotBlank)
    val artIdentity = state.fallbackCoverUrl.ifBlank { state.coverUrl }
    val artLabel = stringResource(R.string.fullbleed_artwork_description)
    val bodyPalette = rememberStudioSleevePalette(playableArtwork)
    val artwork = Modifier.size(sleeveWidth)
    // The finger carries this sleeve away and the neighbour's into its place (see [TrackSwipe]).
    Box(
        Modifier.fillMaxWidth().height(side)
            .swipeToChangeTrack(enabled = true, actions = actions, swipe = swipe, direction = direction)
            .testTag("studio_sleeves"),
    ) {
        val deckWidth = side / .6923f
        val physicalLeft = if (rtl) (deckWidth - left - side).coerceAtLeast(0.dp) else left
        Box(
            Modifier.offset(x = left, y = 0.dp).size(side).graphicsLayer {
                translationX = swipe.offset * direction
            }.then(onCover),
        ) {
            val discPeek = side * .078f
            StudioVinyl(
                Modifier.offset(x = discPeek, y = 1.dp).fillMaxSize().studioFade(dock),
                state.playing && !state.buffering, direction,
            )
            StudioJacket(Modifier.fillMaxSize().studioFade(dock), bodyPalette)
            Box(
                Modifier.offset(x = frontInset, y = frontInset).then(artwork)
                    .dockSleeve(dock, { (physicalLeft + frontInset).toPx() },
                        { (artTop + frontInset).toPx() - scroll.value })
                    .then(if (dock?.continuousDock == true) Modifier.drawWithContent {
                        with(dock) { drawContinuityArtwork(artIdentity) }
                        drawContent()
                    } else Modifier),
            ) {
                PlayerCover(
                    url = playableArtwork.orEmpty(), fallbackUrl = state.fallbackCoverUrl, decodePx = STUDIO_ART_PX,
                    contentDescription = artLabel,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        alpha = dock?.heroOpacity(artIdentity) ?: 1f
                    },
                    skip = swipe.side != 0 || state.blend != null,
                )
                SongBlendCover(
                    state.blend, Modifier.fillMaxSize().graphicsLayer {
                        alpha = dock?.heroOpacity(artIdentity) ?: 1f
                    }, BlendRequest,
                )
                Box(
                    Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = .84f))
                        .studioFade(dock),
                )
            }
        }
        val nextPalette = rememberStudioSleevePalette(nextArtwork.ifBlank { null })
        if (nextArtwork.isNotBlank()) {
            val nextLabel = stringResource(R.string.immersive_player_next)
            // Only the beginning of the next card is seen. A careful tap uses the same Next
            // action as the transport. When nothing is queued there's no fictional artwork.
            StudioNeighbour(
                nextArtwork, nextPalette, side,
                Modifier.offset(x = left).graphicsLayer {
                    translationX = (stepPx + swipe.offset) * direction
                    val near = (-swipe.offset / stepPx).coerceIn(0f, 1f)
                    scaleX = NEXT_SLEEVE_SCALE + (1f - NEXT_SLEEVE_SCALE) * near
                    scaleY = scaleX
                    // Once a pull has landed this is the song after it: it comes up as that cover settles.
                    alpha = if (swipe.side != 0 && swipe.peek != null && swipe.peekOffset() == 0f) 1f - swipe.peekAlpha() else 1f
                }.studioFade(dock)
                    .clickable(role = Role.Button, onClickLabel = nextLabel, onClick = actions.next),
            )
        }
        val peek = swipe.peek
        if (swipe.side != 0 && peek != null) {
            val url = peek.coverUri.takeIf(String::isNotBlank)?.let { Artwork.cover(null, it) }
            // The next sleeve is already on the table: its paper is known, and must not change colour in the hand.
            val known = remember(peek) { nextPalette.takeIf { url == nextArtwork } }
            StudioNeighbour(
                url, known ?: rememberStudioSleevePalette(url), side,
                Modifier.offset(x = left).graphicsLayer {
                    val apart = swipe.peekOffset()
                    translationX = apart * direction
                    scaleX = 1f - (1f - NEXT_SLEEVE_SCALE) * (abs(apart) / stepPx).coerceIn(0f, 1f)
                    scaleY = scaleX
                    alpha = swipe.peekAlpha()
                }.studioFade(dock).clearAndSetSemantics {},
            )
        }
    }
}

/** From this sleeve's middle to the next one's, in sleeves. */
private const val SLEEVE_STEP = 1.0855f

/** How big the next sleeve lies beside this one. */
private const val NEXT_SLEEVE_SCALE = .808f

/** Another song's sleeve, drawn at this one's size and scaled by whoever places it. */
@Composable
private fun StudioNeighbour(url: String?, palette: SleevePalette, side: Dp, modifier: Modifier) {
    Box(modifier.size(side)) {
        StudioJacket(Modifier.fillMaxSize(), palette, small = true)
        val inset = side * .14444f
        StudioCover(
            url, Modifier.offset(x = inset, y = inset).size(side - inset * 2f)
                .border(1.dp, Color.White.copy(alpha = .8f)),
            null, PeekRequest,
        )
    }
}

private data class SleevePalette(val highlight: Color, val middle: Color, val low: Color)

@Composable
private fun rememberStudioSleevePalette(url: String?): SleevePalette {
    val palette = rememberArtworkColors(url).colors
    return remember(palette, url.isNullOrBlank()) {
        val pigments = palette.filter { color ->
            val chroma = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)
            chroma > .07f && maxOf(color.red, color.green, color.blue) > .20f
        }
        val cool = pigments.maxByOrNull { it.blue + .45f * it.green - .42f * it.red }
        val warm = pigments.maxByOrNull { it.red + .15f * it.blue - .28f * it.green }
        val middle = cool ?: warm ?: Color(0xFF68727C)
        val bottom = warm ?: middle
        SleevePalette(
            highlight = lerp(middle, Color(0xFFF2EAED), .40f),
            middle = lerp(middle, Color(0xFF383146), .32f),
            low = lerp(bottom, Graphite, .68f),
        )
    }
}

/** A single cached pigment brush, not a full-screen blur or a duplicate oversized image. */
@Composable
private fun StudioJacket(modifier: Modifier, palette: SleevePalette, small: Boolean = false) {
    Box(
        modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val foot = Offset(w * .51f, h * .966f)
            val shade = Brush.radialGradient(
                0f to palette.low.copy(alpha = .48f),
                .61f to palette.low.copy(alpha = .22f),
                1f to Color.Transparent,
                center = foot, radius = w * .54f,
            )
            onDrawBehind {
                if (!small) scale(scaleX = .94f, scaleY = .31f, pivot = foot) {
                    drawCircle(shade, radius = w * .55f, center = foot)
                }
            }
        },
    ) {
        Box(
            Modifier.fillMaxSize().shadow(if (small) 2.dp else 6.dp, SleeveShape, clip = false)
                .clip(SleeveShape)
                .drawWithCache {
                    val paper = Brush.linearGradient(
                        0f to palette.highlight,
                        .44f to palette.middle,
                        1f to palette.low,
                        start = Offset(size.width * .25f, 0f),
                        end = Offset(size.width * .72f, size.height),
                    )
                    val reflected = Brush.radialGradient(
                        colors = listOf(palette.highlight.copy(alpha = .28f), Color.Transparent),
                        center = Offset(size.width * .87f, 0f), radius = size.width * .76f,
                    )
                    onDrawBehind { drawRect(paper); drawRect(reflected) }
                },
        ) {
            Row(
                Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(13.dp)) {
                    val stroke = Stroke(.75.dp.toPx())
                    drawCircle(Color.White.copy(alpha = .92f), radius = size.minDimension * .41f, style = stroke)
                    drawCircle(Color.White.copy(alpha = .92f), radius = size.minDimension * .169f, style = stroke)
                    drawCircle(Color.White.copy(alpha = .62f), radius = size.minDimension * .29f, style = stroke)
                }
                Text(
                    stringResource(R.string.app_name), Modifier.padding(start = 3.dp),
                    style = TextStyle(color = Color.White, fontFamily = StudioPlayerPaint.Fonts.display,
                        fontWeight = FontWeight.Medium, fontSize = 8.sp, lineHeight = 11.sp),
                    maxLines = 1,
                )
            }
            Canvas(Modifier.align(Alignment.BottomCenter).padding(bottom = 11.dp).size(27.dp, 15.dp)) {
                val stroke = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val mark = Path().apply {
                    moveTo(size.width * .05f, size.height * .16f)
                    lineTo(size.width * .44f, size.height * .81f)
                    lineTo(size.width * .67f, size.height * .44f)
                    moveTo(size.width * .30f, size.height * .56f)
                    lineTo(size.width * .54f, size.height * .16f)
                    lineTo(size.width * .95f, size.height * .81f)
                    moveTo(size.width * .43f, size.height * .33f)
                    lineTo(size.width * .68f, size.height * .70f)
                }
                drawPath(mark, color = Color.White.copy(alpha = .95f), style = stroke)
            }
        }
    }
}

@Composable
private fun StudioVinyl(modifier: Modifier, playing: Boolean, direction: Int) {
    // The record slides out of its jacket a little while it plays.
    val out = animateFloatAsState(
        if (playing) 1f else 0f, if (rememberReduceMotion()) snap() else spring(dampingRatio = .8f, stiffness = 260f),
        label = "studioVinyl",
    )
    Box(
        modifier.drawWithCache {
            val r = size.minDimension * .497f
            val c = Offset(size.width * .5f, size.height * .5f)
            val sheen = Brush.sweepGradient(
                0f to Color(0xFF080808), .10f to Color(0xFF27272A), .18f to Color(0xFF151517),
                .28f to Color(0xFF070708), .44f to Color(0xFF111112), .52f to Color(0xFF050507),
                .72f to Color(0xFF2E2E32), .81f to Color(0xFF090909), 1f to Color(0xFF080808),
                center = c,
            )
            onDrawBehind {
                val shift = 2.dp.toPx() * direction * out.value
                val where = c + Offset(shift, 0f)
                drawCircle(sheen, r, where)
                val groove = Color.White.copy(alpha = .057f)
                val line = Stroke(.55.dp.toPx())
                for (i in 2..26) drawCircle(groove, r * (1f - i * .0145f), where, style = line)
            }
        },
    )
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun StudioCover(
    url: String?, modifier: Modifier, description: String?,
    request: RequestBuilderTransform<Drawable>,
) {
    GlideImage(
        model = url, contentDescription = description, contentScale = ContentScale.Crop,
        loading = placeholder(R.drawable.placeholder), failure = placeholder(R.drawable.placeholder),
        modifier = modifier, requestBuilderTransform = request,
    )
}
