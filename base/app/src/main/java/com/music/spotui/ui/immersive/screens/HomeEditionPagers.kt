/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.preferences.SolidSurfacesPref
import com.music.spotui.ui.components.titleMarquee
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun HomeItem.editionCredit(): String =
    if (this is HomeItem.Album) artists.ifBlank { subtitle } else cardSubtitle()

@Composable
private fun rememberEditionPager(edition: HomeEdition): PagerState =
    rememberPagerState { edition.plan.feature.size }

/** Continuous progress follows the finger; the pager itself owns gesture/accessibility actions. */
@Composable
private fun PageMarks(pager: PagerState, reduced: Boolean, modifier: Modifier) {
    if (pager.pageCount < 2) return
    val ink = Immersive.Text
    Canvas(modifier.width((pager.pageCount * 11 + 11).dp).height(5.dp)) {
        val current = pager.currentPage + if (reduced) 0f else pager.currentPageOffsetFraction
        var start = 0f
        for (i in 0 until pager.pageCount) {
            val proximity = (1f - abs(current - i)).coerceIn(0f, 1f)
            val width = (5f + 11f * proximity).dp.toPx()
            val x = if (layoutDirection == LayoutDirection.Ltr) start else size.width - start - width
            drawRoundRect(ink.copy(alpha = .31f + .69f * proximity), Offset(x, 0f),
                Size(width, size.height), CornerRadius(size.height / 2))
            start += width + 6.dp.toPx()
        }
    }
}

/** One sharp cover plus its small, cache-only edge continuation. Same square, crop and
 * artwork origin as before; the top can carry the cover color without hiding its lettering. */
@Composable
private fun ApertureCover(
    cover: String, top: Dp, overlap: Dp, frame: Modifier, artwork: (Dp) -> Modifier, continuity: Modifier,
    rims: MutableMap<Int, IntArray>?, index: Int,
) {
    var ready by remember(cover) { mutableStateOf(false) }
    Box(frame.padding(top = top).clipToBounds().testTag("home_aperture_art").then(continuity)) {
        // A square request anchored at its *top*, not a center-crop to a portrait header.
        // The lower margin may fall behind the caption. No stretch, no baked-in artwork.
        FrontRowSharpArtwork(cover, { ready = true }, Modifier.fillMaxWidth()
            .wrapContentHeight(align = Alignment.Top, unbounded = true).aspectRatio(1f)
            .then(artwork(0.dp)).background(Immersive.Raised))
    }
    if (top <= 0.dp) return // Offline downloads already placed this card below the header.
    val sample = rememberApertureGradient(cover.takeIf { ready })
    val strip = Modifier.fillMaxWidth().height(top + overlap).then(artwork(top))
    if (sample == null || sample.isRecycled) {
        // Loading, a cache miss or Solid surfaces: never show a different cover's colour.
        val raised = Immersive.Raised
        Box(strip.background(remember(raised, top, overlap) {
            Brush.verticalGradient(0f to raised, top / (top + overlap) to raised,
                1f to raised.copy(alpha = 0f))
        }))
        return
    }
    if (rims != null && sample.width == ApertureOptics.EDGE && sample.height == ApertureOptics.EDGE) DisposableEffect(rims, sample, index) {
        // Only two columns of the 64px cache-only sample. Never retain Glide's pooled bitmap.
        val n = ApertureOptics.EDGE
        val rim = IntArray(2 * n)
        sample.getPixels(rim, 0, 1, 0, 0, 1, n)
        sample.getPixels(rim, n, 1, n - 1, 0, 1, n)
        rims[index] = rim
        onDispose { if (rims[index] === rim) rims.remove(index) }
    }
    val image = remember(sample) { sample.asImageBitmap() }
    // Neighbouring bands share one pixel boundary and a matching row. The second band's
    // alpha is in the bitmap; no saveLayer, per-frame blur or whole-cover mask is required.
    Canvas(strip) {
        if (!sample.isRecycled) drawApertureField(image, top, 0, size.width.toInt(), 1f)
    }
}

