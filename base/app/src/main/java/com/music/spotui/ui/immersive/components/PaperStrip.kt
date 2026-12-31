/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import com.music.spotui.ui.components.EpisodeDot
import com.music.spotui.ui.components.hasNewEpisode
import com.music.spotui.ui.immersive.Immersive

/*
 * What a cover has to say beside its picture ("New", "Heard", "Continue listening"), on one strip of
 * paper down its side, as on a Japanese record sleeve, in place of a mark in a corner. The paper is the
 * theme's own surface with its ink, flat. Where the words would not be readable, the small mark stays.
 */

/** Of the cover's width, the most the strip may take. */
private const val STRIP_SHARE = 0.25f
/** Bare paper on each side of the line of type, and past each of its ends. */
private val StripMargin = 4.dp
private val StripEnds = 10.dp

/** Whether words [text] long, on a strip [strip] wide, stay readable whole on a cover of this size. All in pixels. */
internal fun paperStripFits(text: Int, strip: Int, ends: Int, coverWidth: Int, coverHeight: Int): Boolean =
    strip <= coverWidth * STRIP_SHARE && text + 2 * ends <= coverHeight

private fun stripType(): TextStyle = Immersive.Caption.copy(
    color = Immersive.Text, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp,
)

/** How wide the strip with [words] is on a cover of this size, or null where it has no room. Large type counts. */
@Composable
internal fun paperStripWidth(words: String, coverWidth: Dp, coverHeight: Dp): Dp? {
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val density = LocalDensity.current
    val style = stripType()
    return remember(words, coverWidth, coverHeight, measurer, density, style) {
        val line = measurer.measure(words, style, softWrap = false, maxLines = 1).size
        with(density) {
            val strip = line.height + 2 * StripMargin.roundToPx()
            if (paperStripFits(line.width, strip, StripEnds.roundToPx(), coverWidth.roundToPx(), coverHeight.roundToPx())) strip.toDp() else null
        }
    }
}

/** The strip itself, the cover's whole height at its leading edge. Its words are read as any text unless [spoken] is off. */
@Composable
internal fun BoxScope.PaperStrip(words: String, width: Dp, spoken: Boolean = true) {
    Box(
        Modifier.align(Alignment.CenterStart).width(width).fillMaxHeight().background(Immersive.Raised)
            .then(if (spoken) Modifier else Modifier.clearAndSetSemantics { }),
        contentAlignment = Alignment.Center,
    ) {
        // The paper's edge: on a cover of its own colour the strip is still a strip.
        Box(Modifier.align(Alignment.CenterEnd).width(1.dp).fillMaxHeight().background(Immersive.Separator))
        Text(words, style = stripType(), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip, modifier = Modifier.alongTheSpine())
    }
}

/** Laid out along the cover's side and turned a quarter to the right, read from top to bottom as on a spine. */
private fun Modifier.alongTheSpine(): Modifier = layout { measurable, constraints ->
    val line = measurable.measure(Constraints(maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth))
    layout(line.height, line.width) {
        line.placeWithLayer(x = (line.height - line.width) / 2, y = (line.width - line.height) / 2) { rotationZ = 90f }
    }
}

/**
 * [words] on a strip over the cover that fills this box ([shape] is the cover's own), or [small], the
 * mark in a corner, where the cover is too small for them. [spoken] off: the card says it already.
 */
@Composable
internal fun BoxScope.CoverNote(words: String, shape: Shape, spoken: Boolean = true, small: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(Modifier.matchParentSize().clip(shape)) {
        val strip = paperStripWidth(words, maxWidth, maxHeight)
        if (strip != null) PaperStrip(words, strip, spoken) else small()
    }
}

/** "New" on a followed show with an episode since it was last opened. Nothing on any other. */
@Composable
internal fun BoxScope.NewEpisodeNote(showId: String, shape: Shape) {
    if (!hasNewEpisode(showId)) return
    val words = stringResource(R.string.episode_new)
    CoverNote(words, shape) {
        EpisodeDot(Immersive.Accent, Modifier.align(Alignment.TopEnd).padding(8.dp).semantics { contentDescription = words })
    }
}
