/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.navigation.Routes

/**
 * Original Spotless artwork for the compact dock, filled at rest and selected alike, as Apple's tab
 * bars: the accent alone marks the current tab. The surrounding tab applies its theme tint.
 */
internal fun compactTabGlyph(item: Routes, selected: Boolean): ImageVector? = when (item) {
    Routes.Home -> homeSolid
    Routes.Library -> librarySolid
    Routes.Search -> searchGlyph
    else -> null
}

private val homeSolid = navGlyph("Home solid", filled = listOf(
    "M10.7,2.55 Q12,1.55 13.3,2.55 L20.25,7.95 Q21.3,8.8 21.3,10.15 V18.95 Q21.3,21 19.25,21 H15.65 " +
        "Q14.85,21 14.85,20.2 V15.45 Q14.85,14.45 13.85,14.45 H10.15 Q9.15,14.45 9.15,15.45 V20.2 Q9.15,21 8.35,21 " +
        "H4.75 Q2.7,21 2.7,18.95 V10.15 Q2.7,8.8 3.75,7.95 Z",
))

// A stack of records: two edges behind a sleeve with a note cut out of it.
private val librarySolid = navGlyph("Library solid",
    filled = listOf(
        "M7.3,7.5 H16.7 Q19.75,7.5 19.75,10.55 V19.35 Q19.75,22.4 16.7,22.4 H7.3 Q4.25,22.4 4.25,19.35 V10.55 " +
            "Q4.25,7.5 7.3,7.5 Z " +
            // Two beamed notes, as one outline so the cut-out stays whole.
            "M10.4,11.35 L15.65,10.2 Q16.2,10.1 16.2,10.65 V17 C16.2,18 15.35,18.7 14.35,18.7 " +
            "C13.55,18.7 13.05,18.25 13.05,17.65 C13.05,16.85 13.85,16.25 14.8,16.25 Q15,16.25 15.2,16.3 V12.45 " +
            "L11.4,13.3 V18 C11.4,19 10.55,19.7 9.55,19.7 C8.75,19.7 8.25,19.25 8.25,18.65 " +
            "C8.25,17.85 9.05,17.25 10,17.25 Q10.2,17.25 10.4,17.3 Z",
    ),
    strokes = listOf("M8.5,1.9 H15.5", "M6.5,4.65 H17.5"),
    strokeWidth = 1.7f,
)

private val searchGlyph = navGlyph("Search",
    strokes = listOf("M17.9,10.5 A6.5,6.5 0 1,1 4.9,10.5 A6.5,6.5 0 0,1 17.9,10.5 Z", "M16.1,15.2 L20.7,19.8"),
    strokeWidth = 2.25f,
)

private fun navGlyph(
    name: String, filled: List<String> = emptyList(), strokes: List<String> = emptyList(), strokeWidth: Float = 2f,
): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
    filled.forEach { path ->
        addPath(PathParser().parsePathString(path).toNodes(),
            pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.White))
    }
    strokes.forEach { path ->
        addPath(PathParser().parsePathString(path).toNodes(),
            stroke = SolidColor(Color.White), strokeLineWidth = strokeWidth, strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round)
    }
}.build()
