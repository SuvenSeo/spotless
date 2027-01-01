/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class KeptWorkTest {
    @Test fun `the result comes back only for the very list it was made from`() {
        val work = KeptWork<List<String>>()
        val songs = listOf("b", "a")
        val sorted = listOf("a", "b")
        assertNull(work.take(songs, "title"))
        work.put(sorted, songs, "title")
        assertSame(sorted, work.take(songs, "title"))
        // An equal list is another list: it may have been filtered for another account or rule.
        assertNull(work.take(songs.toMutableList(), "title"))
        assertNull(work.take(songs, "artist"))
        assertNull(work.take(songs))
    }

    @Test fun `a page keeps one thing per key`() {
        val keep = PageKeep()
        var made = 0
        val first = keep.get("rows") { made++; StringBuilder("x") }
        assertSame(first, keep.get("rows") { made++; StringBuilder("y") })
        assertEquals(1, made)
    }
}
