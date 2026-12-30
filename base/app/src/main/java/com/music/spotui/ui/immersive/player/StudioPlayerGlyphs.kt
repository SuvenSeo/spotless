/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class StudioGlyph { PREVIOUS, NEXT, PLAY, PAUSE, QUEUE, LOOP }

/** Small, intentionally quiet transport drawings, with no effect on labels or hit boxes. */
@Composable
internal fun StudioGlyphIcon(kind: StudioGlyph, tint: Color = StudioPlayerPaint.Ink, size: Dp = 25.dp) {
    Canvas(
        Modifier.size(size).drawWithCache {
            val unit = this.size.minDimension / 24f
            val skip = Path().apply {
                moveTo(4.2f, 5.7f); cubicTo(4.2f, 3.7f, 7.2f, 3.7f, 7.2f, 5.7f)
                lineTo(7.2f, 10.3f); lineTo(17.8f, 4.3f)
                cubicTo(19.3f, 3.4f, 20.4f, 4.4f, 20.4f, 5.9f)
                lineTo(20.4f, 18.1f); cubicTo(20.4f, 19.6f, 19.3f, 20.6f, 17.8f, 19.7f)
                lineTo(7.2f, 13.7f); lineTo(7.2f, 18.3f)
                cubicTo(7.2f, 20.3f, 4.2f, 20.3f, 4.2f, 18.3f); close()
            }
            val play = Path().apply {
                moveTo(7.8f, 6.5f); cubicTo(7.8f, 4.5f, 9.8f, 3.8f, 11.2f, 4.8f)
                lineTo(19.6f, 10.4f); cubicTo(20.8f, 11.1f, 20.8f, 12.9f, 19.6f, 13.6f)
                lineTo(11.2f, 19.2f); cubicTo(9.8f, 20.2f, 7.8f, 19.5f, 7.8f, 17.5f); close()
            }
            val repeat = Path().apply {
                moveTo(6.9f, 17.8f); cubicTo(1.5f, 12.4f, 5.3f, 4.5f, 12.6f, 4.5f)
                lineTo(13.9f, 4.5f); moveTo(12.1f, 2.6f); lineTo(14.1f, 4.5f); lineTo(12.1f, 6.5f)
                moveTo(17.1f, 6.2f); cubicTo(22.5f, 11.6f, 18.7f, 19.5f, 11.4f, 19.5f)
                lineTo(10.1f, 19.5f); moveTo(11.9f, 17.5f); lineTo(9.9f, 19.5f); lineTo(11.9f, 21.4f)
            }
            onDrawBehind {
                scale(unit, unit, Offset.Zero) {
                    when (kind) {
                        StudioGlyph.PREVIOUS -> drawPath(skip, tint)
                        StudioGlyph.NEXT -> scale(-1f, 1f, Offset(12f, 12f)) { drawPath(skip, tint) }
                        StudioGlyph.PLAY -> drawPath(play, tint)
                        StudioGlyph.PAUSE -> {
                            drawRoundRect(tint, Offset(6.2f, 4.6f), Size(4.2f, 14.8f), CornerRadius(1.5f))
                            drawRoundRect(tint, Offset(13.6f, 4.6f), Size(4.2f, 14.8f), CornerRadius(1.5f))
                        }
                        StudioGlyph.QUEUE -> for (row in 0..2) {
                            val y = 6f + 6f * row
                            drawCircle(tint, 1.4f, Offset(3.9f, y))
                            drawRoundRect(tint, Offset(7.7f, y - 1.35f), Size(if (row == 1) 11.1f else 13.5f, 2.7f),
                                CornerRadius(1.35f))
                        }
                        StudioGlyph.LOOP -> drawPath(repeat, tint, style = Stroke(2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }
            }
        },
    ) {}
}
