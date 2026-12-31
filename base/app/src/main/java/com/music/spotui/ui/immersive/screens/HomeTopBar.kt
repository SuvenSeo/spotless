/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.data.api.ProfileCache
import com.music.spotui.data.entity.HomeSubChips
import com.music.spotui.data.local.MessageStore
import com.music.spotui.data.preferences.HomeHeader
import com.music.spotui.di.Haptics
import com.music.spotui.ui.components.safeTopPadding
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.shell.ImmersiveBell
import com.music.spotui.ui.immersive.shell.ImmersiveHeaderContentHeight
import com.music.spotui.ui.immersive.shell.ImmersiveTopGlass
import com.music.spotui.ui.immersive.shell.LocalImmersiveHaze
import com.music.spotui.ui.immersive.shell.immersiveBrowsingChromeSurface
import com.music.spotui.ui.look.rememberFluidMotion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

internal fun estimatedHomeBarHeight(style: HomeHeader) = ImmersiveHeaderContentHeight + when (style) {
    HomeHeader.GLASS_RAIL -> 60.dp
    HomeHeader.UNDERLINE -> 51.dp
    else -> 0.dp
}

internal data class HeaderFilter(val key: String, val label: String) {
    val tag: String get() = "home_header_filter_" + key.ifEmpty { "all" }
}

/** The same Spotify facets (including dynamic child chips) as the original Home. */
internal fun headerFilters(facet: String, labels: Map<String, String>, podcasts: Boolean): List<HeaderFilter> {
    val parent = HomeSubChips.parentOf(facet) ?: facet
    val main = listOfNotNull("", "music-chip", "podcasts-chip".takeIf { podcasts },
        "audiobooks-chip".takeIf { podcasts })
    return buildList {
        main.forEach { key -> labels[key]?.takeIf { it.isNotBlank() }?.let { add(HeaderFilter(key, it)) } }
        if (parent in main) HomeSubChips.byParent[parent].orEmpty().forEach { (key, label) ->
            if (key.isNotBlank() && label.isNotBlank()) add(HeaderFilter(key, label))
        }
    }.distinctBy { it.key }
}

