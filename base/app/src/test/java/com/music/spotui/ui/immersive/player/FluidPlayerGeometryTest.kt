/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FluidPlayerGeometryTest {
    @Test fun sheetAndSleeveUseTheSameReversibleGeometry() {
        for ((start, end) in listOf(0f to 0.90f, 0f to 0.10f, 0.15f to 0.75f)) {
            val forward = (-50..1050).map { playerBlend(it / 1000f, start, end) }
            assertEquals(0f, forward.first(), 0f)
            assertEquals(1f, forward.last(), 0f)
            assertTrue(forward.zipWithNext().all { (a, b) -> b >= a && b - a <= 0.016f })
            assertEquals(forward, (1050 downTo -50).map { playerBlend(it / 1000f, start, end) }.reversed())
        }
    }

    @Test fun settleByTravelAndMomentumNotRawDevicePixels() {
        for (travel in listOf(480f, 860f, 1980f, 3400f)) {
            assertFalse(playerPullCloses(0.33f * travel, 0f, travel))
            assertTrue(playerPullCloses(0.38f * travel, 0.7f * travel, travel))
            assertTrue(playerPullCloses(0.51f * travel, 0f, travel))
            assertFalse(playerPullCloses(0.62f * travel, -1.1f * travel, travel))
            assertFalse(playerPullCloses(0.035f * travel, 8f * travel, travel))
        }
        assertFalse(playerPullCloses(200f, 800f, 0f))
        assertFalse(playerPullCloses(500f, Float.NaN, 600f))
    }

    @Test fun miniPullReturnsOnReversalAndTravelsWithAFlick() {
        for (travel in listOf(480f, 860f, 1980f, 3400f)) {
            assertFalse(miniPullOpens(0.1f * travel, 0f, travel))
            assertTrue(miniPullOpens(0.12f * travel, -1.2f * travel, travel))
            assertTrue(miniPullOpens(0.3f * travel, 0f, travel))
            assertFalse(miniPullOpens(0.51f * travel, 1.1f * travel, travel))
            assertFalse(miniPullOpens(0.02f * travel, -8f * travel, travel))
        }
    }

    @Test fun elapsedChipNeverLeavesTheSeekTrack() {
        for (width in listOf(64, 223, 1094)) {
            for (label in listOf(42, 63, 128)) {
                val last = (width - label).coerceAtLeast(0)
                val positions = (-5..105).map { scrubLabelLeft(it / 100f, width, label) }
                assertEquals(0, positions.first())
                assertEquals(last, positions.last())
                assertTrue(positions.all { it in 0..last })
                assertTrue(positions.zipWithNext().all { (a, b) -> b >= a })
            }
        }
        assertEquals(0, scrubLabelLeft(Float.NaN, 500, 45))
    }
}
