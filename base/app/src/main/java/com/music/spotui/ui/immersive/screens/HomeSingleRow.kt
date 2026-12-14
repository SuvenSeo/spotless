/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.myspoti.engine.R
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.shell.immersiveBrowsingChromeSurface
import com.music.spotui.ui.look.rememberFluidMotion

/** Centre on the category button in either reading direction, without crossing the window edge. */
private class FilterPosition(val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.center.x - popupContentSize.width / 2
        val y = anchorBounds.bottom + gap
        return IntOffset(
            x.coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap)),
            y.coerceIn(gap, (windowSize.height - popupContentSize.height - gap).coerceAtLeast(gap)),
        )
    }
}

@Composable
internal fun SingleRowFilter(
    title: String, previous: Boolean, choices: List<HeaderFilter>, active: Int,
    select: (String) -> Unit, reduced: Boolean, modifier: Modifier,
) {
    val density = LocalDensity.current
    val label = choices[active].label
    val ruler = rememberTextMeasurer()
    var open by remember { mutableStateOf(false) }
    val fluid = rememberFluidMotion() && !reduced
    val arrow = animateFloatAsState(if (open) 180f else 0f, when {
        reduced -> snap()
        fluid -> spring(dampingRatio = 1f, stiffness = 525f)
        else -> tween(195)
    },
        label = "category disclosure")
    BoxWithConstraints(modifier.padding(end = 5.dp)) {
        val style = Immersive.BodyStrong.homeText().copy(fontSize = 15.sp, lineHeight = 20.sp)
        val text = ruler.measure(label, style, softWrap = false, maxLines = 1)
        // Reserve the three 48dp actions first. Scale only the brand lockup on narrow
        // screens, never the category or its touch target. Keep the mark at large type.
        val narrow = maxWidth < 210.dp
        val tile = if (narrow) 28.dp else 30.dp
        val type = if (previous) Immersive.Title else Immersive.Title.homeDisplay().copy(
            fontSize = if (narrow) 18.sp else 20.sp, lineHeight = 24.sp)
        val brand = ruler.measure(title, type, softWrap = false, maxLines = 1)
        val desired = with(density) { text.size.width.toDp() } + 46.dp
        val minWidth = if (maxWidth < 190.dp) 68.dp else 75.dp
        val control = desired.coerceIn(minWidth, (maxWidth - 40.dp).coerceAtLeast(minWidth))
        val brandWidth = with(density) { brand.size.width.toDp() } + if (previous) 0.dp else tile + 6.dp
        val compact = maxWidth - control - 6.dp < brandWidth
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (compact) {
                HeaderBrand(title, previous, true, Modifier)
                Spacer(Modifier.weight(1f))
            } else {
                if (!previous) {
                    Image(painterResource(R.drawable.myspoti_brand_tile), null, Modifier.size(tile))
                    Spacer(Modifier.width(6.dp))
                }
                Text(title, Modifier.weight(1f), style = type, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.width(control).heightIn(min = 48.dp).testTag("home_header_select")
                .immersiveClickable({ open = !open }, pressedScale = if (reduced) 1f else .95f),
                contentAlignment = Alignment.Center) {
                Row(Modifier.fillMaxWidth().immersiveBrowsingChromeSurface(CircleShape).heightIn(min = 40.dp)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f, fill = false), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = Immersive.Text,
                        modifier = Modifier.size(19.dp).graphicsLayer { rotationZ = arrow.value })
                }
                FilterPopup(open, choices, active, reduced, fluid, onDismiss = { open = false }) { key ->
                    open = false
                    select(key)
                }
            }
            if (compact) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun FilterPopup(
    open: Boolean, choices: List<HeaderFilter>, active: Int, reduced: Boolean, fluid: Boolean,
    onDismiss: () -> Unit, select: (String) -> Unit,
) {
    // Do not revive a closed popup after toggling Android Remove animations.
    val shown = remember(reduced) { MutableTransitionState(reduced && open) }
    shown.targetState = open
    if (!open && (reduced || shown.isIdle)) return
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(gap) { FilterPosition(gap) }
    Popup(popupPositionProvider = position, onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true)) {
        val anchor = TransformOrigin(.5f, 0f)
        AnimatedVisibility(
            visibleState = shown,
            enter = if (reduced) androidx.compose.animation.EnterTransition.None else
                fadeIn(tween(if (fluid) 100 else 135)) + scaleIn(
                    if (fluid) spring(dampingRatio = .92f, stiffness = 525f) else tween(220),
                    initialScale = if (fluid) .94f else .89f, transformOrigin = anchor),
            exit = if (reduced) androidx.compose.animation.ExitTransition.None else
                fadeOut(tween(110)) + scaleOut(tween(125), targetScale = .94f, transformOrigin = anchor),
        ) {
            val ink = Immersive.Text
            val ground = Immersive.Raised
            val shape = RoundedCornerShape(25.dp)
            val face = Brush.linearGradient(listOf(lerp(ground, ink, .06f), ground))
            // A popup has its own Android window and cannot legally sample Home's render node.
            // Give the sheet a legible base and the same slim optic edge, including in Solid mode.
            Column(Modifier.width(208.dp).heightIn(max = 360.dp).testTag("home_header_menu")
                .shadow(12.dp, shape).clip(shape).background(face)
                .border(.8.dp, ink.copy(alpha = .20f), shape)
                .verticalScroll(rememberScrollState()).selectableGroup().padding(5.dp)) {
                choices.forEachIndexed { index, filter ->
                    val chosen = active == index
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(filter.tag)
                        .semantics { selected = chosen }.clip(RoundedCornerShape(20.dp))
                        .background(if (chosen) ink.copy(alpha = .12f) else Color.Transparent)
                        .immersiveClickable({ select(filter.key) }, enabled = open, pressedScale = if (reduced) 1f else .96f)
                        .padding(horizontal = 15.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(filter.label, Modifier.weight(1f), style = Immersive.Body.homeText().copy(
                            color = ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp))
                        if (chosen) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp),
                            tint = Immersive.inkOf(SpotlessHomeGreen))
                    }
                }
            }
        }
    }
}
