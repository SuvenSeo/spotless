/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import com.music.spotui.ui.components.drawFocusRing
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.look.ThinSlider

/**
 * The look's thin slider as a control anyone can move: named and read out by TalkBack with
 * [valueText], adjusted by its swipe actions, and by the arrow keys when a keyboard is on it.
 * [value] is in the setting's own unit, [min] to [max]; [step] is one move of a key or a swipe.
 */
@Composable
internal fun EqualizerSlider(
    name: String,
    valueText: String,
    value: Float,
    min: Float,
    max: Float,
    step: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val touch = LocalInputModeManager.current.inputMode == InputMode.Touch
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun moveTo(target: Float): Boolean {
        if (!enabled) return false
        onChange(target.coerceIn(min, max))
        onDone()
        return true
    }
    ThinSlider(
        value = (value - min) / (max - min),
        onValueChange = { if (enabled) onChange(min + it * (max - min)) },
        onValueChangeFinished = onDone,
        modifier = modifier
            .drawWithContent {
                drawContent()
                if (focused) drawFocusRing()
            }
            .onKeyEvent { event ->
                val up = if (rtl) Key.DirectionLeft else Key.DirectionRight
                val down = if (rtl) Key.DirectionRight else Key.DirectionLeft
                when {
                    event.type != KeyEventType.KeyDown -> false
                    event.key == up -> moveTo(value + step)
                    event.key == down -> moveTo(value - step)
                    else -> false
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .focusProperties { canFocus = enabled && !touch }
            .focusable(enabled)
            .clearAndSetSemantics {
                contentDescription = name
                stateDescription = valueText
                progressBarRangeInfo = ProgressBarRangeInfo(
                    value.coerceIn(min, max), min..max, (Math.round((max - min) / step) - 1).coerceAtLeast(0),
                )
                if (enabled) setProgress { moveTo(it) } else disabled()
            },
        activeColor = if (enabled) Immersive.Accent else Immersive.TextTertiary,
    )
}
