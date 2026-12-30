/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LikedRecentMarqueeTest {
    @Test fun coversAreChronologicalDistinctAndBounded() {
        val covers = listOf("  cover-0 ", "", "cover-0", " cover-1 ") + (2..100).map { "cover-$it" }
        assertEquals((0 until 12).map { "cover-$it" }, boundedLikedMarqueeCovers(covers))
        assertEquals(emptyList<String>(), boundedLikedMarqueeCovers(listOf("", " ", "\t")))
        assertEquals(listOf("first"), boundedLikedMarqueeCovers(listOf("first", "first")))
    }
    @Test fun motionOnlyRunsWhenVisibleResumedAndMotionAllowed() {
        for (visible in listOf(true, false)) for (resumed in listOf(true, false))
            for (allowed in listOf(true, false)) for (paused in listOf(true, false)) {
                assertEquals(
                    visible && resumed && allowed && !paused,
                    likedMarqueeAdvances(visible, resumed, allowed, paused),
                )
            }
    }
    @Test fun rowsMatchApprovedSpeedAndOpposeEachOther() {
        val tileStep = 119f
        assertEquals(-tileStep, likedMarqueeShift(6_000_000_000L, 6, tileStep, 0), .0001f)
        assertEquals(tileStep, likedMarqueeShift(7_000_000_000L, 6, tileStep, 1), .0001f)
        assertEquals(0f, likedMarqueeShift(36_000_000_000L, 6, tileStep, 0), .0001f)
        assertEquals(0f, likedMarqueeShift(42_000_000_000L, 6, tileStep, 1), .0001f)
        assertEquals(
            likedMarqueeShift(3_000_000_000L, 6, tileStep, 0),
            likedMarqueeShift(3_000_000_000L, 3, tileStep, 0),
            .0001f,
        )
        assertTrue(likedMarqueeShift(1_000_000_000L, 6, tileStep, 1) > 0f)
        assertFalse(likedMarqueeShift(1_000_000_000L, 6, tileStep, 0) > 0f)
    }
    @Test fun shiftStaysBoundedAndLoopSeamsMatch() {
        for (count in 3..6) for (row in 0..1) {
            val period = (if (row == 0) 6_000_000_000L else 7_000_000_000L) * count
            val distance = count * 119f
            val justBefore = likedMarqueeShift(period - 1, count, 119f, row)
            val atWrap = likedMarqueeShift(period, count, 119f, row)
            assertEquals(distance, kotlin.math.abs(justBefore), .0001f)
            assertEquals(0f, atWrap, .0001f)
            assertTrue(kotlin.math.abs(likedMarqueeShift(Long.MAX_VALUE, count, 119f, row)) <= distance)
        }
        assertEquals(0f, likedMarqueeShift(1L, 0, 119f, 0), .0001f)
        assertEquals(0f, likedMarqueeShift(-1L, 3, 119f, 0), .0001f)
    }
}
