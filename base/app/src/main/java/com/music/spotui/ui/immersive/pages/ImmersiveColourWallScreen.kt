/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import android.text.format.DateUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.di.rememberSpotlessHapticFeedback
import com.music.spotui.ui.components.windowSize
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.motion.CoverCorners
import com.music.spotui.ui.immersive.motion.rememberTravellingCover
import com.music.spotui.ui.immersive.screens.ImmersiveChip
import com.music.spotui.ui.immersive.screens.ImmersiveChipRow
import com.music.spotui.ui.immersive.screens.WallColours
import com.music.spotui.ui.immersive.screens.WallOrder
import com.music.spotui.ui.immersive.screens.editorialArtworkKey
import com.music.spotui.ui.immersive.screens.themedGround
import com.music.spotui.ui.immersive.screens.wallAlbums
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import com.music.spotui.ui.immersive.shell.immersiveGlassSurface
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import com.music.spotui.ui.immersive.shell.immersiveTopBarHeight
import com.music.spotui.ui.look.rememberReduceMotion
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.albumRoute
import com.music.spotui.ui.screens.LibraryItemSheet
import com.music.spotui.ui.viewmodel.LibraryViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * The saved albums as one wall: covers edge to edge, no names and no gaps, ordered by colour or by
 * how long they have been left alone. A band of glass over it holds the whole wall in small, one
 * thin stripe per cover; dragging along it runs through the wall, and the glass takes the colour
 * of the covers in view.
 */
