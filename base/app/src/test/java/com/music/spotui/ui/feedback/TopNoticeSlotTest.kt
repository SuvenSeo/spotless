/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.feedback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopNoticeSlotTest {
    @Test fun theMostUrgentNoticeStandsAlone() {
        TopNoticeSlot.want(TopNotice.OFFLINE)
        assertTrue(TopNoticeSlot.free(TopNotice.OFFLINE))
        TopNoticeSlot.want(TopNotice.RECOVERY)
        assertFalse(TopNoticeSlot.free(TopNotice.OFFLINE))
        assertFalse(TopNoticeSlot.free(TopNotice.PLAYER_BROKEN))
        assertTrue(TopNoticeSlot.free(TopNotice.RECOVERY))
        TopNoticeSlot.drop(TopNotice.RECOVERY)
        assertTrue(TopNoticeSlot.free(TopNotice.OFFLINE))
        TopNoticeSlot.drop(TopNotice.OFFLINE)
        assertTrue(TopNoticeSlot.empty)
    }
}
