package com.music.spotui.ui.components

import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.look.rememberReduceMotion

/**
 * Scrolls a one-line title that is wider than its room instead of cutting it with "…": a pause
 * at the start, then a gentle crawl. For the main titles of headers, bars and players, never
 * for the lines of a list.
 *
 * The line keeps the size it had with the ellipsis (the marquee measures the text unbounded but
 * reports the width it was given, and clips inside), so put it AFTER any `clickable` or padding
 * the title already had: the touch target does not grow, shrink or push its neighbours.
 * With "Remove animations" nothing scrolls and the ellipsis stays.
 *
 * The trailing edge fades out over a few points, so a title that runs past its room ends in a
 * fade, not half a letter, in a still frame or a screenshot.
 *
 * @param iterations how many passes before it rests at the start; the players that stay up
 * for the whole song pass [Int.MAX_VALUE], a mini player or a bar scrolls once or twice per title.
 */
@Composable
fun Modifier.titleMarquee(enabled: Boolean = true, iterations: Int = 2): Modifier {
    if (!enabled || rememberReduceMotion()) return this
    // The title's own width, measured inside the marquee where it has all the room it wants. The
    // fade is drawn only while that is wider than the marquee's box: a title that fits keeps every
    // letter. Read in the draw and layer blocks only, so a change redraws and never re-measures.
    val contentWidth = remember { mutableIntStateOf(0) }
    return this
        .graphicsLayer {
            compositingStrategy = if (contentWidth.intValue > size.width) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        }
        .drawWithCache {
            if (size.width <= 0f || contentWidth.intValue <= size.width) {
                return@drawWithCache onDrawWithContent { drawContent() }
            }
            val fade = 14.dp.toPx().coerceAtMost(size.width / 4f)
            val rtl = layoutDirection == LayoutDirection.Rtl
            val edge = if (rtl) 0f else size.width - fade
            val brush = Brush.horizontalGradient(
                colors = if (rtl) listOf(Color.Transparent, Color.Black) else listOf(Color.Black, Color.Transparent),
                startX = edge,
                endX = edge + fade,
            )
            onDrawWithContent {
                drawContent()
                drawRect(
                    brush = brush,
                    topLeft = androidx.compose.ui.geometry.Offset(edge, 0f),
                    size = androidx.compose.ui.geometry.Size(fade, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
        .basicMarquee(iterations = iterations, repeatDelayMillis = 2_500, initialDelayMillis = 1_800, velocity = 28.dp)
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            contentWidth.intValue = placeable.width
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
}
