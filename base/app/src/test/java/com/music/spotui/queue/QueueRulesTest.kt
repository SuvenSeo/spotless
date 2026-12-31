package com.music.spotui.queue

import com.music.spotui.data.entity.SongsModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueRulesTest {
    /** Makes the moves one after the other, as the player does. */
    private fun <T> played(rows: List<T>, moves: List<QueueRules.Move<T>>): List<T> {
        val out = rows.toMutableList()
        for (m in moves) {
            out.remove(m.item)
            out.add(out.indexOf(m.anchor) + if (m.after) 1 else 0, m.item)
        }
        return out
    }

    @Test fun movesReachAnyOrder() {
        val random = Random(7)
        repeat(300) {
            val rows = (0 until random.nextInt(2, 14)).toList()
            val target = rows.shuffled(random)
            assertEquals(target, played(rows, QueueRules.moves(rows, target)))
        }
    }

    @Test fun rowsAlreadyInOrderAreNotMoved() {
        assertEquals(1, QueueRules.moves(listOf("a", "b", "c", "d"), listOf("b", "c", "d", "a")).size)
        assertEquals(listOf(QueueRules.Move("c", "a", false)), QueueRules.moves(listOf("a", "b", "c"), listOf("c", "a", "b")))
        assertTrue(QueueRules.moves(listOf("a", "b"), listOf("a", "b")).isEmpty())
    }

    @Test fun aQueueThatChangedMeanwhileIsLeftAlone() {
        assertTrue(QueueRules.moves(listOf("a", "b"), listOf("b", "c")).isEmpty())
        assertTrue(QueueRules.moves(listOf("a", "b", "c"), listOf("b", "a")).isEmpty())
    }

    @Test fun shufflingAlwaysChangesTheOrder() {
        repeat(50) { seed ->
            val dealt = QueueRules.dealt(listOf(1, 2), Random(seed))
            assertNotEquals(listOf(1, 2), dealt)
            assertEquals(setOf(1, 2), dealt.toSet())
        }
        assertEquals(listOf(1), QueueRules.dealt(listOf(1)))
    }

    @Test fun aPlaylistTakesSongsAndEpisodesButNoFilesOfThePhone() {
        val song = SongsModel(1, "Song", "", "", "", "spotify:track:t|Song", spotifyTrackId = "t")
        val episode = SongsModel(2, "Episode", "", "", "", "episode:e")
        val file = SongsModel(3, "File", "", "", "", "local:content://file")
        assertEquals(listOf("spotify:track:t", "spotify:episode:e"), QueueRules.playlistUris(listOf(song, file, episode)))
    }
}