@Composable
internal fun AlternateHomeHeader(
    style: HomeHeader, title: String, previous: Boolean, facet: String,
    labels: Map<String, String>, podcasts: Boolean, select: (String) -> Unit,
    collapse: () -> Float, reduced: Boolean,
    friends: () -> Unit, inbox: () -> Unit, profile: () -> Unit, onMeasured: (Int) -> Unit,
    liftAperture: Boolean = false,
) {
    val choices = headerFilters(facet, labels, podcasts)
    if (choices.isEmpty()) return
    val active = choices.indexOfFirst { it.key == facet }.coerceAtLeast(0)
    val onPick: (String) -> Unit = { key ->
        // HomeViewModel owns the second-tap behavior: a child returns to its parent, then All.
        if (key.isNotEmpty() || facet.isNotEmpty()) {
            Haptics.pick()
            select(key)
        }
    }
    val underline = style == HomeHeader.UNDERLINE
    val inline = style == HomeHeader.SINGLE_ROW
    val tag = when (style) {
        HomeHeader.GLASS_RAIL -> "home_header_glass_rail"
        HomeHeader.UNDERLINE -> "home_header_underline"
        else -> "home_header_single_row"
    }
    val entrance = androidx.compose.runtime.key(style) {
        rememberHomeArrival(reduced, 270, FastOutSlowInEasing)
    }
    // Catch taps on unoccupied glass. A visible header must never forward a click to the
    // full-bleed album underneath it. Its actions and horizontal gestures still own their input.
    Box(Modifier.fillMaxWidth().testTag(tag).pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent() }
    }) {
        // The Aperture hero protects its own ink. A second pinned plate at rest would
        // put a straight edge over that continuous backdrop. Scrolled glass is unchanged.
        ImmersiveTopGlass(collapse, Modifier.matchParentSize(), LocalImmersiveHaze.current)
        BoxWithConstraints(Modifier.fillMaxWidth().safeTopPadding()) {
            val gutter = if (maxWidth < 379.dp) 16.dp else Immersive.Gutter
            val eligible = liftAperture && style == HomeHeader.GLASS_RAIL
            val density = LocalDensity.current
            var brandWidth by remember { mutableIntStateOf(0) }
            var rowHeight by remember { mutableIntStateOf(0) }
            val windowWidth = with(density) { maxWidth.roundToPx() }
            val brandRight = if (brandWidth > 0) with(density) { gutter.roundToPx() } + brandWidth else 0
            val actionsLeft = with(density) {
                windowWidth - (gutter - 7.dp).roundToPx() - 3 * 48.dp.roundToPx()
            }
            val lift = homeHeaderLift(eligible, windowWidth, brandRight, actionsLeft, rowHeight)
            Column(Modifier.fillMaxWidth().offset { IntOffset(0, -lift) }.onSizeChanged { onMeasured(it.height) }
                .graphicsLayer {
                    alpha = .68f + .32f * entrance.value
                    translationY = if (lift == 0) -5.dp.toPx() * (1f - entrance.value) else 0f
                }) {
                Row(Modifier.fillMaxWidth().heightIn(min = ImmersiveHeaderContentHeight)
                    .padding(start = gutter, end = gutter - 7.dp)
                    .then(if (eligible) Modifier.onSizeChanged { rowHeight = it.height } else Modifier),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (inline) {
                        SingleRowFilter(title, previous, choices, active, onPick, reduced, Modifier.weight(1f))
                    } else if (eligible) {
                        Box(Modifier.weight(1f)) {
                            HeaderBrand(title, previous, compact = false,
                                modifier = Modifier.onSizeChanged { brandWidth = it.width })
                        }
                    } else {
                        HeaderBrand(title, previous, compact = false, modifier = Modifier.weight(1f))
                    }
                    HeaderTools(style, reduced, friends, inbox, profile)
                }
                if (!inline) {
                    HomeFilterStrip(choices, active, underline, reduced, onPick,
                        Modifier.padding(horizontal = gutter).padding(top = if (underline) 3.dp else 8.dp))
                }
            }
        }
    }
}

@Composable
internal fun HeaderBrand(title: String, previous: Boolean, compact: Boolean, modifier: Modifier) {
    when {
        compact -> Image(painterResource(R.drawable.myspoti_brand_tile), title, modifier.size(32.dp))
        previous -> Text(title, modifier, style = Immersive.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else -> HomeBrandTitle(title, modifier)
    }
}

@Composable
private fun HeaderTools(style: HomeHeader, reduced: Boolean, friends: () -> Unit, inbox: () -> Unit, profile: () -> Unit) {
    val group = if (style == HomeHeader.UNDERLINE) Modifier.immersiveBrowsingChromeSurface(CircleShape)
        else Modifier
    val press = if (reduced) 1f else .90f
    Row(group, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).testTag("home_header_friends").immersiveClickable(friends, pressedScale = press),
            contentAlignment = Alignment.Center) {
            Icon(ImageVector.vectorResource(R.drawable.ic_friends_big), stringResource(R.string.friends_title),
                modifier = Modifier.size(22.dp), tint = Immersive.Text)
        }
        val unread = MessageStore.unreadCount()
        Box(Modifier.size(48.dp).testTag("home_header_inbox").immersiveClickable(inbox, pressedScale = press),
            contentAlignment = Alignment.Center) {
            ImmersiveBell(unread, if (unread > 0) pluralStringResource(R.plurals.messages_bell_unread, unread, unread)
                else stringResource(R.string.messages_bell))
        }
        val profileLabel = stringResource(R.string.recently_played_user_profile)
        Box(Modifier.size(48.dp).testTag("home_header_profile").semantics { contentDescription = profileLabel }
            .immersiveClickable(profile, pressedScale = press), contentAlignment = Alignment.Center) {
            val photo = ProfileCache.imageUrl
            val initial = ProfileCache.name?.trim()?.firstOrNull()?.uppercase() ?: "•"
            Box(Modifier.size(33.dp).clip(CircleShape).clearAndSetSemantics {}
                .background(if (style == HomeHeader.GLASS_RAIL) HomeAccent else Color(0xFFEEF4F3)),
                contentAlignment = Alignment.Center) {
                Text(initial, style = Immersive.BodyStrong.homeDisplay().copy(
                    color = if (style == HomeHeader.GLASS_RAIL) HomeOnAccent else Color(0xFF0A1515), fontSize = 17.sp),
                    maxLines = 1)
                if (!photo.isNullOrBlank()) ImmersiveCover(photo, Modifier.matchParentSize(), CircleShape,
                    contentDescription = null, border = false)
            }
        }
    }
}

