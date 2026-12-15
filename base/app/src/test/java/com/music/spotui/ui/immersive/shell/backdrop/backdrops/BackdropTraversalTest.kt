/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell.backdrop.backdrops

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class BackdropTraversalTest {
    private class Frame(var parent: Frame? = null)

    @Test fun aMovingSurfaceIsCheckedOnlyOnceEvenWhenTwoPagesAreRecorded() {
        val root = Frame()
        var child = root
        repeat(13) { child = Frame(child) }
        for (count in 1..2) {
            val sources = List(count) { Frame(root) }
            var reads = 0
            repeat(120) {
                assertSame(root, outsideSourceRoot(child, sources, { reads++; it.parent }, { it }))
            }
            assertEquals(120 * 14, reads)
        }
    }

    @Test fun aSourceNeverSamplesItselfAndAMovingParentIsNotCached() {
        val root = Frame()
        val dialog = Frame()
        val oldPage = Frame(root)
        val newPage = Frame(root)
        val surface = Frame(root)
        val pages = listOf(null, oldPage, newPage)
        fun sample() = outsideSourceRoot(surface, pages, { it.parent }, { it })
        assertSame(root, sample())
        surface.parent = oldPage
        assertNull(sample())
        surface.parent = Frame(newPage)
        assertNull(sample())
        surface.parent = dialog
        assertSame(dialog, sample())
        assertNull(outsideSourceRoot(oldPage, pages, { it.parent }, { it }))
        surface.parent = root
        assertSame(root, sample())
    }

    @Test fun matchesLegacyAncestryForEverySourceDepthAndCrossWindowCase() {
        val chain = mutableListOf(Frame())
        repeat(28) { chain.add(Frame(chain.last())) }
        val candidates = chain + listOf(null, Frame(), Frame(chain.first()))
        for (a in candidates) for (b in candidates) for (surface in chain) {
            val pages = listOf(a, b)
            val inside = pages.any { p ->
                var node: Frame? = surface
                while (node != null && node !== p) node = node.parent
                node != null
            }
            val before = if (inside) null else chain.first()
            assertSame(before, outsideSourceRoot(surface, pages, { it.parent }, { it }))
        }
    }
}
