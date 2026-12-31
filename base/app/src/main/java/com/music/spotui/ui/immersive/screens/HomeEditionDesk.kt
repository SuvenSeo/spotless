/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.entity.HomeItem
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.di.Haptics
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveShelfRow
import com.music.spotui.ui.immersive.components.dimmedArt
import com.music.spotui.ui.immersive.components.dimmedUnderWords
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.components.rememberAway
import com.music.spotui.ui.immersive.components.saidAway

private val deskShape = RoundedCornerShape(18.dp)
private val tileCover = RoundedCornerShape(12.dp)

/** Only opaque keys are stored. The actual names, artwork and targets always come from this feed. */
private fun deskKey(owner: String, id: String): String {
    val bytes = java.security.MessageDigest.getInstance("SHA-256").digest("$owner:$id".toByteArray())
    return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
}

@Composable
internal fun RecordDesk(edition: HomeEdition) {
    val pins = edition.plan.shortcuts
    val liked = pins.firstOrNull { it.isLikedTile }
    val token by LibraryIndex.ready.collectAsState()
    val owner = LibraryIndex.ownerKey?.takeIf { token != null && token == LibraryIndex.session }
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("home_desk", Context.MODE_PRIVATE) }
    val originals = remember(pins, owner) {
        val saved = if (owner == null) emptyList() else {
            val identities = pins.associate { deskKey(owner, it.contextUri()) to it.contextUri() }
            prefs.getString(owner, null).orEmpty().split(',').mapNotNull { identities[it] }
        }
        orderedDeskTiles(pins, saved)
    }
    var committed by remember(originals, owner) { mutableStateOf(originals) }
    var tiles by remember(originals, owner) { mutableStateOf(originals) }
    var editing by remember(originals, owner) { mutableStateOf(false) }
    var first by remember(originals, owner) { mutableStateOf<Int?>(null) }
    val reduced = edition.reduced
    BackHandler(editing) { tiles = committed; first = null; editing = false }
    fun edit() {
        if (editing) {
            if (owner != null && token == LibraryIndex.session && owner == LibraryIndex.ownerKey) {
                prefs.edit().putString(owner, tiles.joinToString(",") { deskKey(owner, it.contextUri()) }).apply()
            }
            committed = tiles
        }
        first = null
        editing = !editing
        Haptics.toggle(editing)
    }
    fun tap(index: Int, cover: com.music.spotui.ui.immersive.motion.ImmersiveHomeAlbumCover?) {
        if (index !in tiles.indices) return
        if (!editing) {
            edition.actions.open(tiles[index], cover)
            return
        }
        val from = first
        if (from == null) first = index
        else {
            if (from != index) tiles = tiles.toMutableList().also { java.util.Collections.swap(it, from, index) }
            first = null
        }
        Haptics.click()
    }
    @Composable fun tile(index: Int, modifier: Modifier) {
        if (index >= tiles.size) Spacer(modifier)
        else {
            val item = tiles[index]
            val cover = if (editing) null else edition.albumCover(item)
            DeskTile(edition, index, item, editing, first == index, modifier,
                cover?.artworkModifier() ?: Modifier) { tap(index, cover) }
        }
    }
    Column(Modifier.fillMaxWidth().testTag("home_record_desk").padding(bottom = 13.dp)) {
        EditionHeading(stringResource(R.string.spotless_home_shortcuts), Modifier.editionArrival(edition)) {
            if (tiles.size > 1) EditionTextButton(
                stringResource(if (editing) R.string.done else R.string.curation_actions_edit_button_title),
                Modifier.testTag("home_edit_shortcuts"), ::edit,
            )
        }
        AnimatedVisibility(visible = editing, enter = if (reduced) EnterTransition.None else expandVertically(),
            exit = if (reduced) ExitTransition.None else shrinkVertically()) {
            Text(stringResource(if (first == null) R.string.home_edition_swap else R.string.home_edition_swap_next),
                Modifier.padding(horizontal = Immersive.Gutter).padding(bottom = 10.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }, style = Immersive.Subhead.homeText())
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Immersive.Gutter)) {
            val wideType = LocalDensity.current.fontScale > 1.25f || maxWidth < 300.dp
            val spacing = Arrangement.spacedBy(9.dp)
            Column(Modifier.fillMaxWidth(), verticalArrangement = spacing) {
                val together = !wideType && tiles.size >= 2 && liked != null
                if (together) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = spacing, verticalAlignment = Alignment.CenterVertically) {
                        DeskLiked(edition, liked, Modifier.weight(1f), editing)
                        Column(Modifier.weight(1f), verticalArrangement = spacing) {
                            tile(0, Modifier.fillMaxWidth())
                            tile(1, Modifier.fillMaxWidth())
                        }
                    }
                } else if (liked != null) DeskLiked(edition, liked, Modifier.fillMaxWidth(), editing)
                val offset = if (together) 2 else 0
                if (wideType) {
                    for (i in offset until tiles.size) tile(i, Modifier.fillMaxWidth())
                } else {
                    for (i in offset until tiles.size step 2) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = spacing) {
                            tile(i, Modifier.weight(1f))
                            if (i + 1 < tiles.size) tile(i + 1, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeskLiked(edition: HomeEdition, liked: HomeItem, modifier: Modifier, editing: Boolean) {
    val tracks = edition.library.liked
    val covers = remember(tracks) { likedSleeveCovers(tracks.orEmpty()) }
    val away = rememberAway(liked)
    Column(modifier.editionArrival(edition).frontRowGlass(deskShape).saidAway(away)
        .immersiveClickable({ edition.actions.open(liked) }, enabled = !editing, pressedScale = if (edition.reduced) 1f else .975f)
        .heightIn(min = 133.dp).padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
        // The fan dims as one stack, on a layer tall enough for the corners that hang below its row.
        Box(Modifier.fillMaxWidth().height(70.dp).wrapContentHeight(Alignment.Top, unbounded = true)
            .height(92.dp).dimmedArt(away), contentAlignment = Alignment.TopCenter) {
            if (covers.isEmpty()) LikedSleeve(Modifier.size(61.dp), RoundedCornerShape(9.dp))
            for (i in covers.indices.reversed()) {
                val direction = when (i) { 1 -> -1f; 2 -> 1f; else -> 0f }
                val shape = RoundedCornerShape(9.dp)
                EditionArtwork(edition, covers[i], Modifier.size(if (i == 0) 61.dp else 58.dp)
                    .graphicsLayer {
                        val t = if (edition.reduced) 1f else (edition.arrival.value * 1.28f).coerceAtMost(1f)
                        val fan = t * (2f - t)
                        translationX = direction * fan * 30.dp.toPx()
                        translationY = (if (i == 0) 3.dp else 14.dp).toPx() * fan
                        rotationZ = 13f * direction * fan
                    }.shadow(6.dp, shape).clip(shape).border(1.dp, Immersive.ArtworkEdge, shape),
                    focused = i == 0)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 3.dp)) {
                Text(liked.name, style = Immersive.Body.homeDisplay().copy(fontSize = 14.sp, lineHeight = 17.sp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val count = edition.library.likedCount
                if (count != null) Text(pluralStringResource(R.plurals.liked_songs_header_metadata_text, count, count),
                    style = Immersive.Caption.homeText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (!editing) EditionPlay(edition, liked, 30.dp, solid = true)
        }
    }
}

@Composable
private fun DeskTile(
    edition: HomeEdition, index: Int, item: HomeItem, editing: Boolean, picked: Boolean,
    modifier: Modifier, artwork: Modifier, onClick: () -> Unit,
) {
    val selectedScale = animateFloatAsState(if (picked) .96f else 1f,
        animationSpec = if (edition.reduced) snap() else tween(130), label = "selected shortcut")
    val active = rememberHomeCardPlaying(item.playUri, edition.actions.playing).value
    val shape = deskShape
    val away = rememberAway(item)
    Box(modifier.editionArrival(edition, (index / 2) + 1)
        .graphicsLayer { scaleX = selectedScale.value; scaleY = selectedScale.value }
        .testTag("home_shortcut_$index")
        .frontRowGlass(shape, selected = picked)
        .then(if (picked) Modifier.border(2.dp, HomeAccent, shape) else Modifier)
        .then(if (editing) Modifier.semantics { selected = picked } else Modifier)
        .saidAway(away && !editing)
        .immersiveClickable(onClick, pressedScale = if (edition.reduced) 1f else .96f)) {
        Crossfade(item, animationSpec = if (edition.reduced) snap() else tween(200), label = "swap shortcuts") { tile ->
            Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(7.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                ImmersiveCover(tile.imageUrl, Modifier.size(48.dp).dimmedArt(rememberAway(tile)).then(if (tile == item) artwork else Modifier), tileCover)
                Column(Modifier.weight(1f)) {
                    Text(tile.name, style = Immersive.Body.homeDisplay().copy(fontSize = 14.sp, lineHeight = 18.sp,
                        color = if (active) Immersive.inkOf(HomeAccent) else Immersive.Text),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val byline = tile.editionCredit()
                    if (byline.isNotBlank()) Text(byline, style = Immersive.Caption.homeText(), maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Same feed identity and play action, with a taller triptych on Prism and a pair on Record Desk. */
@Composable
internal fun EditionPicks(edition: HomeEdition, portrait: Boolean) {
    val feed = edition.plan.feature
    val scroll = rememberLazyListState()
    val scrim = Immersive.Scrim
    val ink = Immersive.OnArtwork
    val shape = RoundedCornerShape(21.dp)
    val gradient = remember(scrim, portrait) {
        Brush.verticalGradient(0f to Color.Transparent, .35f to Color.Transparent,
            .62f to scrim.copy(alpha = if (portrait) .38f else .46f),
            .78f to scrim.copy(alpha = .72f), 1f to scrim.copy(alpha = .95f))
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        EditionHeading(edition.plan.heading.ifBlank { stringResource(R.string.spotless_home_front_row) },
            Modifier.editionArrival(edition, if (portrait) 0 else 3))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val typeScale = LocalDensity.current.fontScale
            val count = if (portrait) 3 else 2
            val gap = 9.dp
            val gapPx = with(LocalDensity.current) { gap.roundToPx() }
            val available = maxWidth - Immersive.Gutter * 2 - gap * (count - 1)
            val width = if (portrait) (available / count).coerceIn(if (typeScale > 1.2f) 168.dp else 138.dp, 184.dp)
                else (available / count).coerceIn(159.dp, 235.dp)
            val height = if (portrait) (width * 2f).coerceAtMost(315.dp) else width
            val modifier = if (portrait) Modifier.testTag("home_prism") else Modifier.testTag("home_desk_picks")
            // Focus follows a settled leading edge rather than every cover a fling crosses.
            val focusedIndex by remember(scroll) { derivedStateOf {
                if (scroll.isScrollInProgress) -1 else scroll.layoutInfo.visibleItemsInfo
                    .minByOrNull { kotlin.math.abs(it.offset) }?.index ?: 0
            } }
            ImmersiveShelfRow(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = Immersive.Gutter),
                horizontalArrangement = Arrangement.spacedBy(gap), state = scroll) {
                items(feed.size, key = { feed[it].playUri }) { index ->
                    val item = feed[index]
                    val continuity = edition.albumCover(item)
                    val focused = focusedIndex == index
                    val title = if (portrait) 22 else 18
                    val away = rememberAway(item)
                    Box(Modifier.width(width).heightIn(min = height)
                        .editionArrival(edition, index + if (portrait) 1 else 4)
                        .clip(shape).background(Immersive.Raised).border(1.dp, Immersive.ArtworkEdge, shape)
                        .saidAway(away)
                        .immersiveClickable({ edition.actions.open(item, continuity) }, pressedScale = if (edition.reduced) 1f else .965f)) {
                        val art = Modifier.matchParentSize().dimmedUnderWords(away).then(continuity?.artworkModifier() ?: Modifier)
                        EditionArtwork(edition, item.imageUrl, art.graphicsLayer {
                            if (portrait && !edition.reduced) {
                                scaleX = 1.07f
                                scaleY = scaleX
                                translationX = prismCoverShift(
                                    size.width, gapPx, index - scroll.firstVisibleItemIndex,
                                    scroll.firstVisibleItemScrollOffset,
                                )
                            }
                        }, focused && (portrait || edition.plan.shortcuts.isEmpty()))
                        Box(Modifier.matchParentSize().background(gradient))
                        if (!portrait) EditionPlay(edition, item, 35.dp, Modifier.align(Alignment.TopEnd).padding(5.dp))
                        Column(Modifier.fillMaxWidth().align(Alignment.BottomStart)
                            .padding(horizontal = if (portrait) 8.dp else 13.dp)
                            .padding(top = if (portrait) 64.dp else 68.dp, bottom = 16.dp),
                            horizontalAlignment = if (portrait) Alignment.CenterHorizontally else Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (portrait) EditionPlay(edition, item, 35.dp)
                            val alignment = if (portrait) TextAlign.Center else TextAlign.Start
                            Text(item.name, style = Immersive.Title.homeDisplay().copy(color = ink, fontSize = title.sp,
                                lineHeight = (title + 2).sp),
                                maxLines = if (portrait && item.name.none(Char::isWhitespace)) 1 else 2,
                                textAlign = alignment, overflow = TextOverflow.Ellipsis)
                            val byline = item.editionCredit()
                            if (byline.isNotBlank()) Text(byline, style = Immersive.Caption.homeText().copy(
                                color = ink.copy(alpha = .90f)), maxLines = 2, textAlign = alignment, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** A lazy row advances its first index after the card *and* its gap. Use that same pitch
 * for parallax so the artwork does not jump back a fraction of a pixel at every handoff. */
internal fun prismCoverShift(width: Float, gap: Int, relativeIndex: Int, offset: Int): Float {
    val position = (relativeIndex - offset / (width + gap).coerceAtLeast(1f)).coerceIn(-1f, 3f)
    return -width * .016f * (position - 1)
}
