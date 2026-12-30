/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ReorderMathTest {
    @Test fun sameDistanceInDpAtEachDisplayRateAndDensity() {
        for (density in listOf(1f, 2.75f, 4f)) for (hz in listOf(60, 90, 120)) {
            val end = (800 * density).toInt()
            val side = (64 * density).toInt()
            val speed = reorderSpeed(density, (end - side).toFloat(), side, 0, end, true, true)
            val step = reorderStep(speed, 1_000_000_000L / hz)
            assertEquals(360f, step * hz / density, .01f)
            assertEquals(-speed, reorderSpeed(density, 0f, side, 0, end, true, true), .01f)
        }
    }

    @Test fun noPaidBackStallsOrScrollingAtRestOrAtBoundary() {
        assertEquals(12f, reorderStep(360f, 500_000_000L), .001f)
        assertEquals(0f, reorderStep(360f, -1L), 0f)
        assertEquals(0f, reorderSpeed(1f, 0f, 64, 0, 800, false, true), 0f)
        assertEquals(0f, reorderSpeed(1f, 736f, 64, 0, 800, true, false), 0f)
        assertEquals(0f, reorderSpeed(1f, 300f, 64, 0, 800, true, true), 0f)
        assertEquals(0f, reorderSpeed(1f, 0f, 64, 0, 100, true, true), 0f)
    }

    @Test fun previewPreservesEveryOccurrenceAndDoesNotCopyTheCollectionOnCrossing() {
        val original = listOf("a1", "a2", "b", "c", "d", "a3")
        for (from in original.indices) for (to in original.indices) {
            val preview = movePreview(original, from, to)
            val expected = original.toMutableList().apply { add(to, removeAt(from)) }
            assertEquals(expected, preview)
            for (next in original.indices) {
                val moved = movePreview(preview, to, next)
                assertEquals(original.toMutableList().apply { add(next, removeAt(from)) }, moved)
            }
            assertSame(original, movePreview(preview, to, from))
        }
    }

    @Test fun deepDragReadsOnlyTheRowsAskedFor() {
        var reads = 0
        val source = object : AbstractList<Int>() {
            override val size = 10_000
            override fun get(index: Int) = index.also { reads++ }
        }
        var preview: List<Int> = source
        for (i in 9_999 downTo 1) preview = movePreview(preview, i, i - 1)
        assertEquals(0, reads)
        assertEquals(9_999, preview[0])
        assertEquals(0, preview[1])
        assertEquals(2, reads)
    }
}
