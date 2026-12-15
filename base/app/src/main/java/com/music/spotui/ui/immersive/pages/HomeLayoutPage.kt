/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.music.spotui.di.rememberSpotlessHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.preferences.HomeLayout
import com.music.spotui.data.preferences.HomeLayoutPref
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.motion.ImmersiveMotion
import com.music.spotui.ui.immersive.shell.immersiveTabBarHeight
import com.music.spotui.ui.look.rememberReduceMotion

@get:StringRes
internal val HomeLayout.homeTitleRes: Int get() = when (this) {
    HomeLayout.CURRENT -> R.string.settings_home_layout_current
    HomeLayout.APERTURE -> R.string.settings_home_layout_aperture
    HomeLayout.RECORD_DESK -> R.string.settings_home_layout_record_desk
    HomeLayout.REWIND -> R.string.settings_home_layout_rewind
    HomeLayout.PRISM -> R.string.settings_home_layout_prism
    HomeLayout.LISTENING_ROOM -> R.string.settings_home_layout_listening_room
    HomeLayout.PREVIOUS -> R.string.settings_home_layout_previous
}

@get:StringRes
private val HomeLayout.homeDetailRes: Int get() = when (this) {
    HomeLayout.CURRENT -> R.string.settings_home_layout_current_detail
    HomeLayout.APERTURE -> R.string.settings_home_layout_aperture_detail
    HomeLayout.RECORD_DESK -> R.string.settings_home_layout_record_desk_detail
    HomeLayout.REWIND -> R.string.settings_home_layout_rewind_detail
    HomeLayout.PRISM -> R.string.settings_home_layout_prism_detail
    HomeLayout.LISTENING_ROOM -> R.string.settings_home_layout_listening_room_detail
    HomeLayout.PREVIOUS -> R.string.settings_home_layout_previous_detail
}

/** Settings → Display → Home screen. No staged value: leaving and reopening shows the same choice. */
@Composable
internal fun HomeLayoutPage(back: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberSpotlessHapticFeedback()
    val reduce = rememberReduceMotion()
    ImmersivePage(
        title = stringResource(R.string.settings_home_layout_title),
        onBack = back,
        modifier = Modifier.testTag("home-layout-picker").selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        // The mini player grows under larger text. Leave enough travel to bring Previous above it.
        bottomPadding = maxOf(Immersive.BottomChrome, immersiveTabBarHeight() + 104.dp),
    ) {
        items(HomeLayout.entries, key = { it.name }) { layout ->
            HomeChoiceCard(
                tag = "home-layout-${layout.name}", title = layout.homeTitleRes, detail = layout.homeDetailRes,
                chosen = HomeLayoutPref.current == layout, reduce = reduce, miniature = { LayoutMiniature(layout, it) },
            ) {
                // Read at tap time, not composition time: quick changes can't lose the last tap.
                if (HomeLayoutPref.current != layout) {
                    HomeLayoutPref.set(context, layout)
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
            }
        }
    }
}

private val LayoutRadius = 22.dp
private val LayoutCard = RoundedCornerShape(LayoutRadius)

@Composable
internal fun HomeChoiceCard(
    tag: String,
    @StringRes title: Int,
    @StringRes detail: Int,
    chosen: Boolean,
    reduce: Boolean,
    miniature: @Composable (Modifier) -> Unit,
    choose: () -> Unit,
) {
    val amount by animateFloatAsState(
        targetValue = if (chosen) 1f else 0f,
        animationSpec = ImmersiveMotion.chromeSpring(reduce),
        label = "Home choice selection",
    )
    val accent = Immersive.Accent
    val ink = Immersive.AccentInk
    val raised = Immersive.Raised
    val edge = Immersive.GlassEdge
    val ring = Immersive.TextTertiary
    val smallerArt = LocalDensity.current.fontScale > 1.3f
    Row(
        modifier = Modifier.padding(horizontal = Immersive.Gutter).fillMaxWidth()
            .testTag(tag)
            .semantics { selected = chosen }
            .immersiveClickable(role = Role.RadioButton, pressedScale = if (reduce) 1f else 0.98f, onClick = choose)
            .clip(LayoutCard)
            .background(raised)
            .drawWithCache {
                // No per-frame recomposition of the typography or drawings while the check settles.
                val tint = Brush.linearGradient(listOf(accent.copy(alpha = .11f), accent.copy(alpha = .025f)))
                val stroke = Stroke(1.dp.toPx())
                val inset = stroke.width / 2f
                val corner = CornerRadius(LayoutRadius.toPx() - inset)
                val bounds = Size(size.width - stroke.width, size.height - stroke.width)
                onDrawBehind {
                    drawRect(tint, alpha = amount)
                    drawRoundRect(lerp(edge, ink.copy(alpha = .7f), amount), Offset(inset, inset), bounds, corner, style = stroke)
                }
            }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (smallerArt) 9.dp else 14.dp),
    ) {
        miniature(Modifier.size(if (smallerArt) 44.dp else 58.dp))
        // Wrap rather than clipping a layout name under larger type or in a narrow window.
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stringResource(title), style = Immersive.Headline)
            Text(stringResource(detail), style = Immersive.Caption)
        }
        Box(
            Modifier.size(23.dp).drawWithCache {
                val stroke = Stroke(1.25.dp.toPx())
                onDrawBehind {
                    drawCircle(accent, alpha = amount)
                    drawCircle(lerp(ring, ink, amount), radius = (size.minDimension - stroke.width) / 2f, style = stroke)
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Check, contentDescription = null, tint = Immersive.OnAccent,
                modifier = Modifier.size(17.dp).graphicsLayer {
                    alpha = amount
                    scaleX = .55f + .45f * amount
                    scaleY = scaleX
                },
            )
        }
    }
}

