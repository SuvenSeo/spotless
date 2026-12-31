package com.music.spotui.queue

import com.music.spotui.queue.AlbumRunRules.Now
import com.music.spotui.queue.AlbumRunRules.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AlbumRunRulesTest {
    private val album = "spotify:album:a"
    private fun step(now: Now, landed: Boolean = true, waitedOut: Boolean = false) = AlbumRunRules.step(album, now, landed, waitedOut)

    @Test fun goesOnToTheNextAlbumOnlyWhenThePlayerDid() {
        assertEquals(Step.PLAYING, step(Now("t", album, false, false)))
        assertEquals(Step.ALBUM_OVER, step(Now("x", "", false, suggested = true)))
        // Autoplay that keeps the album as its context is still autoplay.
        assertEquals(Step.ALBUM_OVER, step(Now("x", album, false, suggested = true)))
    }

    @Test fun anotherPickEndsTheRun() {
        assertEquals(Step.LEFT, step(Now("x", "spotify:playlist:p", false, false)))
    }

    @Test fun aSongAddedByHandHoldsTheAlbum() {
        assertEquals(Step.WAIT, step(Now("x", "", queued = true, suggested = false)))
    }

    @Test fun theOldListIsNotReadAsLeavingTheNewAlbum() {
        val old = Now("x", "spotify:playlist:p", false, false)
        assertEquals(Step.WAIT, step(old, landed = false))
        assertEquals(Step.LEFT, step(old, landed = false, waitedOut = true))
    }

    @Test fun theNextAlbumStartsAtTheVeryEndOfTheLastSong() {
        fun at(pos: Long, last: Boolean = true, playing: Boolean = true, queued: Boolean = false, repeats: Boolean = false, stops: Boolean = false) =
            AlbumRunRules.atEnd(last, pos, 200_000, 600, playing, queued, repeats, stops)
        assertFalse(at(199_000))
        assertTrue(at(199_500))
        assertFalse(at(199_500, last = false))
        assertFalse(at(199_500, playing = false))
        assertFalse(at(199_500, queued = true))
        assertFalse(at(199_500, repeats = true))
        assertFalse(at(199_500, stops = true))
        assertFalse(AlbumRunRules.atEnd(true, 10, 0, 600, true, false, false, false))
    }

    @Test fun everyAlbumComesOnceAndTheLastOneNotAgainAtOnce() {
        repeat(40) { seed ->
            val dealt = AlbumRunRules.deal(listOf("a", "b", "c", "a"), notFirst = "b", random = Random(seed))
            assertEquals(setOf("a", "b", "c"), dealt.toSet())
            assertEquals(3, dealt.size)
            assertNotEquals("b", dealt.first())
        }
        assertEquals(listOf("a"), AlbumRunRules.deal(listOf("a"), notFirst = "a"))
    }

    @Test fun aLateAnswerDoesNotUndoWhatTheListenerDidSince() {
        fun overtaken(acted: Boolean = true, moved: Boolean = false, wasWanted: Boolean = true, wanted: Boolean = true) =
            AlbumRunRules.overtaken(acted, moved, wasWanted, wanted)
        assertTrue(overtaken(moved = true))
        assertTrue(overtaken(wanted = false))
        // A seek, or a play while nothing played.
        assertFalse(overtaken())
        assertFalse(overtaken(wasWanted = false))
        // The player went on to the next song by itself.
        assertFalse(overtaken(acted = false, moved = true, wanted = false))
    }

    @Test fun onlyTheLastMomentsAreTheEndOfASong() {
        assertFalse(AlbumRunRules.ending(0, 200_000, 600))
        assertFalse(AlbumRunRules.ending(199_000, 200_000, 600))
        assertTrue(AlbumRunRules.ending(199_400, 200_000, 600))
        assertFalse(AlbumRunRules.ending(10, 0, 600))
    }
}
