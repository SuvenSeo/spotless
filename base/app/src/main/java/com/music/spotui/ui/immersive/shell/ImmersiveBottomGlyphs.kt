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

/** Original Spotless artwork for the compact dock. The surrounding tab applies its theme tint. */
internal fun compactTabGlyph(item: Routes, selected: Boolean): ImageVector? = when (item) {
    Routes.Home -> if (selected) homeSolid else homeOutline
    Routes.Library -> if (selected) librarySolid else libraryOutline
    Routes.Search -> searchGlyph
    else -> null
}

private val homeOutline = navGlyph("Home outline",
    strokes = listOf("M3.2,10.8 L10.6,4.25 Q12,3 13.4,4.25 L20.8,10.8",
        "M5.4,10.1 V19 Q5.4,20.4 6.9,20.4 H9.55 V15.4 Q9.55,14.55 10.4,14.55 H13.6 Q14.45,14.55 14.45,15.4 V20.4 H17.1 Q18.6,20.4 18.6,19 V10.1"),
    strokeWidth = 1.85f,
)

private val homeSolid = navGlyph("Home solid", filled = listOf(
    "M2.85,10.1 L10.5,3.4 Q12,2.1 13.5,3.4 L21.15,10.1 Q21.75,10.75 21.22,11.42 Q20.76,12.01 20.03,11.57 L19.15,10.82 V19.02 Q19.15,20.85 17.32,20.85 H14.52 V15.55 Q14.52,14.65 13.62,14.65 H10.38 Q9.48,14.65 9.48,15.55 V20.85 H6.68 Q4.85,20.85 4.85,19.02 V10.82 L3.97,11.57 Q3.24,12.01 2.78,11.42 Q2.25,10.75 2.85,10.1 Z"
))

private val note = "M13.95,7.6 L17.72,6.7 Q18.25,6.59 18.25,7.1 V8.15 L14.45,9.06 V13.17 C14.45,14.36 13.39,15.2 12.19,15.2 C11.22,15.2 10.65,14.68 10.65,13.95 C10.65,13.02 11.59,12.29 12.76,12.29 Q13.07,12.29 13.43,12.4 V8.18 Q13.43,7.76 13.95,7.6 Z"
private val libraryRear = "M4.05,8.05 V17.5 Q4.05,20.25 6.8,20.25 H16.22"
private val libraryOutline = navGlyph("Library outline",
    filled = listOf(note),
    strokes = listOf(libraryRear,
        "M7.5,5.93 Q7.5,3.8 9.63,3.8 H18.6 Q20.73,3.8 20.73,5.93 V14.9 Q20.73,17.03 18.6,17.03 H9.63 Q7.5,17.03 7.5,14.9 Z"),
    strokeWidth = 1.75f,
)

private val librarySolid = navGlyph("Library solid",
    filled = listOf("M7.45,5.68 Q7.45,3.4 9.73,3.4 H18.72 Q21,3.4 21,5.68 V14.67 Q21,16.95 18.72,16.95 H9.73 Q7.45,16.95 7.45,14.67 Z " + note),
    strokes = listOf(libraryRear), strokeWidth = 1.75f,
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
