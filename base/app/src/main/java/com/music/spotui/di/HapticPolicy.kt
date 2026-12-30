/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import android.annotation.SuppressLint
import android.view.HapticFeedbackConstants as Native
import com.music.spotui.data.preferences.HapticMode

internal enum class HapticCue {
    ACTION, PICK, DETENT, ARM, GRAB, SETTLE, CONFIRM, REJECT, TOGGLE_ON, TOGGLE_OFF, TEXT,
}

internal object HapticPolicy {
    fun deliberateTransport(source: String): Boolean =
        source == "user" || source == "keyboard" || source == "Home Rewind" || source == "Front Row"

    @SuppressLint("InlinedApi") // The explicit sdk argument gates every newer constant and is tested.
    fun effect(cue: HapticCue, mode: HapticMode, sdk: Int): Int? {
        if (mode == HapticMode.OFF) return null
        val crisp = mode == HapticMode.CRISP
        return when (cue) {
            HapticCue.ACTION -> if (crisp) Native.VIRTUAL_KEY else Native.CONTEXT_CLICK
            HapticCue.PICK -> if (sdk >= 34 && crisp) Native.SEGMENT_TICK else Native.CLOCK_TICK
            HapticCue.DETENT -> if (sdk >= 34) {
                if (crisp) Native.SEGMENT_TICK else Native.SEGMENT_FREQUENT_TICK
            } else Native.CLOCK_TICK
            HapticCue.ARM -> if (sdk >= 34 && crisp) Native.GESTURE_THRESHOLD_ACTIVATE else Native.CLOCK_TICK
            HapticCue.GRAB -> if (sdk >= 34 && crisp) Native.DRAG_START else Native.LONG_PRESS
            HapticCue.SETTLE -> if (crisp && sdk >= 30) Native.GESTURE_END else Native.CLOCK_TICK
            HapticCue.CONFIRM -> if (sdk >= 30) Native.CONFIRM else Native.VIRTUAL_KEY
            HapticCue.REJECT -> if (sdk >= 30) Native.REJECT else Native.CONTEXT_CLICK
            HapticCue.TOGGLE_ON -> if (sdk >= 34) Native.TOGGLE_ON else Native.CLOCK_TICK
            HapticCue.TOGGLE_OFF -> if (sdk >= 34) Native.TOGGLE_OFF else Native.CLOCK_TICK
            HapticCue.TEXT -> Native.TEXT_HANDLE_MOVE
        }
    }
}

/** An explicit player gesture owns one endpoint. A passive reversal or cancellation clears it. */
internal class HapticLanding {
    private var requested: Boolean? = null

    fun request(open: Boolean, deliberate: Boolean) {
        requested = open.takeIf { deliberate }
    }

    fun take(open: Boolean): Boolean {
        if (requested != open) return false
        requested = null
        return true
    }
}
