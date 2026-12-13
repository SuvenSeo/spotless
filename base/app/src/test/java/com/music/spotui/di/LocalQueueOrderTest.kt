package com.music.spotui.di

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LocalQueueOrderTest {
    @Test fun undoUsesTheNeighbourOccurrenceNotAnEqualDuplicate() {
        data class Row(val id: String)
        val now = Row("now")
        val first = Row("A")
        val second = Row("A")
        val b = Row("B")
        val c = Row("C")
        val rows = mutableListOf(now, first, b, c)
        rows.add(LocalQueueOrder.restoreIndex(rows, 0, true, b, c) { it !== c }, second)
        assertSame(first, rows[1])
        assertSame(second, rows[3])
        assertEquals(3, LocalQueueOrder.restoreIndex(listOf(now, first, b, second), 0, true, b, second) { true })
        // A context row cannot jump ahead of newly queued songs, even when both neighbours vanished.
        assertEquals(3, LocalQueueOrder.restoreIndex(listOf(now, b, c), 0, false, now, first) { it === b || it === c })
    }

    @Test fun clearingALargeQueueUsesOneRemovalForItsManualPrefix() {
        assertEquals(listOf(1..1000), LocalQueueOrder.clearRanges((0..1001).toList(), 0) { it in 1..1000 })
        assertEquals(listOf(5..6, 2..3), LocalQueueOrder.clearRanges((0..7).toList(), 1) { it in setOf(0, 2, 3, 5, 6) })
        assertEquals(emptyList<IntRange>(), LocalQueueOrder.clearRanges(listOf(0), 0) { true })
    }

    // C is playing; Q1, Q2 were queued by the user; A, B, D are the list's next songs.
    private val order = listOf("P", "C", "Q1", "Q2", "A", "B", "D")
    private val queued = { s: String -> s.startsWith("Q") }

    @Test fun addToQueueGoesAfterTheQueuedSongsAndPlayNextFirst() {
        assertEquals(4, LocalQueueOrder.insertIndex(order, 1, next = false, isQueued = queued))
        assertEquals(2, LocalQueueOrder.insertIndex(order, 1, next = true, isQueued = queued))
        assertEquals(2, LocalQueueOrder.queuedAfter(order, 1, queued))
        // Nothing queued: "Add to queue" is the very next song, not the end of the list.
        assertEquals(2, LocalQueueOrder.insertIndex(listOf("P", "C", "A"), 1, next = false, isQueued = queued))
    }

    @Test fun aTapOnASongOfTheListKeepsTheQueuedSongsRightAfterIt() {
        val (after, at) = LocalQueueOrder.skip(order, 1, 5, queued)
        assertEquals(listOf("P", "C", "A", "B", "Q1", "Q2", "D"), after)
        assertEquals("B", after[at])
        // A tap on a queued song: it plays, nothing moves.
        assertEquals(order to 3, LocalQueueOrder.skip(order, 1, 3, queued))
    }

    @Test fun shuffleLeavesTheQueuedSongsInPlaceAndOffPutsTheListBack() {
        val on = LocalQueueOrder.shuffled(order, 1, queued) { it.reversed() }
        assertEquals(listOf("P", "C", "Q1", "Q2", "D", "B", "A"), on)
        // Back in the list's order, the queued songs still next, a song added meanwhile at the end.
        val before = listOf("A", "P", "C", "B", "D")
        val now = listOf("P", "C", "Q1", "Q2", "D", "X", "B", "A")
        assertEquals(listOf("A", "P", "C", "Q1", "Q2", "B", "D", "X"), LocalQueueOrder.unshuffled(now, 1, before, queued))
    }

    @Test fun aListPlayedShuffledFromASongKeepsEverySongOfIt() {
        // B6: picked low in the list, the songs above it play too, after it and the queued ones.
        val list = listOf("A", "B", "C", "Q1", "D")
        val on = LocalQueueOrder.shuffledWhole(list, 2, queued) { it.reversed() }
        assertEquals(listOf("C", "Q1", "D", "B", "A"), on)
        assertEquals(list.toSet(), on.toSet())
        // Back in the list's order: the picked song at its place, the queued one next.
        assertEquals(listOf("A", "B", "C", "Q1", "D"), LocalQueueOrder.unshuffled(on, 0, list.filterNot(queued), queued))
        assertEquals(emptyList<String>(), LocalQueueOrder.shuffledWhole(emptyList<String>(), 0, queued) { it })
    }

    @Test fun aSongDraggedAmongTheQueuedOnesIsMovedUp() {
        assertEquals(listOf("P", "C", "Q1", "Q2", "Q3", "A", "B"), LocalQueueOrder.settle(listOf("P", "C", "Q1", "A", "Q2", "B", "Q3"), 1, queued))
    }

    @Test fun aQueueRefreshOnlyReadsTheManuallyQueuedPrefix() {
        var reads = 0
        val many = object : AbstractList<Int>() {
            override val size = 10_000
            override fun get(index: Int): Int { reads++; return index }
        }
        assertEquals(2, LocalQueueOrder.queuedAfter(many, 127) { it < 130 })
        assertEquals(3, reads)
        assertEquals(0, LocalQueueOrder.queuedAfter(many, many.lastIndex) { true })
        assertEquals(3, reads)
        assertEquals(1, LocalQueueOrder.queuedAfter(many, -1) { it == 0 })
        assertEquals(5, reads)
    }

    @Test fun turningOffShuffleKeepsSeparateEqualTrackOccurrences() {
        data class Track(val name: String)
        val first = Track("repeat")
        val second = Track("repeat")
        val manual = Track("repeat")
        val removed = Track("removed")
        val added = Track("added")
        val current = Track("current")
        val before = listOf(first, removed, current, second)
        val order = listOf(current, manual, second, added, first)
        val actual = LocalQueueOrder.unshuffled(order, 0, before) { it === manual }
        val expected = listOf(first, current, manual, second, added)
        assertEquals(expected.size, actual.size)
        expected.indices.forEach { assertSame(expected[it], actual[it]) }
    }
}
