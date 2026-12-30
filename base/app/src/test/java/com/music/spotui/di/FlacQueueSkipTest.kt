/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlacQueueSkipTest {
    private data class Song(val name: String)
    private val a = Song("a")
    private val b = Song("b")
    private val c = Song("c")
    private val d = Song("d")
    private val queue = FlacQueueSkip<Song>()
    private fun automatic(song: Song) = queue.transition(song, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, true)
    private fun seek(song: Song) = queue.transition(song, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK, true)
    private fun miss(song: Song, next: Song?) = queue.claim(song, next, LocalRepeat.OFF, true)

    @Test fun noSkipByDefaultOrOnAManualPickOrRepeat() {
        queue.transition(a, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, false)
        assertFalse(miss(a, b))
        queue.transition(a, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED, true)
        assertFalse(miss(a, b))
        seek(a)
        assertFalse(miss(a, b))
        queue.transition(a, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT, true)
        assertFalse(miss(a, b))
    }

    @Test fun autoAdvanceSkipsTwoThenStopsEvenIfEverySongFails() {
        automatic(a)
        assertTrue(miss(a, b))
        assertFalse(miss(a, b)) // The same callback cannot move twice.
        seek(b)
        assertTrue(miss(b, c))
        seek(c)
        assertFalse(miss(c, d))
        queue.reset() // Ten seconds of steady playback breaks the streak.
        assertFalse(miss(c, d)) // A mid-song failure is not a failed start.
        automatic(d)
        assertTrue(miss(d, a))
    }

    @Test fun explicitNextCanAdvanceButAnEqualLookingDifferentOccurrenceCannot() {
        queue.expectNext(a)
        seek(a.copy())
        assertFalse(miss(a, b))
        queue.expectNext(a)
        seek(a)
        assertFalse(miss(a.copy(), b))
        assertTrue(miss(a, a.copy()))
    }

    @Test fun userPauseResumeSeekOrReplacementInvalidatesThePendingAdvance() {
        automatic(a)
        assertFalse(queue.claim(a, b, LocalRepeat.OFF, false))
        queue.reset()
        assertFalse(miss(a, b))
        queue.expectNext(b)
        queue.reset()
        seek(b)
        assertFalse(miss(b, c))
    }

    @Test fun endOfQueueRepeatSongAndRepeatOnceNeverAdvance() {
        automatic(a)
        assertFalse(miss(a, null))
        assertFalse(miss(a, a))
        assertFalse(queue.claim(a, b, LocalRepeat.ONE, true))
        assertFalse(queue.claim(a, b, LocalRepeat.ONCE, true))
    }

    @Test fun nextCanResumeOnlyTheExactOccurrencePausedByAnError() {
        assertFalse(queue.resumeOnNext(a))
        queue.stoppedOn(a)
        assertTrue(queue.resumeOnNext(a))
        assertFalse(queue.resumeOnNext(a.copy()))
        queue.reset()
        assertFalse(queue.resumeOnNext(a))
        queue.stoppedOn(a)
        seek(b)
        assertFalse(queue.resumeOnNext(a))
    }
}