// The optical strip and moving join use exactly the same integral seam at every density.
private fun DrawScope.drawApertureField(image: ImageBitmap, top: Dp, x: Int, width: Int, opacity: Float) {
    val join = top.roundToPx()
    val tail = size.height.toInt() - join
    if (width <= 0 || join <= 0 || tail <= 0) return
    val split = ApertureOptics.HEADER
    drawImage(image, srcOffset = IntOffset.Zero, srcSize = IntSize(image.width, split),
        dstOffset = IntOffset(x, 0), dstSize = IntSize(width, join), alpha = opacity)
    drawImage(image, srcOffset = IntOffset(0, split), srcSize = IntSize(image.width, image.height - split),
        dstOffset = IntOffset(x, join), dstSize = IntSize(width, tail), alpha = opacity)
}

/** One small, stationary texture per adjacent pair, not a live screen blur or another
 * background request. The pager still owns velocity, cancellation, focus and hit testing. */
@Composable
private fun ApertureJoins(pager: PagerState, rims: Map<Int, IntArray>, header: Dp, overlap: Dp) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    for (index in 0 until pager.pageCount - 1) {
        val left = rims[if (rtl) index + 1 else index] ?: continue
        val right = rims[if (rtl) index else index + 1] ?: continue
        val texture = remember(left, right) {
            Bitmap.createBitmap(ApertureOptics.blendRims(left, right), ApertureOptics.JOIN,
                ApertureOptics.EDGE, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
        Canvas(Modifier.fillMaxWidth().height(header + overlap).clipToBounds()) {
            val travel = (pager.currentPage - index) + pager.currentPageOffsetFraction
            val opacity = ApertureOptics.joinStrength(travel)
            if (opacity == 0f) return@Canvas
            val seam = size.width * if (rtl) travel else 1f - travel
            val half = (size.width * .20f).roundToInt().coerceAtLeast(1)
            drawApertureField(texture, header, seam.roundToInt() - half, 2 * half, opacity)
        }
    }
}

/** One contrast ramp across the physical cover join, not a full-width glass plate.
 * Cached stops scale with the measured header and never depend on the scroll frame. */
@Composable
internal fun ApertureHeaderVeil(header: Dp, tail: Dp) {
    if (header <= 0.dp || tail <= 0.dp || SolidSurfacesPref.on) return
    val light = Immersive.light
    val tone = if (light) Color.White else Color.Black
    Box(Modifier.fillMaxWidth().height(header + tail).drawWithCache {
        val h = header.roundToPx().toFloat()
        val remaining = (size.height - h).coerceAtLeast(0f)
        val n = 16
        val stops = Array(2 * n + 1) { i ->
            val y = if (i <= n) h * i / n else h + remaining * (i - n) / n
            y.div(size.height.coerceAtLeast(1f)).coerceIn(0f, 1f) to
                tone.copy(alpha = ApertureOptics.veilAlpha(y, h, remaining, light))
        }
        val veil = Brush.verticalGradient(*stops)
        onDrawBehind { drawRect(veil) }
    })
}

@Composable
internal fun Aperture(edition: HomeEdition, header: Dp) {
    val pager = rememberEditionPager(edition)
    val items = edition.plan.feature
    val rims = if (edition.fluid && header > 0.dp && items.size > 1)
        remember(items, Immersive.light) { mutableStateMapOf<Int, IntArray>() } else null
    val ink = Immersive.OnArtwork
    val scrim = Immersive.Scrim
    val page = Immersive.Page
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        val fontScale = LocalDensity.current.fontScale
        val stackPlay = maxWidth < 360.dp && fontScale >= 1.75f
        val overlap = maxWidth * ApertureOptics.OVERLAP
        val height = header + (maxWidth * .80f).coerceIn(274.dp, 520.dp)
        val titleSize = (maxWidth.value * .072f).coerceIn(26f, 34f)
        // The fade belongs to the caption, not a percentage of the screen: tall type can
        // grow into more page space rather than covering the focal part of the sleeve.
        val contrast = remember(page, scrim) {
            Brush.verticalGradient(
                0f to scrim.copy(alpha = 0f), .35f to scrim.copy(alpha = .70f),
                .75f to scrim.copy(alpha = .86f), 1f to page,
            )
        }
        HorizontalPager(
            state = pager, key = { items[it].playUri }, verticalAlignment = Alignment.Top,
            modifier = Modifier.fillMaxWidth().testTag("home_aperture"),
        ) { i ->
            val item = items[i]
            val continuity = edition.albumCover(item)
            val kind = stringResource(if (item is HomeItem.Album) R.string.home_edition_album_pick
                else R.string.downloads_kind_playlist)
            Box(Modifier.fillMaxWidth().heightIn(min = height).clipToBounds()
                .immersiveClickable({ edition.actions.open(item, continuity) }, pressedScale = 1f)
                .semantics { stateDescription = kind }) {
                // Both layers pivot on the same seam, even while dragging or zooming in.
                ApertureCover(item.imageUrl, header, overlap,
                    Modifier.matchParentSize(), { pivot ->
                        Modifier.graphicsLayer {
                            if (!edition.reduced) {
                                val delta = pager.getOffsetDistanceInPages(i).coerceIn(-1f, 1f)
                                transformOrigin = TransformOrigin(.5f, pivot.roundToPx() / size.height.coerceAtLeast(1f))
                                translationX = -(size.width * delta * .075f * direction)
                                scaleX = 1f + abs(delta) * .15f + (1f - edition.arrival.value) * .045f
                                scaleY = scaleX
                            }
                        }
                    }, continuity?.artworkModifier() ?: Modifier, rims, i)
                Row(Modifier.fillMaxWidth().align(Alignment.BottomStart)
                    .padding(top = header + 76.dp).background(contrast)
                    .padding(horizontal = Immersive.Gutter).padding(top = 58.dp, bottom = 31.dp),
                    verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f).editionArrival(edition, 1),
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        val wrapTitle = edition.reduced || fontScale > 1.3f
                        val marquee = !wrapTitle && !pager.isScrollInProgress && pager.settledPage == i &&
                            !com.music.spotui.ui.navigation.PlayerSheet.covering.value
                        Text(item.name, Modifier.titleMarquee(enabled = marquee),
                            style = Immersive.LargeTitle.homeDisplay().copy(color = ink,
                                fontSize = titleSize.sp, lineHeight = (titleSize + 3f).sp, letterSpacing = (-.6).sp),
                            maxLines = if (wrapTitle) 2 else 1, overflow = TextOverflow.Ellipsis)
                        val credit = item.editionCredit()
                        if (stackPlay) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.weight(1f)) { ApertureCredit(credit, ink) }
                                EditionPlay(edition, item, 52.dp)
                            }
                        } else ApertureCredit(credit, ink)
                    }
                    if (!stackPlay) EditionPlay(edition, item, 52.dp, Modifier.editionArrival(edition, 1))
                }
            }
        }
        if (rims != null) ApertureJoins(pager, rims, header, overlap)
        ApertureHeaderVeil(header, maxWidth * ApertureOptics.VEIL_TAIL)
        PageMarks(pager, edition.reduced, Modifier.align(Alignment.BottomCenter).padding(bottom = 11.dp))
    }
}

