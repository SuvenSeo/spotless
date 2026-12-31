/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import com.music.spotui.data.preferences.Transparency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CuratedLookTest {
    @Test fun everyLookIsRecognisedFromItsOwnParts() {
        assertEquals(CuratedLook.entries.size, CuratedLook.entries.map { it.parts }.toSet().size)
        for (look in CuratedLook.entries) assertEquals(look, CuratedLook.of(look.parts))
    }

    @Test fun oneChangedSwitchIsTheUsersOwnMix() {
        assertNull(CuratedLook.of(CuratedLook.SPOTLESS.parts.copy(material = Transparency.SOLID)))
    }
}
