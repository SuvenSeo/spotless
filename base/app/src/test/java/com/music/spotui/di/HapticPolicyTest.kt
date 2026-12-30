/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import android.view.HapticFeedbackConstants as Native
import com.music.spotui.data.preferences.HapticMode
import org.junit.Assert.*
import org.junit.Test

class HapticPolicyTest {
    @Test fun offIsSilentForEveryCueOnEverySupportedLevel() {
        for (sdk in 29..37) {
            for (cue in HapticCue.entries) assertNull(HapticPolicy.effect(cue, HapticMode.OFF, sdk))
        }
    }

    @Test fun crispAndSubtleHaveSeparateActionAndSettlingEffects() {
        assertEquals(Native.CONTEXT_CLICK, HapticPolicy.effect(HapticCue.ACTION, HapticMode.SUBTLE, 35))
        assertEquals(Native.VIRTUAL_KEY, HapticPolicy.effect(HapticCue.ACTION, HapticMode.CRISP, 35))
        assertEquals(Native.CLOCK_TICK, HapticPolicy.effect(HapticCue.SETTLE, HapticMode.SUBTLE, 35))
        assertEquals(Native.GESTURE_END, HapticPolicy.effect(HapticCue.SETTLE, HapticMode.CRISP, 35))
        assertEquals(Native.CONFIRM, HapticPolicy.effect(HapticCue.CONFIRM, HapticMode.SUBTLE, 35))
    }

    @Test fun unsupportedEffectsUseOlderNativeSemanticFallbacks() {
        assertEquals(Native.CLOCK_TICK, HapticPolicy.effect(HapticCue.DETENT, HapticMode.SUBTLE, 29))
        assertEquals(Native.CLOCK_TICK, HapticPolicy.effect(HapticCue.SETTLE, HapticMode.CRISP, 29))
        assertEquals(Native.VIRTUAL_KEY, HapticPolicy.effect(HapticCue.CONFIRM, HapticMode.SUBTLE, 29))
        assertEquals(Native.LONG_PRESS, HapticPolicy.effect(HapticCue.GRAB, HapticMode.CRISP, 33))
        assertEquals(Native.CLOCK_TICK, HapticPolicy.effect(HapticCue.TOGGLE_OFF, HapticMode.CRISP, 33))
        assertEquals(Native.SEGMENT_FREQUENT_TICK, HapticPolicy.effect(HapticCue.DETENT, HapticMode.SUBTLE, 34))
    }

    @Test fun onlyDeliberateInAppTransportRequestsUseTouchFeedback() {
        for (source in listOf("user", "keyboard", "Home Rewind", "Front Row")) {
            assertTrue(source, HapticPolicy.deliberateTransport(source))
        }
        for (source in listOf("media session", "headphones unplugged", "call", "widget", "tile", "handoff",
            "extension", "party", "stop", "auto", "not interested", "hidden song", "cli")) {
            assertFalse(source, HapticPolicy.deliberateTransport(source))
        }
    }

    @Test fun playerLandingFiresOnlyOnceAtTheRequestedEnd() {
        val landing = HapticLanding()
        assertFalse(landing.take(false))
        landing.request(open = true, deliberate = true)
        assertFalse(landing.take(false))
        assertTrue(landing.take(true))
        assertFalse(landing.take(true))
        landing.request(open = false, deliberate = true)
        assertFalse(landing.take(true))
        assertTrue(landing.take(false))
        assertFalse(landing.take(false))
    }

    @Test fun aCancelledOrPassiveReversalCannotReplayAnOlderCue() {
        val landing = HapticLanding()
        landing.request(open = true, deliberate = true)
        landing.request(open = false, deliberate = false)
        assertFalse(landing.take(true))
        assertFalse(landing.take(false))
        landing.request(open = false, deliberate = true)
        landing.request(open = true, deliberate = true)
        assertFalse(landing.take(false))
        assertTrue(landing.take(true))
    }
}