@Composable
private fun HomeFilterStrip(
    choices: List<HeaderFilter>, active: Int, underline: Boolean, reduced: Boolean, select: (String) -> Unit,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    val fluid = rememberFluidMotion() && !reduced
    val glass = if (underline) Modifier else Modifier.immersiveBrowsingChromeSurface(CircleShape)
    val inset = if (underline) 0.dp else 5.dp
    BoxWithConstraints(modifier.fillMaxWidth().then(glass).padding(horizontal = inset, vertical = if (underline) 0.dp else 2.dp)) {
        val viewport = constraints.maxWidth
        val textSize = when {
            underline -> if (maxWidth < 320.dp) 15 else if (maxWidth < 350.dp) 16 else 18
            maxWidth < 320.dp -> 13
            else -> 14
        }
        val type = (if (underline) Immersive.BodyStrong.homeDisplay() else Immersive.Caption.homeText()).copy(
            fontSize = textSize.sp, lineHeight = (textSize + 4).sp, letterSpacing = (-.15).sp,
            fontWeight = if (underline) FontWeight.Medium else FontWeight.SemiBold)
        val ruler = rememberTextMeasurer(cacheSize = 16)
        val layouts = remember(ruler, type, choices, density) {
            choices.map { ruler.measure(it.label, type, maxLines = 1, softWrap = false) }
        }
        val widths = remember(layouts) { layouts.map { it.size.width.toFloat() } }
        val gap = with(density) { (if (underline) 6.dp else 0.dp).toPx() }
        val pad = with(density) { (if (underline) 1.dp else if (maxWidth < 320.dp) 4.dp else 9.dp).toPx() }
        val hit = with(density) { 48.dp.toPx() }
        // Measure actual labels instead of four fixed columns. Surplus fills the glass;
        // non-Latin names and extra Spotify facets scroll, never shrink below 48 dp taps.
        val bases = widths.map { ceil(it + 2f * pad).coerceAtLeast(hit) }
        val spare = (viewport - bases.sum() - (bases.size - 1) * gap).coerceAtLeast(0f)
        val spacing = if (underline && bases.size > 1) gap + spare / (bases.size - 1) else gap
        val cells = bases.map { it + if (underline) 0f else spare / bases.size }
        val start = cells.take(active).sum() + active * spacing
        val extent = cells[active]
        val cursor = if (underline) widths[active] else extent
        val margin = if (!underline || active == 0) 0f else if (active == choices.lastIndex) extent - cursor
            else (extent - cursor) * .5f
        // Retarget the existing motion instead of running a separate lens animation.
        // In motion the glass stretches up to 5dp each side, returning to its original
        // measured bounds at every stop. Read travel only while drawing.
        val x = animateFloatAsState(start + margin, when {
            reduced -> snap()
            fluid -> spring(dampingRatio = 1f, stiffness = 495f)
            else -> tween(245)
        }, label = "facet x")
        val width = animateFloatAsState(cursor, when {
            reduced -> snap()
            fluid -> spring(dampingRatio = 1f, stiffness = 495f)
            else -> tween(210)
        }, label = "facet width")
        val stretch = if (fluid && !underline) remember(cells, density, x) {
            val limit = with(density) { 5.dp.toPx() }
            derivedStateOf {
                var left = 0f
                var distance = Float.MAX_VALUE
                for (cell in cells) {
                    distance = minOf(distance, abs(x.value - left))
                    left += cell
                }
                minOf(distance * .17f, limit)
            }
        } else null
        val scroll = rememberScrollState()
        LaunchedEffect(active, choices, viewport, start, extent, reduced) {
            val left = scroll.value
            val target = when {
                start < left -> start.roundToInt()
                start + extent > left + viewport -> (start + extent - viewport).roundToInt()
                else -> left
            }.coerceIn(0, scroll.maxValue)
            if (target != left) {
                if (reduced) scroll.scrollTo(target) else scroll.animateScrollTo(target, tween(245))
            }
        }
        val accent = Immersive.inkOf(HomeAccent)
        val ink = Immersive.Text
        val fill = remember { Brush.verticalGradient(listOf(Color.White, Color(0xFFDDE5EB))) }
        Row(Modifier.horizontalScroll(scroll).selectableGroup().drawBehind {
            val extra = stretch?.value ?: 0f
            val w = width.value + 2f * extra
            val left = (if (layoutDirection == LayoutDirection.Ltr) x.value else size.width - x.value - width.value) - extra
            val top = if (underline) size.height - 7.dp.toPx() else 3.dp.toPx()
            val height = if (underline) 3.dp.toPx() else size.height - top * 2
            val corner = CornerRadius(height / 2f)
            if (underline) drawRoundRect(accent, Offset(left, top), Size(w, height), corner)
            else drawRoundRect(fill, Offset(left, top), Size(w, height), corner)
        }, horizontalArrangement = Arrangement.spacedBy(with(density) { spacing.toDp() }),
            verticalAlignment = Alignment.CenterVertically) {
            choices.forEachIndexed { index, filter ->
                val chosen = active == index
                val align = when {
                    !underline -> Alignment.Center
                    index == 0 -> Alignment.CenterStart
                    index == choices.lastIndex -> Alignment.CenterEnd
                    else -> Alignment.Center
                }
                Box(Modifier.width(with(density) { cells[index].toDp() }).heightIn(min = 48.dp)
                    .testTag(filter.tag).semantics { selected = chosen }
                    .immersiveClickable({ select(filter.key) }, role = Role.Tab, pressedScale = if (reduced) 1f else .95f)
                    .padding(vertical = if (underline) 11.dp else 5.dp), contentAlignment = align) {
                    val dark = Color(0xFF09111B)
                    // A glass lens crossing a label should change only the ink it actually
                    // covers, including on reversals. Reuse the measured text, not a second
                    // composable or another accessibility target.
                    val lens = if (stretch == null) Modifier else {
                        val origin = cells.take(index).sum() + (cells[index] - widths[index]) * .5f
                        Modifier.drawWithContent {
                            val extra = stretch.value
                            val w = width.value + 2f * extra
                            val offset = x.value - extra - origin
                            val from = if (layoutDirection == LayoutDirection.Ltr) offset else size.width - offset - w
                            val to = from + w
                            if (from > 0f || to < size.width) drawContent()
                            if (to > 0f && from < size.width) {
                                clipRect(left = maxOf(0f, from), right = minOf(to, size.width)) {
                                    drawText(layouts[index], color = dark)
                                }
                            }
                        }
                    }
                    Text(filter.label, modifier = lens, style = type.copy(color = when {
                        stretch != null -> ink.copy(alpha = .88f)
                        chosen && !underline -> dark
                        chosen -> ink
                        else -> ink.copy(alpha = .88f)
                    }), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
