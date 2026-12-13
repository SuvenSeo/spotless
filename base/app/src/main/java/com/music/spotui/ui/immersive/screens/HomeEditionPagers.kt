/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.di.Haptics
import com.music.spotui.ui.components.titleMarquee
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun HomeItem.editionCredit(): String =
    if (this is HomeItem.Album) artists.ifBlank { subtitle } else cardSubtitle()

@Composable
private fun rememberEditionPager(edition: HomeEdition): PagerState {
    val pager = rememberPagerState { edition.plan.feature.size }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { Haptics.click() } }
    return pager
}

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

@Composable
internal fun Aperture(edition: HomeEdition, header: Dp) {
    val pager = rememberEditionPager(edition)
    val items = edition.plan.feature
    val ink = Immersive.OnArtwork
    val scrim = Immersive.Scrim
    val page = Immersive.Page
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        // A 58 dp play control beside the title can strand a final letter at large text
        // sizes on narrow phones. Share the credit row instead of shrinking accessible type.
        val fontScale = LocalDensity.current.fontScale
        val stackPlay = maxWidth < 360.dp && fontScale >= 1.75f
        val height = (maxWidth * 1.18f).coerceIn(368.dp, 590.dp)
            .coerceAtLeast(header + if (stackPlay) 312.dp else 250.dp)
        val titleSize = if (maxWidth < 360.dp || fontScale > 1.3f) 34 else 44
        val contrast = remember(page, scrim) {
            Brush.verticalGradient(
                0f to scrim.copy(alpha = .84f), .22f to scrim.copy(alpha = .48f),
                .40f to Color.Transparent, .55f to scrim.copy(alpha = .06f),
                .70f to scrim.copy(alpha = .64f), .87f to scrim.copy(alpha = .78f), 1f to page,
            )
        }
        HorizontalPager(
            state = pager, key = { items[it].playUri }, verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth().testTag("home_aperture"),
        ) { i ->
            val item = items[i]
            Box(Modifier.fillMaxWidth().heightIn(min = height).clip(androidx.compose.ui.graphics.RectangleShape)
                .immersiveClickable({ edition.actions.open(item) }, pressedScale = 1f)) {
                EditionArtwork(edition, item.imageUrl, Modifier.matchParentSize().graphicsLayer {
                    if (!edition.reduced) {
                        val delta = pager.getOffsetDistanceInPages(i).coerceIn(-1f, 1f)
                        translationX = -(size.width * delta * .075f * direction)
                        scaleX = 1f + abs(delta) * .15f + (1f - edition.arrival.value) * .045f
                        scaleY = scaleX
                    }
                })
                Box(Modifier.matchParentSize().background(contrast))
                Row(Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(horizontal = Immersive.Gutter)
                    .padding(top = header + 58.dp, bottom = 49.dp).editionArrival(edition, 1),
                    verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Album, null, Modifier.size(16.dp), tint = ink)
                            Text(stringResource(if (item is HomeItem.Album) R.string.home_edition_album_pick
                                else R.string.downloads_kind_playlist),
                                style = Immersive.Caption.homeText().copy(color = ink, fontWeight = FontWeight.Bold))
                        }
                        Text(item.name, style = Immersive.LargeTitle.homeDisplay().copy(color = ink,
                            fontSize = titleSize.sp, lineHeight = (titleSize + 2).sp, letterSpacing = (-.8).sp),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val credit = item.editionCredit()
                        if (stackPlay) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.weight(1f)) { ApertureCredit(credit, ink) }
                                EditionPlay(edition, item, 58.dp)
                            }
                        } else ApertureCredit(credit, ink)
                    }
                    if (!stackPlay) EditionPlay(edition, item, 58.dp, Modifier.padding(bottom = 3.dp))
                }
            }
        }
        PageMarks(pager, edition.reduced, Modifier.align(Alignment.BottomCenter).padding(bottom = 17.dp))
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
    val selected = albums[pager.currentPage.coerceIn(albums.indices)] as HomeItem.Album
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
                val focused by remember(pager, i) { derivedStateOf { pager.settledPage == i } }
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
                        if (pager.currentPage == i) edition.actions.open(item)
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
                Column(Modifier.fillMaxWidth().immersiveClickable({ edition.actions.open(album) })
                    .padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(album.name, Modifier.titleMarquee(), style = Immersive.Title.homeDisplay().copy(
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
