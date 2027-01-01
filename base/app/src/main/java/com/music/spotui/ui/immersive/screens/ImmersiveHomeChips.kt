/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord), GPL-3.0-or-later,
 * sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/screens/SearchScreen.kt (SearchFilterTabs) at edc1e6f.
 * Modified for Myspoti, 2026-10.
 */
package com.music.spotui.ui.immersive.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import com.music.spotui.ui.immersive.shell.glassPlateFill
import com.music.spotui.ui.immersive.shell.glassRim
import com.music.spotui.ui.immersive.shell.immersiveGlassPlate
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.look.rememberFluidMotion
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import com.music.spotui.di.rememberSpotlessHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import com.music.spotui.ui.immersive.Immersive

/** Rounded, but well short of a capsule: the corner reads as a cut, not a curve. */
private val ChipShape = RoundedCornerShape(12.dp)

/**
 * Scrollable filter chips rather than a tab row.
 * They scroll sideways so a long label set never squeezes the text, and the gutter padding sits
 * inside the scroll so it scrolls with them. Shared by the Home facets, the Search filters and
 * the Library kinds.
 */
@Composable
internal fun ImmersiveChipRow(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = Immersive.Gutter,
    /** None by default: a chip already keeps a 48 dp touch height around the pill it draws. */
    verticalPadding: Dp = 0.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(PaddingValues(horizontal = horizontalPadding, vertical = verticalPadding)),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** One pill of an [ImmersiveChipRow]. */
@Composable
internal fun ImmersiveChip(
    label: String,
    selected: Boolean,
    shape: androidx.compose.ui.graphics.Shape = ChipShape,
    homeGlass: Boolean = false,
    /** The glass of a chip that is off; a chip on a floating bar asks for a heavier one. */
    plate: Color = glassPlateFill(),
    onClick: () -> Unit,
) {
    val haptics = rememberSpotlessHapticFeedback()
    val chipShape = if (homeGlass) CircleShape else shape
    val fluid = rememberFluidMotion()
    // Keep the old single click/haptic contract. A selected chip lifts very slightly;
    // no crossfade through unreadable mid-grey between inverted text and fill.
    val click = {
        if (!selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        onClick()
    }
    val lift = if (fluid) {
        val value = animateFloatAsState(if (selected) 1f else 0f, tween(185), label = "filterLift")
        Modifier.graphicsLayer { translationY = -1.5.dp.toPx() * value.value }
    } else Modifier
    // The touch target is a full 48 dp; the pill drawn inside it keeps its own size. TalkBack is
    // always told which chip is on, whatever the motion settings.
    Box(
        modifier = lift.heightIn(min = 48.dp)
            .semantics { this.selected = selected }
            .immersiveClickable(onClick = click),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = (if (homeGlass) {
                Modifier.then(if (selected) Modifier.glassRim(chipShape) else Modifier)
                    .clip(chipShape).then(if (selected) Modifier.background(Immersive.PressedFill) else Modifier)
                    .heightIn(min = 48.dp).widthIn(min = 56.dp)
            } else if (selected) Modifier.glassRim(chipShape).clip(chipShape).background(Immersive.Text)
            else Modifier.immersiveGlassPlate(chipShape, plate))
                .padding(horizontal = if (homeGlass) 6.dp else 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = Immersive.Subhead.copy(
                    color = if (selected && !homeGlass) Immersive.Page else Immersive.Text,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                ),
                maxLines = if (homeGlass) 2 else 1,
                overflow = if (homeGlass) TextOverflow.Ellipsis else TextOverflow.Clip,
            )
        }
    }
}

/** The left half of two chips joined (a picked chip and the one it opened), and the right one. */
private val JoinedStart = RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 4.dp, bottomEnd = 4.dp)
private val JoinedEnd = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp)

/**
 * The Home facets as Spotify shows them: All, Music, Podcasts, Audiobooks; once one is picked, a
 * close chip, the picked one, and joined to it the chips it opens (Following: only what the user
 * follows), which slide out of it. Home Glass keeps even joined chips fully rounded.
 * A label Spotify sent is shown as it came (in the app's language).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImmersiveHomeFacets(
    facet: String,
    labels: Map<String, String>,
    podcasts: Boolean,
    select: (String) -> Unit,
    /** Room at the row's ends; Home's facets bar insets them from its own rounded edge. */
    horizontalPadding: Dp = Immersive.Gutter,
    homeGlass: Boolean = false,
) {
    val parent = com.music.spotui.data.entity.HomeSubChips.parentOf(facet) ?: facet
    val subs = com.music.spotui.data.entity.HomeSubChips.byParent[parent].orEmpty()
    // These chips stand on a bar with the page moving under it: enough body to keep their words apart from it.
    val plate = Immersive.Raised.copy(alpha = 0.60f)
    val categoryIds = listOfNotNull("music-chip", "podcasts-chip".takeIf { podcasts }, "audiobooks-chip".takeIf { podcasts })
    if (homeGlass && facet.isEmpty()) {
        // Let large fonts and long translations wrap whole chips rather than clipping the last
        // label against the plate. Natural chip widths remain unchanged at ordinary text sizes.
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ImmersiveChip(labels[""].orEmpty(), selected = true, homeGlass = true) {}
            for (id in categoryIds) {
                ImmersiveChip(labels[id].orEmpty(), selected = false, homeGlass = true) { select(id) }
            }
        }
        return
    }
    ImmersiveChipRow(horizontalPadding = horizontalPadding, verticalPadding = if (homeGlass) 4.dp else 0.dp) {
        if (facet.isEmpty()) {
            ImmersiveChip(labels[""].orEmpty(), selected = true, homeGlass = homeGlass, plate = plate) {}
            for (id in categoryIds) {
                ImmersiveChip(labels[id].orEmpty(), selected = false, homeGlass = homeGlass, plate = plate) { select(id) }
            }
            return@ImmersiveChipRow
        }
        // Back to everything.
        Box(
            Modifier.size(48.dp).immersiveClickable(onClick = { select("") }),
            contentAlignment = Alignment.Center,
        ) {
            Box(if (homeGlass) Modifier else Modifier.immersiveGlassPlate(ChipShape, plate).padding(horizontal = 8.dp, vertical = 7.dp)) {
                androidx.compose.material3.Icon(
                    androidx.compose.material.icons.Icons.Rounded.Close, contentDescription = labels[""],
                    tint = Immersive.Text, modifier = Modifier.size(18.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            ImmersiveChip(labels[parent] ?: subs.firstOrNull { it.first == parent }?.second.orEmpty(), selected = true,
                shape = if (subs.isEmpty()) ChipShape else JoinedStart, homeGlass = homeGlass, plate = plate) { select(parent) }
            val reduceMotion = com.music.spotui.ui.look.rememberReduceMotion()
            subs.forEachIndexed { i, (id, label) ->
                // Slides out of the picked chip the first time it shows.
                val shown = androidx.compose.runtime.remember(id, reduceMotion, homeGlass) { androidx.compose.animation.core.MutableTransitionState(reduceMotion).apply { targetState = true } }
                androidx.compose.animation.AnimatedVisibility(
                    visibleState = shown,
                    enter = androidx.compose.animation.expandHorizontally(expandFrom = Alignment.Start) + androidx.compose.animation.fadeIn(),
                ) {
                    ImmersiveChip(label, selected = facet == id,
                        shape = if (i == subs.lastIndex) JoinedEnd else RoundedCornerShape(4.dp), homeGlass = homeGlass, plate = plate) { select(id) }
                }
            }
        }
    }
}
