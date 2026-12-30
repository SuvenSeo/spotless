/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LosslessFallbackSessionTest {
    @Test fun grantSurvivesSeveralMissesAndSuccessfulLosslessStartsWithoutBecomingTheSource() {
        val backup = LosslessFallbackSession()
        assertFalse(backup.allows(true, false, true))
        backup.grant()
        val active = backup.revision
        // Only the miss path consults this; succeeding on FLAC does not consume or renew consent.
        repeat(100) {
            assertTrue(backup.allows(true, false, true))
            assertEquals(active, backup.revision)
        }
        assertFalse(LosslessFallbackSession().allows(true, false, true))
    }

    @Test fun livePlaybackRestrictionsStillWin() {
        val backup = LosslessFallbackSession().apply { grant() }
        for (prefer in listOf(true, false)) for (only in listOf(true, false)) for (here in listOf(true, false)) {
            assertEquals(prefer && !only && here, backup.allows(prefer, only, here))
        }
    }

    @Test fun resetInvalidatesOutstandingCardsAndTimeoutsEvenAcrossAnotherGrant() {
        val backup = LosslessFallbackSession()
        val card = backup.revision
        backup.clear()
        assertTrue(card != backup.revision)
        backup.grant()
        val timeout = backup.revision
        backup.clear()
        assertFalse(backup.allows(true, false, true))
        backup.grant()
        assertTrue(timeout != backup.revision)
        assertTrue(backup.allows(true, false, true))
    }
}
