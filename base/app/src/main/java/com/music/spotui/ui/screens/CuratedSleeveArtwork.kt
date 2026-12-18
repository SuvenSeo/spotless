package com.music.spotui.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Original offline artwork. One static art layer, no remote content, masks or animated shaders. */
@Composable
internal fun CuratedSleeveArtwork(tint: Color, modifier: Modifier = Modifier) {
    Box(modifier.drawWithCache {
        val vertex = Offset(size.width * .80f, size.height * .16f)
        val center = Offset(size.width * -.10f, size.height * .94f)
        val disc = size.maxDimension * 1.08f
        val glow = Brush.radialGradient(
            colors = listOf(lerp(tint, Color.White, .12f), lerp(tint, Color.Black, .33f), Color(0xFF100D17)),
            center = vertex, radius = size.maxDimension * .86f + 1f,
        )
        val rim = Brush.sweepGradient(
            0.0f to Color.Black, .11f to lerp(tint, Color.White, .50f),
            .26f to tint, .40f to Color(0xFF2C1D2D), .62f to Color.Black, .85f to tint, 1f to Color.Black,
            center = center,
        )
        val lacquer = Brush.radialGradient(
            .04f to Color(0xFF160F20), .30f to lerp(tint, Color.Black, .67f), .93f to lerp(tint, Color.Black, .47f),
            1f to lerp(tint, Color.Black, .34f), center = center, radius = disc + 1f,
        )
        val grooves = (1..34).map { i -> disc * (0.40f + i * .017f) }
        val specular = (0..42).map { i ->
            val angle = (315f + i * .95f) * PI / 180f
            Offset(center.x + (cos(angle) * disc).toFloat(), center.y + (sin(angle) * disc).toFloat()) to
                (.24f * (1f - kotlin.math.abs(i - 21) / 23f))
        }
        onDrawBehind {
            drawRect(glow)
            drawCircle(lacquer, radius = disc, center = center)
            grooves.forEachIndexed { i, radius ->
                drawCircle(rim, radius = radius, center = center, alpha = if (i % 4 == 0) .57f else .26f,
                    style = Stroke(if (i % 4 == 0) 2f else 1f))
            }
            drawCircle(rim, radius = disc, center = center, style = Stroke(4f))
            specular.forEach { (dot, a) -> drawCircle(Color(0xFFFFC6A1).copy(alpha = a), 1.5f, dot) }
        }
    })
}
