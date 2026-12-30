/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.preferences

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAudioCompatibilityTest {
    @Test fun defaultsAreLimitedToTheAffectedModelAndAndroidVersion() {
        assertTrue(LocalAudioCompatibility.defaultFor("SM-S721B", 37))
        assertFalse(LocalAudioCompatibility.defaultFor("SM-S721B", 36))
        assertFalse(LocalAudioCompatibility.defaultFor("SM-S721U", 37))
        assertFalse(LocalAudioCompatibility.defaultFor("Pixel 10", 37))
    }

    @Test fun compatibilityDoesNotRequireSkippingSilence() {
        assertFalse(LocalAudioCompatibility.allowFloat(compatibleOutput = true, skipSilence = false))
        assertFalse(LocalAudioCompatibility.allowFloat(compatibleOutput = false, skipSilence = true))
        assertTrue(LocalAudioCompatibility.allowFloat(compatibleOutput = false, skipSilence = false))
    }
}
