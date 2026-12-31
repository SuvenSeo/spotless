package com.music.spotui.queue

import com.music.spotui.queue.StopRules.Goal
import com.music.spotui.queue.StopRules.Now
import com.music.spotui.queue.StopRules.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class StopRulesTest {
    private val a = AlbumKey("a", "Album A")
    private val b = AlbumKey("b", "Album B")
    private val goal = Goal(album = a, contextUri = "spotify:album:a")
    private fun now(album: AlbumKey, ctx: String = "spotify:album:a", queued: Boolean = false, suggested: Boolean = false) =
        Now("uri", album, ctx, queued, suggested)

    @Test fun countsTheSongPlayingAsTheFirst() {
        var g = Goal(songs = 3)
        assertEquals(Verdict.WAIT, StopRules.songs(g))
        g = StopRules.moved(g)
        assertEquals(Verdict.WAIT, StopRules.songs(g))
        g = StopRules.moved(g)
        assertEquals(Verdict.LAST, StopRules.songs(g))
        assertEquals(Verdict.STOP, StopRules.songs(StopRules.moved(g)))
    }

    @Test fun stopsAtTheAlbumsLastSong() {
        assertEquals(Verdict.WAIT, StopRules.album(goal, now(a), a, queuedLeft = false))
        assertEquals(Verdict.LAST, StopRules.album(goal, now(a), b, queuedLeft = false))
    }

    @Test fun waitsWhenTheQueueDoesNotSayWhatIsNext() {
        assertEquals(Verdict.WAIT, StopRules.album(goal, now(a), null, queuedLeft = false))
        assertEquals(Verdict.WAIT, StopRules.album(goal, now(a), AlbumKey("", ""), queuedLeft = false))
    }

    @Test fun songsAddedByHandAreNotTheEndOfTheAlbum() {
        assertEquals(Verdict.WAIT, StopRules.album(goal, now(a), b, queuedLeft = true))
        assertEquals(Verdict.WAIT, StopRules.album(goal, now(b, queued = true), a, queuedLeft = false))
    }

    @Test fun anAlbumLeftBehindStopsButAnotherPickDoesNot() {
        assertEquals(Verdict.STOP, StopRules.album(goal, now(b, ctx = "", suggested = true), b, false))
        assertEquals(Verdict.STOP, StopRules.album(goal.copy(contextUri = "spotify:playlist:p"), now(b, ctx = "spotify:playlist:p"), b, false))
        assertEquals(Verdict.DROP, StopRules.album(goal, now(b, ctx = "spotify:album:b"), b, false))
    }

    @Test fun albumsAreTheSameByIdThenByName() {
        assertEquals(true, a.same(AlbumKey("a", "Other spelling")))
        assertEquals(false, a.same(AlbumKey("z", "Album A")))
        assertEquals(true, a.same(AlbumKey("", "album a ")))
        assertEquals(false, AlbumKey("", "").same(AlbumKey("", "")))
    }
}
