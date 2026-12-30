package com.music.spotui.di

import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.LastSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LastSessionTest {
    private fun song(i: Int) = SongsModel(i, "t$i", "a", "s", "c", "local:u$i", spotifyTrackId = "id$i", durationMs = 1000)

    @Test fun queueRoundTrips() {
        val q = listOf(song(1), song(2))
        assertEquals(q, LastSession.decodeQueue(LastSession.encodeQueue(q)))
    }

    @Test fun queueIsCappedAndBadInputIsEmpty() {
        assertEquals(100, LastSession.decodeQueue(LastSession.encodeQueue((1..150).map(::song))).size)
        assertTrue(LastSession.decodeQueue("{broken").isEmpty())
        assertTrue(LastSession.decodeQueue(null).isEmpty())
    }

    @Test fun theSavedQueueStartsAtItsSongAndHoldsOnlyItsOwn() {
        val page = listOf(song(1), song(2), song(3), song(2))
        // Drop the stale prefix, not a deliberate repeat of the current song later in the queue.
        val saved = LastSession.queueFor("id2", page)
        assertEquals(listOf(song(2), song(3), song(2)), saved)
        assertEquals(saved, LastSession.decodeQueue(LastSession.encodeQueue(saved)))
        // A queue read just after a skip belongs to the song left: not saved with the new one.
        assertTrue(LastSession.queueFor("id9", page).isEmpty())
        assertTrue(LastSession.queueFor("", page).isEmpty())
    }

    @Test fun snapshotPreservesEveryOccurrenceManualOrderAndShuffle() {
        val now = LastSession.QueueEntry("now", song(1), LastSession.SOURCE_LOCAL)
        val a = LastSession.QueueEntry("first", song(2), "extension", manual = true)
        val b = LastSession.QueueEntry("second", song(2), LastSession.SOURCE_SPOTIFY, manual = true)
        val tail = (3..153).map { LastSession.QueueEntry("entry-$it", song(it), LastSession.SOURCE_LOCAL) }
        val snapshot = LastSession.QueueSnapshot(
            now, listOf(b, a) + tail, shuffled = true,
            unshuffledOccurrenceIds = listOf("first", "second") + tail.map { it.occurrenceId },
        )
        assertEquals(snapshot, LastSession.decodeSnapshot(LastSession.encodeSnapshot(snapshot)))
    }

    @Test fun flatQueueMigratesWithoutInventingManualMarkersOrDroppingRepeats() {
        val original = listOf(song(1), song(2), song(2))
        val old = LastSession.encodeQueue(original)
        val migrated = checkNotNull(LastSession.decodeSnapshot(old, LastSession.SOURCE_LOCAL))
        val entries = listOf(migrated.current) + migrated.upcoming
        assertEquals(original, entries.map { it.song })
        assertEquals(listOf("legacy-0", "legacy-1", "legacy-2"), entries.map { it.occurrenceId })
        assertTrue(entries.all { !it.manual && it.source == LastSession.SOURCE_LOCAL })
        assertFalse(migrated.shuffled)
        assertEquals(null, LastSession.decodeSnapshot("{broken"))
    }

    @Test fun olderPausedEngineStateDoesNotReplaceLocalSession() {
        assertTrue(LastSession.engineStateIsStale(LastSession.SOURCE_LOCAL, 2000, 1000, true))
        assertFalse(LastSession.engineStateIsStale(LastSession.SOURCE_LOCAL, 2000, 3000, true))
        assertFalse(LastSession.engineStateIsStale(LastSession.SOURCE_LOCAL, 2000, 1000, false))
        assertFalse(LastSession.engineStateIsStale(LastSession.SOURCE_SPOTIFY, 2000, 1000, true))
    }
    @Test fun delayedEncodeFromOlderQueueCannotCommitAfterNextRevisionOrLogout() {
        val saves = LastSession.SaveGeneration()
        val first = saves.next()
        val afterReorder = saves.next()
        org.junit.Assert.assertFalse(saves.isCurrent(first))
        org.junit.Assert.assertTrue(saves.isCurrent(afterReorder))
        saves.next() // The owner or current track has moved on.
        org.junit.Assert.assertFalse(saves.isCurrent(afterReorder))
    }
}
