package com.music.spotui.di

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueContinuationTest {
    private data class Row(val title: String)

    @Test fun onlyTheExactLastOccurrenceCanContinue() {
        val owner = QueueContinuation<Row>()
        val seed = Row("A")
        val ticket = owner.start(seed)
        assertTrue(owner.accepts(ticket, seed, seed, allowed = true))
        assertFalse(owner.accepts(ticket, seed.copy(), seed.copy(), allowed = true))
        assertFalse(owner.accepts(ticket, seed, Row("manually queued"), allowed = true))
        assertFalse(owner.accepts(ticket, Row("previous"), seed, allowed = true))
        assertFalse(owner.accepts(ticket, seed, seed, allowed = false))
    }

    @Test fun pauseAndSameTrackReplayRetireTheOldAnswer() {
        val owner = QueueContinuation<Row>()
        val seed = Row("A")
        val stale = owner.start(seed)
        owner.cancel()
        assertFalse(owner.owns(seed))
        assertFalse(owner.accepts(stale, seed, seed, allowed = true))
        val fresh = owner.start(seed)
        assertFalse(owner.isCurrent(stale))
        assertTrue(owner.accepts(fresh, seed, seed, allowed = true))
    }
}
