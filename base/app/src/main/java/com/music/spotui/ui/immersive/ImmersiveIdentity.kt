package com.music.spotui.ui.immersive

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.music.spotui.data.preferences.Spotless13LookPref

/**
 * Liked Songs uses one palette from the shortcut and artist row through to the collection.
 * Read the switch at the point of use: opening a page must not pin its palette for the session.
 */
object ImmersiveIdentity {
    val LikedPink = Color(0xFFE63E6D)
    val LikedCoral = Color(0xFFF0605A)
    val LikedAmber = Color(0xFFF79A52)

    private class Palette(top: Color, middle: Color, end: Color, val tint: Color, foot: Color) {
        val sleeve = Brush.linearGradient(listOf(top, middle, end))
        val wash = listOf(top, middle, tint, foot)
    }
    private val modern = Palette(LikedPink, LikedCoral, LikedAmber, Color(0xFF8C2A4A), Color(0xFF3A1222))
    private val original = Palette(
        Color(0xFF450AF5), Color(0xFF8E8EE5), Color(0xFFC4EFD9), Color(0xFF4A3FA8), Color(0xFF26195C),
    )
    private val liked get() = if (Spotless13LookPref.on) original else modern

    val LikedSleeve: Brush get() = liked.sleeve
    val LikedWash: List<Color> get() = liked.wash
    val LikedTint: Color get() = liked.tint
}
