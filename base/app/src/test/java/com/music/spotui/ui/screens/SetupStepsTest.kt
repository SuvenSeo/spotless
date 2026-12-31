/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class SetupStepsTest {
    private fun steps(perms: Boolean, look: Boolean, quality: Boolean = true, extensions: Boolean = true, short: Boolean = false) =
        Setup.firstSteps(perms, look, quality, extensions, short)

    @Test fun aFirstInstallHasTwoSteps() {
        assertEquals(listOf(STEP_LOOK, STEP_READY), steps(perms = true, look = true))
    }

    @Test fun closedOnTheLastStepComesBackToIt() {
        assertEquals(listOf(STEP_READY), steps(perms = true, look = false, short = true))
    }

    @Test fun aClassicSetupKeepsItsSteps() {
        assertEquals(listOf(STEP_INTRO, STEP_QUALITY, STEP_PERMISSIONS, STEP_EXTENSIONS), steps(perms = true, look = false))
    }

    @Test fun anUpdateShowsOnlyWhatIsNew() {
        assertEquals(listOf(STEP_EXTENSIONS), steps(perms = false, look = false, quality = false))
        assertEquals(listOf(STEP_PERMISSIONS), steps(perms = false, look = false, quality = false, extensions = false))
    }
}
