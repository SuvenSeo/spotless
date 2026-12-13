/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.offline

import org.junit.Assert.*
import org.junit.Test

class DownloadQueueSelectionTest {
    private val shown = listOf("a.m4a", "b.flac", "c.mp3", "d.flac")
    private fun choose(pick: String? = null, shuffle: Boolean = false) =
        selectDownloadQueue(shown, pick, shuffle) { it.endsWith(".flac") }

    @Test fun rowTapRemapsIndexAfterFilteringUnplayableItems() {
        val queue = checkNotNull(choose("d.flac"))
        assertEquals(listOf("b.flac", "d.flac"), queue.rows)
        assertEquals(1, queue.index)
        assertNull(choose("c.mp3"))
        assertNull(choose("not-shown.flac"))
    }

    @Test fun buttonsStayInTheDisplayedPlayableRows() {
        assertEquals(0, choose()?.index)
        repeat(100) {
            val queue = checkNotNull(choose(shuffle = true))
            assertTrue(queue.rows[queue.index].endsWith(".flac"))
        }
        assertNull(selectDownloadQueue(shown, null, true) { false })
        assertEquals(shown, selectDownloadQueue(shown, null, false) { true }?.rows)
    }
}
