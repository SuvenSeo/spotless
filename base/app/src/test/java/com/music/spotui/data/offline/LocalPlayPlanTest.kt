package com.music.spotui.data.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalPlayPlanTest {
    private val have = setOf("a", "b", "c")
    private fun plan(ordered: List<String>, picked: Int, complete: Boolean = true, offline: Boolean = false, saver: Boolean = false) =
        LocalPlayPlan.downloads(ordered, picked, complete, offline, saver) { it in have }

    @Test fun eitherOccurrenceKeepsItsOwnSuccessor() {
        val rows = listOf("a", "b", "a", "c")
        for ((offline, saver) in listOf(false to false, true to false, false to true)) {
            val first = plan(rows, 0, offline = offline, saver = saver)!!
            val second = plan(rows, 2, offline = offline, saver = saver)!!
            assertEquals(rows, first.rows)
            assertEquals(rows, second.rows)
            assertEquals("b", first.rows[first.start + 1])
            assertEquals("c", second.rows[second.start + 1])
        }
    }

    @Test fun filteredRowsDoNotMovePickToEarlierDuplicate() {
        assertEquals(LocalPlayPlan.Selection(listOf("a", "b", "a", "c"), 2),
            plan(listOf("a", "missing", "b", "a", "c"), 3, offline = true))
    }

    @Test fun onlinePartlyDownloadedListStreams() = assertNull(plan(listOf("a", "b", "x"), 0))
    @Test fun onlineListNotFullyLoadedStreams() = assertNull(plan(listOf("a", "b"), 0, complete = false))
    @Test fun onlinePickedSongNotDownloadedStreams() = assertNull(plan(listOf("a", "b", "x"), 2))
    @Test fun offlineUnavailablePickDoesNotPlayTheFirstRow() = assertNull(plan(listOf("a", "x"), 1, offline = true))
    @Test fun alreadyMissingFileNeverSelectsADifferentOccurrence() =
        assertNull(LocalPlayPlan.available(listOf("a", "b", "a"), 1) { it.takeIf { key -> key == "a" } })

    @Test fun blankIdsAreIgnored() =
        assertEquals(LocalPlayPlan.Selection(listOf("a"), 0), plan(listOf("a", ""), 0))

    @Test fun duplicateDeviceFileRowsCanBeSelectedByRowUid() {
        data class Row(val file: String, val uid: String)
        val first = Row("a.flac", "r1")
        val second = Row("a.flac", "r2")
        val rows = listOf(first, Row("missing", "r3"), second, Row("b.flac", "r4"))
        val picked = LocalPlayPlan.occurrence(rows, second.copy(), Row::uid)
        val queue = LocalPlayPlan.available(rows, picked) { it.file.takeUnless { name -> name == "missing" } }
        assertEquals(LocalPlayPlan.Selection(listOf("a.flac", "a.flac", "b.flac"), 1), queue)
        assertEquals(-1, LocalPlayPlan.occurrence(rows, Row("a.flac", "deleted"), Row::uid))
    }

    @Test fun indexedFileChecksAreMemoizedByRecordingNotByPosition() {
        val rows = listOf("a", "b", "a", "c", "a")
        val checked = mutableListOf<String>()
        val queue = LocalPlayPlan.downloads(rows, 2, true, false, false) { checked.add(it); true }
        assertEquals(LocalPlayPlan.Selection(rows, 2), queue)
        assertEquals(listOf("a", "b", "c"), checked)
    }
}
