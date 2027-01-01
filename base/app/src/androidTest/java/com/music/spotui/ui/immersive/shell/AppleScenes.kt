/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Pages laid out like two screens of Apple's Music app, point for point at a 402 x 874 screen, in
 * plain colours and made-up words: what lies under the bars is where Apple's has it, so the glass
 * over the two can be set side by side. Nothing here is Apple's art.
 */

private val Ink = Color(0xFF0B0B0C)
private val Soft = Color(0xFF8A8A8E)

@Composable
private fun At(x: Float, y: Float, width: Float, height: Float, colour: Color, radius: Float = 0f, content: @Composable () -> Unit = {}) {
    Box(Modifier.offset(x.dp, y.dp).size(width.dp, height.dp).clip(RoundedCornerShape(radius.dp)).background(colour)) { content() }
}

@Composable
private fun Words(x: Float, y: Float, words: String, size: Float, colour: Color, weight: FontWeight = FontWeight.Normal) {
    Text(words, style = TextStyle(fontSize = size.sp, fontWeight = weight, color = colour), maxLines = 1, modifier = Modifier.offset(x.dp, y.dp))
}

/** Two columns of coloured cards, as Search. */
@Composable
internal fun AppleSearchScene() {
    val cards = listOf(
        Color.Black to "Live", Color(0xFFE2B100) to "Hits",
        Color(0xFFC2BC00) to "Alternative", Color(0xFFF55C8C) to "Pop",
        Color(0xFF5D87E8) to "Hip-Hop", Color(0xFFD98217) to "Country",
        Color(0xFF00BB76) to "Dance", Color(0xFFE95D3C) to "Rock",
        Color(0xFFED3882) to "Latin", Color(0xFF9372DC) to "R&B",
        Color(0xFF6F2222) to "Road Trip", Color(0xFF2B1A26) to "Exclusives",
        Color(0xFF171136) to "Charts", Color(0xFFFC0140) to "Videos",
    )
    val tops = floatArrayOf(174f, 284f, 394f, 504f, 615f, 725f, 835f)
    Box(Modifier.fillMaxSize().immersiveHazeSource().background(Color.White)) {
        Words(21f, 66f, "Search", 34f, Ink, FontWeight.Bold)
        At(21f, 118f, 360f, 44f, Color(0xFFEEEEF0), 22f) {
            Words(44f, 11f, "Artists, Songs, Lyrics & More", 17f, Soft)
        }
        cards.forEachIndexed { index, (colour, name) ->
            val x = if (index % 2 == 0) 21.5f else 208.5f
            At(x, tops[index / 2], 173f, 98f, colour, 12f) {
                if (name == "Road Trip") {
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF6F2222), Color(0xFFFF7A3C)))))
                }
                Box(Modifier.size(56.dp).offset(96.dp, 22.dp).clip(RoundedCornerShape(28.dp)).background(Color.Black.copy(alpha = 0.35f)))
                Words(12f, 64f, name, 17f, Color.White, FontWeight.SemiBold)
            }
        }
    }
}

/** A white list of songs, as the foot of New. */
@Composable
internal fun AppleNewScene() {
    Box(Modifier.fillMaxSize().immersiveHazeSource().background(Color.White)) {
        Words(21f, 66f, "New", 34f, Ink, FontWeight.Bold)
        At(21.5f, 219f, 330f, 220f, Color.Black, 12f) {
            Words(60f, 30f, "ELTON JOHN", 22f, Color.White, FontWeight.Bold)
            Words(130f, 70f, "BABY KEEM", 22f, Color.White, FontWeight.Bold)
            Words(40f, 110f, "SKYE NEWMAN", 22f, Color.White, FontWeight.Bold)
            Words(110f, 150f, "ARLO PARKS", 22f, Color.White, FontWeight.Bold)
        }
        Words(21f, 465f, "2026 Nominees >", 22f, Ink, FontWeight.Bold)
        At(21.5f, 495f, 159f, 90f, Color(0xFF2E3A44), 8f)
        At(193f, 495f, 159f, 90f, Color(0xFF6B3A22), 8f)
        Words(21f, 592f, "Patient Zero", 13f, Ink)
        Words(193f, 592f, "Made you look", 13f, Ink)
        Words(21f, 653f, "Best New Songs >", 22f, Ink, FontWeight.Bold)
        val songs = listOf(
            Triple("Patient Zero", "Taylor Swift", Color(0xFF9B1C3A)),
            Triple("Run-Pretend Afterhours", "Madonna & Charli xcx", Color(0xFFB488E6)),
            Triple("Second Sunrise", "The Night Kiosk", Color(0xFF151217)),
        )
        songs.forEachIndexed { index, (title, artist, colour) ->
            val y = 690f + index * 62f
            At(21.5f, y + 2f, 50f, 50f, colour, 6f)
            Words(82f, y + 5f, title, 17f, Ink)
            Words(82f, y + 30f, artist, 15f, Soft)
            At(82f, y + 58f, 262f, 0.6f, Color(0xFFD9D9DC))
            At(364f, y + 2f, 38f, 50f, listOf(Color(0xFF6C4FB0), Color(0xFFB8B8B8), Color(0xFF1E5E2A))[index], 6f)
        }
    }
}