@Composable
private fun ApertureCredit(credit: String, ink: Color) {
    if (credit.isNotBlank()) Text(credit, style = Immersive.Subhead.homeText().copy(color = ink.copy(alpha = .93f)),
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** A real sleeve is the record's label. No timer or endless rotation while Home is idle. */
@Composable
private fun Vinyl(modifier: Modifier) {
    val vinyl = remember { Brush.sweepGradient(listOf(
        Color(0xff101014), Color(0xff38363f), Color(0xff151519), Color(0xff08080a),
        Color(0xff2d2c34), Color(0xff111116), Color(0xff09090c), Color(0xff101014),
    )) }
    Canvas(modifier) {
        val r = size.minDimension / 2
        drawCircle(vinyl, r)
        drawCircle(Color(0xff030305), r * .987f, style = Stroke(2.dp.toPx()))
        drawCircle(Color(0xffaeabbc).copy(alpha = .40f), r * .995f, style = Stroke(.6.dp.toPx()))
        val groove = Stroke(.48.dp.toPx())
        repeat(34) { i ->
            drawCircle(Color(0xffe6e4fa).copy(alpha = if (i % 8 == 0) .18f else .068f),
                r * (.95f - i * .018f), style = groove)
        }
    }
}

@Composable
internal fun ListeningRoom(edition: HomeEdition) {
    val albums = edition.plan.feature
    val pager = rememberEditionPager(edition)
    val scope = rememberCoroutineScope()
    // One settled sleeve owns both the title and the shared element. A fast swipe
    // must not crossfade every intermediate record or arm a stale destination.
    val selected = albums[pager.settledPage.coerceIn(albums.indices)] as HomeItem.Album
    val continuity = edition.albumCover(selected)
    val page = Immersive.Page
    val ink = Immersive.Text
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(Modifier.fillMaxWidth().padding(bottom = 13.dp).editionArrival(edition)) {
        EditionHeading(stringResource(R.string.home_edition_shelf))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val sleeve = (maxWidth * .538f).coerceAtMost(296.dp)
            val span = sleeve * 1.30f
            val gap = ((maxWidth - span) / 2).coerceAtLeast(0.dp)
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(45.dp).background(
                Brush.verticalGradient(0f to Color.Transparent, .67f to ink.copy(alpha = .16f),
                    .74f to ink.copy(alpha = .41f), .77f to lerp(page, ink, .17f), .84f to page.copy(alpha = .7f), 1f to Color.Transparent)))
            HorizontalPager(
                state = pager, key = { albums[it].playUri }, contentPadding = PaddingValues(horizontal = gap),
                pageSpacing = 5.dp, modifier = Modifier.fillMaxWidth().testTag("home_listening_room"),
            ) { i ->
                val item = albums[i] as HomeItem.Album
                val focused = selected.id == item.id
                Box(Modifier.fillMaxWidth().padding(top = 13.dp, bottom = 27.dp).height(sleeve)
                    .graphicsLayer {
                        if (!edition.reduced) {
                            val delta = pager.getOffsetDistanceInPages(i).coerceIn(-1f, 1f)
                            scaleX = 1f - .20f * abs(delta)
                            scaleY = scaleX
                            rotationY = (if (rtl) -1 else 1) * delta * 26f
                            cameraDistance = 10f * density
                            alpha = 1f - abs(delta) * .30f
                        }
                    }
                    .immersiveClickable(onClick = {
                        if (focused && !pager.isScrollInProgress) edition.actions.open(item, continuity)
                        else scope.launch {
                            if (edition.reduced) pager.scrollToPage(i) else pager.animateScrollToPage(i)
                        }
                    }, onLongClick = { edition.actions.menu(item) }, pressedScale = if (edition.reduced) 1f else .975f)
                    .semantics { contentDescription = item.name }) {
                    Vinyl(Modifier.size(sleeve * .963f).align(Alignment.CenterEnd).graphicsLayer {
                        if (!edition.reduced) {
                            val distance = pager.getOffsetDistanceInPages(i).coerceIn(-1f, 1f)
                            val slide = maxOf(1f - edition.arrival.value, abs(distance))
                            translationX = size.width * .28f * slide * if (rtl) 1f else -1f
                            rotationZ = (1f - slide) * 27f
                        }
                    })
                    val shape = RoundedCornerShape(10.dp)
                    EditionArtwork(edition, item.imageUrl,
                        Modifier.size(sleeve).align(Alignment.CenterStart).shadow(13.dp, shape)
                            .then(if (focused && continuity != null) continuity.artworkModifier() else Modifier)
                            .clip(shape).border(1.dp, Immersive.ArtworkEdge, shape),
                        focused = focused)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter)
            .editionArrival(edition, 2), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            Box(Modifier.size(48.dp).testTag("home_album_menu")
                .immersiveClickable({ edition.actions.menu(selected) }, pressedScale = if (edition.reduced) 1f else .92f),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(42.dp).frontRowGlass(CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MoreHoriz, stringResource(R.string.immersive_shell_more), tint = ink)
                }
            }
            val reduced = edition.reduced
            Crossfade(selected, animationSpec = if (reduced) snap() else tween(190), label = "sleeve label",
                modifier = Modifier.weight(1f, fill = false).width(218.dp)) { album ->
                val active = album.id == selected.id && !pager.isScrollInProgress
                Column(Modifier.fillMaxWidth().immersiveClickable({ edition.actions.open(album, continuity) }, enabled = active)
                    .padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val marquee = active && !com.music.spotui.ui.navigation.PlayerSheet.covering.value
                    Text(album.name, Modifier.titleMarquee(enabled = marquee), style = Immersive.Title.homeDisplay().copy(
                        fontSize = 28.sp, lineHeight = 33.sp), maxLines = if (reduced) 2 else 1,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    val credit = album.editionCredit()
                    if (credit.isNotBlank()) Text(credit, style = Immersive.Subhead.homeText(), maxLines = 2,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
            EditionPlay(edition, selected, 42.dp, solid = true)
        }
        PageMarks(pager, edition.reduced, Modifier.align(Alignment.CenterHorizontally).padding(top = 13.dp, bottom = 4.dp))
    }
}