/**
 * Original miniature sleeve art. Each thumbnail shows the layout's defining shape, not a
 * screenshot of a specific account. No network requests, artwork permissions or bitmap decoding.
 */
@Composable
private fun LayoutMiniature(layout: HomeLayout, modifier: Modifier) {
    val line = Immersive.TextSecondary
    Box(modifier.clip(RoundedCornerShape(12.dp)).drawWithCache {
        val unit = size.minDimension / 64f
        val covers = when (layout) {
            HomeLayout.CURRENT -> sleeveGrid(2, 3)
            HomeLayout.PREVIOUS -> sleeveGrid(3, 2)
            HomeLayout.APERTURE -> listOf(Sleeve(0f, 0f, 64f, 64f, 0))
            HomeLayout.RECORD_DESK -> sleeveGrid(2, 2)
            HomeLayout.REWIND -> listOf(Sleeve(0f, 0f, 64f, 41f, 2))
            HomeLayout.PRISM -> sleeveGrid(3, 1)
            HomeLayout.LISTENING_ROOM -> listOf(Sleeve(0f, 6f, 52f, 52f, 4))
        }
        onDrawBehind {
            scale(unit, pivot = Offset.Zero) {
                if (layout == HomeLayout.LISTENING_ROOM) {
                    val center = Offset(39f, 32f)
                    drawCircle(Color(0xFF15131F), 25f, center)
                    repeat(8) { drawCircle(Color(0xFF555265), 24f - it * 1.45f, center, style = Stroke(.55f)) }
                }
                covers.forEach { it.draw(this) }
                if (layout == HomeLayout.REWIND) {
                    repeat(2) { i ->
                        val y = 48f + 9f * i
                        drawCircle(line, 1.6f, Offset(7f, y))
                        drawRoundRect(line, Offset(13f, y - 1.45f), Size(44f - 12 * i, 2.9f), CornerRadius(2f))
                    }
                }
            }
        }
    })
}

private fun sleeveGrid(columns: Int, rows: Int): List<Sleeve> {
    val width = 66f / columns - 2f
    val height = 66f / rows - 2f
    return List(columns * rows) { i ->
        Sleeve((i % columns) * (width + 2f), (i / columns) * (height + 2f), width, height, i)
    }
}

/** A tiny printed cover: a colour field, one sun, and off-centre grooves cut into it. */
private class Sleeve(x: Float, y: Float, w: Float, h: Float, index: Int) {
    private val frame = Rect(x, y, x + w, y + h)
    private val clip = Path().apply { addRoundRect(RoundRect(frame, CornerRadius(4f))) }
    private val sky = Brush.linearGradient(
        when (index) {
            0 -> listOf(Color(0xFF0E173C), Color(0xFF235BB5), Color(0xFF48C2DF))
            1 -> listOf(Color(0xFF383626), Color(0xFF49927D), Color(0xFFE6E0BD))
            2 -> listOf(Color(0xFF351723), Color(0xFF99352C), Color(0xFFE0B76B))
            3 -> listOf(Color(0xFFF4CFB4), Color(0xFFBD6293), Color(0xFF582344))
            4 -> listOf(Color(0xFF42285E), Color(0xFFAC72A5), Color(0xFFEAB9AA))
            else -> listOf(Color(0xFF272332), Color(0xFF5E72A3), Color(0xFFFFBE89))
        }, start = frame.topLeft, end = frame.bottomRight,
    )
    private val sun = Offset(x + w * (if (index % 2 == 0) .64f else .36f), y + h * .36f)
    private val paper = if (index % 2 == 0) Color(0xFFFFDFB2) else Color(0xFFDBF6CF)
    private val print = Color(0xFF17132D).copy(alpha = .83f)
    private val origin = Offset(x + w * (if (index % 2 == 0) .05f else .95f), y + h * 1.23f)
    private val radius = minOf(w, h) * .19f
    private val groove = Stroke(radius * .14f)

    fun draw(scope: DrawScope) = with(scope) {
        clipPath(clip) {
            drawRect(sky, frame.topLeft, frame.size)
            drawCircle(paper, radius, sun)
            drawCircle(print, frame.height * .68f, origin)
            repeat(6) { i -> drawCircle(print, frame.height * .68f + radius * (.27f + .23f * i), origin, style = groove) }
        }
    }
}