@Composable
internal fun ImmersiveColourWallScreen(navController: NavController) {
    val vm: LibraryViewModel = viewModel()
    val context = LocalContext.current
    val entries by vm.entries.collectAsState()
    val session by LibraryIndex.ready.collectAsState()
    val albums = remember(entries) { wallAlbums((entries as? Response.Success)?.data.orEmpty()) }
    val known by WallColours.known.collectAsState()
    val reading by WallColours.reading.collectAsState()
    LaunchedEffect(session, albums) {
        if (albums.isNotEmpty()) WallColours.prepare(context, albums.map { it.coverUri }, idle = false)
    }
    DisposableEffect(Unit) { onDispose { WallColours.pause() } }

    var neglected by rememberSaveable { mutableStateOf(false) }
    val heard by produceState<Map<String, Long>?>(null, albums, session) {
        value = withContext(Dispatchers.IO) { WallOrder.lastHeard(albums, ListenHistory.all()) }
    }
    val wall = remember(albums, known, neglected, heard) {
        if (neglected) WallOrder.neglectedFirst(albums, { heard?.get(it.spotifyId) ?: 0L }, { it.addedAt })
        else WallOrder.byColour(albums) { known[editorialArtworkKey(it.coverUri)] }
    }
    val stripes = remember(wall, known) { wall.map { known[editorialArtworkKey(it.coverUri)]?.let { c -> Color(c.argb) } } }

    val grid = rememberLazyGridState()
    // The grid follows the first cover it shows, and would run off with it when more colours are
    // read and the wall is put in order again: at its top, it stays at its top.
    val drawn = remember { arrayOfNulls<List<LibraryEntry>>(1) }
    SideEffect {
        if (drawn[0] !== wall) {
            if (drawn[0] != null && grid.firstVisibleItemIndex == 0) grid.requestScrollToItem(0)
            drawn[0] = wall
        }
    }
    // The album under the finger on the band; -1 while none is.
    var scrub by remember { mutableIntStateOf(-1) }
    val focus by remember(wall) {
        derivedStateOf {
            if (scrub in wall.indices) scrub
            else WallOrder.focus(grid.firstVisibleItemIndex, grid.layoutInfo.visibleItemsInfo.size, wall.size)
        }
    }
    val haptic = rememberSpotlessHapticFeedback()
    val moveTo: (Float) -> Unit = { at ->
        val fraction = at.coerceIn(0f, 1f)
        val next = (fraction * (wall.size - 1)).roundToInt()
        // A tick where one family of colour ends and the next begins.
        fun family(i: Int) = stripes.getOrNull(i)?.let { WallOrder.family(it.toArgb()) }
        if (!neglected && scrub >= 0 && family(scrub) != family(next)) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        scrub = next
        grid.requestScrollToItem(WallOrder.firstAt(fraction, grid.layoutInfo.visibleItemsInfo.size, wall.size))
    }

    val reduce = rememberReduceMotion()
    val density = LocalDensity.current
    var bandHeight by remember(density) { mutableStateOf(132.dp) }
    val top = immersiveTopBarHeight() + 8.dp
    var menu by remember { mutableStateOf<LibraryEntry?>(null) }
    val title = stringResource(R.string.wall_title)

    ImmersivePageFrame {
        LazyVerticalGrid(
            columns = GridCells.Fixed((windowSize().widthDp / 112).coerceAtLeast(4)),
            state = grid,
            contentPadding = PaddingValues(top = if (wall.isEmpty()) top else top + bandHeight + 10.dp, bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
        ) {
            if (wall.isEmpty()) item(key = "wall:empty", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                if (entries is Response.Loading) ImmersiveMessageState(stringResource(R.string.wall_loading))
                else ImmersiveMessageState(
                    stringResource(R.string.wall_empty),
                    actionLabel = stringResource(R.string.library_empty_find_music),
                    onAction = { navController.navigate(Routes.Search.route) { launchSingleTop = true } },
                )
            }
            items(wall, key = { it.spotifyId }, contentType = { "cover" }) { album ->
                val travel = rememberTravellingCover(album.coverUri, CoverCorners(0.dp))
                val name = stringResource(R.string.wall_album, album.name, artistOf(album))
                val open = { navController.navigate(albumRoute(album.name, album.artists, album.spotifyId)) }
                ImmersiveCover(
                    album.coverUri,
                    Modifier
                        .animateItem(
                            fadeInSpec = null, fadeOutSpec = null,
                            placementSpec = if (reduce) null else spring(
                                stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold),
                        )
                        .semantics { contentDescription = name }
                        .immersiveClickable(onClick = travel?.opening(open) ?: open, onLongClick = { menu = album }, pressedScale = .94f)
                        .fillMaxWidth().aspectRatio(1f)
                        .then(travel?.artworkModifier() ?: Modifier),
                    shape = RectangleShape,
                    border = false,
                )
            }
        }
        if (wall.isNotEmpty()) {
            val album = wall.getOrNull(focus)
            val light = Immersive.light
            // On the theme's side of the middle, so the theme's own words read on the glass.
            val target = remember(album, stripes, light, Immersive.GlassGround) {
                stripes.getOrNull(focus)?.let { themedGround(it, light, darkMost = .09f, lightLeast = .66f) } ?: Immersive.GlassGround
            }
            val tint by animateColorAsState(target, if (reduce) snap() else tween(260), label = "wall glass")
            Column(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = top).padding(horizontal = 12.dp)
                    .onSizeChanged { bandHeight = with(density) { it.height.toDp() } }
                    .immersiveGlassSurface(RoundedCornerShape(24.dp), tint = tint.copy(alpha = .82f))
                    // A tap on the glass must not open the cover under it.
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                    .padding(top = 6.dp, bottom = 12.dp),
            ) {
                ImmersiveChipRow(horizontalPadding = 12.dp) {
                    ImmersiveChip(stringResource(R.string.wall_by_colour), selected = !neglected) {
                        if (neglected) { neglected = false; grid.requestScrollToItem(0) }
                    }
                    ImmersiveChip(stringResource(R.string.wall_neglected), selected = neglected) {
                        if (!neglected) { neglected = true; grid.requestScrollToItem(0) }
                    }
                }
                val label = album?.let { stringResource(R.string.wall_album, it.name, artistOf(it)) }.orEmpty()
                Text(label, style = Immersive.BodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 4.dp))
                val count = reading
                val under = when {
                    count != null -> stringResource(R.string.wall_reading, count.first, count.second)
                    neglected && heard != null -> {
                        val at = album?.let { heard?.get(it.spotifyId) }
                        if (at == null) stringResource(R.string.wall_never)
                        else stringResource(R.string.wall_last, DateUtils.getRelativeTimeSpanString(
                            at, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString())
                    }
                    else -> null
                }
                if (under != null) Text(under, style = Immersive.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
                WallStrip(stripes, { focus }, label, moveTo) { scrub = -1 }
            }
        }
        ImmersiveTopBar(title = title, collapse = { 1f }, onBack = { navController.navigateUp() })
    }
    menu?.let { LibraryItemSheet(it, onDismiss = { menu = null }, onChanged = { vm.load() }) }
}

private fun artistOf(album: LibraryEntry): String = album.artists.ifBlank { album.subtitle.substringBefore(" • ") }

/** The wall in one line: a stripe for each cover in its colour, and a marker where the wall stands. */
@Composable
private fun WallStrip(stripes: List<Color?>, focus: () -> Int, label: String, onMove: (Float) -> Unit, onLetGo: () -> Unit) {
    val move by rememberUpdatedState(onMove)
    val letGo by rememberUpdatedState(onLetGo)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val name = stringResource(R.string.wall_scrubber)
    val unread = Immersive.PressedFill
    val marker = Immersive.Text
    val halo = Immersive.Page
    val last = (stripes.size - 1).coerceAtLeast(1)
    val at = focus()
    Spacer(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(48.dp)
            .semantics {
                contentDescription = name
                stateDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat() / last, 0f..1f)
                setProgress { value -> move(value); letGo(); true }
            }
            .pointerInput(rtl) {
                fun fraction(x: Float) = (x / size.width.coerceAtLeast(1)).let { if (rtl) 1f - it else it }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    try {
                        move(fraction(down.position.x))
                        drag(down.id) { change ->
                            change.consume()
                            move(fraction(change.position.x))
                        }
                    } finally {
                        letGo()
                    }
                }
            }
            .padding(horizontal = 8.dp)
            .drawWithCache {
                val top = 12.dp.toPx()
                val tall = size.height - 2 * top
                // Never more stripes than there are pixels to draw them in.
                val columns = stripes.size.coerceIn(1, size.width.toInt().coerceAtLeast(1))
                val wide = size.width / columns
                onDrawBehind {
                    for (i in 0 until columns) {
                        val x = if (rtl) size.width - (i + 1) * wide else i * wide
                        drawRect(stripes.getOrNull(i * stripes.size / columns) ?: unread, Offset(x, top), Size(wide + .5f, tall))
                    }
                    val along = (focus().toFloat() / last).let { if (rtl) 1f - it else it } * size.width
                    val round = CornerRadius(4.dp.toPx())
                    drawRoundRect(halo, Offset(along - 4.dp.toPx(), 5.dp.toPx()), Size(8.dp.toPx(), size.height - 10.dp.toPx()), round)
                    drawRoundRect(marker, Offset(along - 2.dp.toPx(), 7.dp.toPx()), Size(4.dp.toPx(), size.height - 14.dp.toPx()), round)
                }
            },
    )
}
