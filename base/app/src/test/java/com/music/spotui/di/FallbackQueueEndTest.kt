/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import app.myspoti.api.ItemKind
import app.myspoti.api.NowPlaying
import app.myspoti.api.PlayerRestrictions
import app.myspoti.api.PlayerState
import app.myspoti.api.Repeat
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackQueueEndTest {
    private val song = NowPlaying(ItemKind.TRACK, "spotify:track:A", "row-A", "A", emptyList(), null, null, 124_000L)
    private val terminal = PlayerState(
        item = song, contextUri = null, isPaused = true, isBuffering = false,
        positionMs = song.durationMs, timestampMs = 3L, speed = 1.0, shuffle = false,
        repeat = Repeat.OFF, restrictions = PlayerRestrictions(),
    )
    private fun completed(sample: PlayerState, clockMs: Long = song.durationMs) =
        FallbackQueueEnd.completed(sample, song.uri, song.durationMs, clockMs)

    @Test fun onlyAnExplicitlyCompletedFallbackWithNoEngineSuccessorCanAdvance() {
        assertTrue(completed(terminal))
        assertTrue(completed(terminal.copy(item = null, previous = song)))
        assertFalse(completed(terminal.copy(item = null, previous = null)))
        assertFalse(completed(terminal.copy(item = null, previous = song.copy(uri = "spotify:track:B"))))
        assertFalse(completed(terminal.copy(next = song.copy(uri = "spotify:track:B"))))
        assertFalse(completed(terminal.copy(item = song.copy(uri = "spotify:track:B"))))
        assertFalse(completed(terminal.copy(item = song.copy(durationMs = song.durationMs + 1L))))
        assertFalse(completed(terminal.copy(item = song.copy(kind = ItemKind.EPISODE))))
        assertFalse(completed(terminal.copy(item = song.copy(kind = ItemKind.AD))))
    }

    @Test fun theSameRecordingWithAnotherQueueUidDoesNotCompleteThisOccurrence() {
        val other = song.copy(uid = "other copy")
        assertTrue(FallbackQueueEnd.completed(terminal, song.uri, song.durationMs, song.durationMs, song))
        assertFalse(FallbackQueueEnd.completed(terminal.copy(item = other), song.uri, song.durationMs, song.durationMs, song))
        assertFalse(FallbackQueueEnd.completed(terminal.copy(item = null, previous = other), song.uri, song.durationMs, song.durationMs, song))
        assertFalse(FallbackQueueEnd.completed(terminal.copy(item = song.copy(uid = null)), song.uri, song.durationMs, song.durationMs, song))
    }

    @Test fun pauseRepeatBufferAndPredictedEndAloneAreNeverCompletion() {
        assertFalse(completed(terminal.copy(positionMs = song.durationMs - 1)))
        assertFalse(completed(terminal.copy(positionMs = 0L)))
        assertFalse(completed(terminal.copy(isPaused = false)))
        assertFalse(completed(terminal.copy(isBuffering = true)))
        assertFalse(completed(terminal.copy(repeat = Repeat.TRACK)))
        assertFalse(completed(terminal, 10_000L))
        assertFalse(FallbackQueueEnd.completed(terminal, song.uri, 0L, 0L))
    }
}
