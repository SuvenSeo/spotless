/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class CollectionGesturesTest {
    @Test fun thumbReachesEndsAndIncludesFractionsOfTheRow() {
        assertEquals(0f, thumbProgress(40, 0, 0f, 7, 0f, false, true), 0f)
        assertEquals(1f, thumbProgress(40, 32, 0f, 39, 0f, true, false), 0f)
        assertEquals(.5f, thumbProgress(40, 16, 0f, 23, 0f, true, true), .0001f)
        assertEquals(16.5f / 32f, thumbProgress(40, 16, .5f, 24, .5f, true, true), .0001f)
        assertEquals(0f, thumbProgress(0, 0, 0f, 0, 0f, false, false), 0f)
    }

    @Test fun scrubbingUsesViewportSpanWithExactTopAndBottomTargets() {
        assertEquals(16f, scrubPosition(40, .5f, 8f), 0f)
        assertEquals(16.5f, scrubPosition(40, .5f, 7f), 0f)
        assertEquals(0f, scrubPosition(40, -1f, 8f), 0f)
        assertEquals(39f, scrubPosition(40, 1f, 8f), 0f)
        assertEquals(0f, scrubPosition(1, 1f, 8f), 0f)
    }

    @Test fun swipeContinuouslyTracksSmallSamplesAndRespectsDirectionAndAvailableActions() {
        for (rtl in listOf(false, true)) {
            val sign = if (rtl) -1f else 1f
            val add = SwipeBounds(96f, true, false, rtl)
            var offset = 0f
            repeat(95) { offset = add.travel(offset, sign) }
            assertEquals(0, add.side(offset))
            offset = add.travel(offset, sign)
            assertEquals(1, add.side(offset))
            assertEquals(0, add.side(add.travel(offset, -sign)))
            assertEquals(0f, add.travel(offset, -500f * sign), 0f)
            val remove = SwipeBounds(96f, false, true, rtl)
            assertEquals(-1, remove.side(remove.travel(0f, -1000f * sign)))
            assertEquals(0f, remove.travel(0f, sign), 0f)
        }
    }
}
