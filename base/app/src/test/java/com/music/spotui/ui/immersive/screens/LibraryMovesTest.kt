/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import com.music.spotui.data.entity.LibraryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryMovesTest {
    private val entries = listOf("liked", "pin", "one", "two").map {
        LibraryEntry(it, it, "", "", true, pinned = it == "pin")
    }
    private val saves = mutableListOf<Pair<String, List<String>>>()
    private fun moves(level: String? = "folder") = LibraryMoves(entries, level, 1) { at, keys -> saves += at to keys }

    @Test fun noOpAndCancellationKeepSort() {
        val order = moves()
        assertFalse(order.finish(true))
        assertTrue(order.move(2, 3))
        assertFalse(order.finish(false))
        assertEquals(entries, order.rows.value)
        assertTrue(order.move(2, 3))
        assertTrue(order.move(3, 2))
        assertFalse(order.finish(true))
        assertTrue(saves.isEmpty())
    }

    @Test fun dropSavesOnceWithoutFixedEntries() {
        val order = moves()
        assertTrue(order.move(2, 3))
        assertTrue(order.finish(true))
        assertFalse(order.finish(true))
        assertTrue(order.move(3, 2))
        assertFalse(order.finish(false))
        assertEquals("two", order.rows.value[2].spotifyId)
        assertEquals(listOf("folder" to listOf("pin", "two", "one")), saves)
    }

    @Test fun fixedItemsAndFilteredRowsCannotMove() {
        val order = moves()
        assertFalse(order.move(2, 0))
        assertFalse(order.move(1, 2))
        assertFalse(order.move(3, 4))
        assertFalse(moves(null).move(2, 3))
        assertTrue(saves.isEmpty())
    }
}
