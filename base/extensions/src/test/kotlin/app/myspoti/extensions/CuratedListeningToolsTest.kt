package app.myspoti.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CuratedListeningToolsTest {
    private fun row(uri: String, title: String = uri, provider: String = "spotify") =
        CuratedQueueDuplicates.Occurrence(provider, uri, title)

    @Test fun stableVersionedToolIdsAreResolvedExactly() {
        assertEquals(CuratedTool.QueueTime, CuratedTool.resolve(CuratedQueueTime.KEY))
        assertEquals(CuratedTool.QueueDuplicates, CuratedTool.resolve("spotless.tool.queue-duplicates@1"))
        assertNull(CuratedTool.resolve("spotless.tool.queue-duplicates@2"))
        assertNull(CuratedTool.resolve(null))
    }

    @Test fun installedDisabledAndRemovedAreDistinct() {
        val tool = CuratedTool.QueueTime
        val state = CuratedToolLifecycle.restore(tool, null, CuratedQueueTime.KEY)
        assertEquals(CuratedToolState.Enabled, state)
        val disabled = CuratedToolLifecycle.next(state, CuratedToolAction.Disable)
        assertEquals(CuratedToolState.Disabled, disabled)
        assertEquals(disabled, CuratedToolLifecycle.restore(tool, tool.key, null))
        assertEquals(CuratedToolState.Enabled, CuratedToolLifecycle.next(disabled, CuratedToolAction.Enable))
        assertNull(CuratedToolLifecycle.next(disabled, CuratedToolAction.Remove))
        assertNull(CuratedToolLifecycle.next(null, CuratedToolAction.Enable))
        assertEquals(CuratedToolState.Enabled, CuratedToolLifecycle.next(null, CuratedToolAction.Install))
    }

    @Test fun wrongOrInconsistentVersionsNeverBecomeActiveOrInstalled() {
        val tool = CuratedTool.QueueDuplicates
        assertNull(CuratedToolLifecycle.restore(tool, null, "spotless.tool.queue-duplicates@2"))
        assertNull(CuratedToolLifecycle.restore(tool, "spotless.tool.queue-duplicates@2", tool.key))
        assertNull(CuratedToolLifecycle.restore(tool, tool.key, CuratedTool.QueueTime.key))
        assertNull(CuratedToolLifecycle.restore(tool, null, null))
    }

    @Test fun repeatedOccurrencesPreserveTheirFirstOrderAndNeverChangeInput() {
        val a = row("A", "First")
        val b = row("B", "Second")
        val c = row("C", "Unique")
        val queue = mutableListOf(a, b, b, a, c, a)
        assertEquals(listOf(CuratedQueueDuplicates.Repeated("First", 3),
            CuratedQueueDuplicates.Repeated("Second", 2)), CuratedQueueDuplicates.find(queue.asSequence()))
        assertEquals(listOf(a, b, b, a, c, a), queue)
    }

    @Test fun sameTitleMissingIdentityAndDifferentProvidersAreNeverMerged() {
        val rows = sequenceOf(row("A", "Same"), row("B", "Same"), row("A", "Same", "local"),
            row("", "Same"), row("", "Same"), row("A", "Same", ""), row("A", "Same", ""))
        assertEquals(emptyList<CuratedQueueDuplicates.Repeated>(), CuratedQueueDuplicates.find(rows))
    }

    @Test fun realOccurrencesRetainTheFirstUsableLabel() {
        val rows = sequenceOf(row("A", ""), row("A", "Readable"), row("A", "Later"))
        assertEquals(listOf(CuratedQueueDuplicates.Repeated("Readable", 3)), CuratedQueueDuplicates.find(rows))
    }
}
