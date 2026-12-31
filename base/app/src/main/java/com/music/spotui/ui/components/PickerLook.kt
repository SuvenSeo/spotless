package com.music.spotui.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.navigation.isImmersive
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.LookMuted

/*
 * The playlist pickers ("Saved in", "Add to playlist") are drawn once for both looks. Classic keeps
 * its green, its grey and its square covers; Immersive takes the look's one accent, a grey that
 * reads on the glass in light and dark, and its rounded covers.
 */

/** A link or a tick: the look's accent, as ink. */
internal val PickerAccent: Color
    @Composable get() = if (isImmersive()) Immersive.AccentInk else AppAccent

/** The fill of the one filled button, and the words on it. */
internal val PickerFill: Color
    @Composable get() = if (isImmersive()) Immersive.Accent else AppAccent
internal val PickerOnFill: Color
    @Composable get() = if (isImmersive()) Immersive.OnAccent else Color.Black

/** Second lines and hints. */
internal val PickerQuiet: Color
    @Composable get() = if (isImmersive()) LookMuted else Color.Gray

/** A field or an empty tile on the sheet. */
internal val PickerPlate: Color
    @Composable get() = if (isImmersive()) Immersive.PressedFill else com.music.spotui.ui.theme.tone(0xFF2A2A2A)

private val ClassicCover = RoundedCornerShape(4.dp)
private val ImmersiveCoverShape = RoundedCornerShape(8.dp)
internal val PickerCover: Shape
    @Composable get() = if (isImmersive()) ImmersiveCoverShape else ClassicCover
