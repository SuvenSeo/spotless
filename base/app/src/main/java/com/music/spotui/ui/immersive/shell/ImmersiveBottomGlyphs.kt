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
    "M2.85,10.1 L10.5,3.4 Q12,2.1 13.5,3.4 L21.15,10.1 Q21.75,10.75 21.22,11.42 Q20.76,12.01 20.03,11.57 L19.15,10.82 V19.02 Q19.15,20.85 17.32,20.85 H14.52 V15.55 Q14.52,14.65 13.62,14.65 H10.38 Q9.48,14.65 9.48,15.55 V20.85 H6.68 Q4.85,20.85 4.85,19.02 V10.82 L3.97,11.57 Q3.24,12.01 2.78,11.42 Q2.25,10.75 2.85,10.1 Z"
))

// A stack of records: two edges behind a sleeve with a note cut out of it.
private val librarySolid = navGlyph("Library solid",
    filled = listOf(
        "M7.4,8.2 H16.6 Q19.4,8.2 19.4,11 V18.2 Q19.4,21 16.6,21 H7.4 Q4.6,21 4.6,18.2 V11 Q4.6,8.2 7.4,8.2 Z " +
            "M11.55,11.3 L15.32,10.4 Q15.85,10.29 15.85,10.8 V11.85 L12.05,12.76 V16.87 C12.05,18.06 10.99,18.9 9.79,18.9 " +
            "C8.82,18.9 8.25,18.38 8.25,17.65 C8.25,16.72 9.19,15.99 10.36,15.99 Q10.67,15.99 11.03,16.1 V11.88 Q11.03,11.46 11.55,11.3 Z",
    ),
    strokes = listOf("M8.4,3.2 H15.6", "M6.6,5.75 H17.4"),
    strokeWidth = 1.65f,
)

private val searchGlyph = navGlyph("Search",
    strokes = listOf("M17.7,10.6 A6.15,6.15 0 1,1 5.4,10.6 A6.15,6.15 0 0,1 17.7,10.6 Z", "M16.13,14.94 L20.4,19.3"),
    strokeWidth = 2.1f,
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
