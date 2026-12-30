/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class EmptySearchStateTest {
    @Test fun blockedRequestsAreNotEmptyResults() {
        assertEquals(EmptySearchReason.OFFLINE, emptySearchReason(true, true, false, false))
        assertEquals(EmptySearchReason.SAVER, emptySearchReason(false, true, true, false))
        assertEquals(EmptySearchReason.SAVER, emptySearchReason(false, true, false, true))
    }

    @Test fun distinguishWaitingRetryAndNoMatches() {
        assertEquals(EmptySearchReason.LOADING, emptySearchReason(false, false, true, false))
        assertEquals(EmptySearchReason.FAILED, emptySearchReason(false, false, false, true))
        assertEquals(EmptySearchReason.EMPTY, emptySearchReason(false, false, false, false))
    }
}
