package com.music.spotui.di

import com.music.spotui.di.StreamErrors.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamErrorsTest {
    @Test fun firstPlaybackLocksTheRecordingNotTheNextOccurrence() {
        val errors = StreamErrors()
        assertFalse(errors.started)
        errors.markStarted()
        errors.invalidate() // Pause / seek.
        errors.played() // Steady playback.
        assertTrue(errors.started)
        errors.newItem()
        assertFalse(errors.started)
        errors.markStarted()
        errors.reset() // Explicit source switch or new session.
        assertFalse(errors.started)
    }

    @Test fun validationPauseDoesNotCancelItsOwnRetryOrConsumeTheNextPause() {
        val errors = StreamErrors()
        val generation = errors.generation
        errors.holdForValidation()
        assertTrue(errors.consumeValidationPause(playerRequest = true))
        assertTrue(errors.accepts(generation))
        assertFalse(errors.consumeValidationPause(playerRequest = true))
        errors.invalidate()
        assertFalse(errors.accepts(generation))
    }

    @Test fun aUserPauseOrLostFocusAlwaysRetiresAnInternalHold() {
        val errors = StreamErrors()
        errors.holdForValidation()
        val gen = errors.generation
        errors.invalidate()
        assertFalse(errors.consumeValidationPause(playerRequest = true))
        assertFalse(errors.accepts(gen))
        errors.holdForValidation()
        assertFalse(errors.consumeValidationPause(playerRequest = false))
        assertFalse(errors.consumeValidationPause(playerRequest = true))
    }

    @Test fun `a failing song is asked again once`() {
        val e = StreamErrors()
        assertEquals(Step.RETRY, e.failed("a", true))
        assertEquals(Step.SKIP, e.failed("a", true))
    }

    @Test fun `each song gets its own retry`() {
        val e = StreamErrors()
        e.failed("a", true); e.failed("a", true)
        assertEquals(Step.RETRY, e.failed("b", true))
    }

    @Test fun `no more than two songs in a row are skipped`() {
        val e = StreamErrors()
        listOf("a", "b", "c").forEach { e.failed(it, true) }
        assertEquals(Step.SKIP, e.failed("a", true))
        assertEquals(Step.SKIP, e.failed("b", true))
        assertEquals(Step.STOP, e.failed("c", true))
    }

    @Test fun `a song that played resets the count`() {
        val e = StreamErrors()
        e.failed("a", true); e.failed("a", true); e.failed("b", true); e.failed("b", true)
        e.played()
        e.failed("c", true)
        assertEquals(Step.SKIP, e.failed("c", true))
    }

    @Test fun `even sustained playback never regrants the current item retry`() {
        val e = StreamErrors()
        assertFalse(e.alreadyRetried("a"))
        e.played()
        assertTrue(e.alreadyRetried("a"))
    }

    @Test fun `pause or seek invalidates the in flight retry without regranting it`() {
        val e = StreamErrors()
        assertFalse(e.alreadyRetried("a"))
        val token = e.generation
        assertTrue(e.accepts(token))
        e.invalidate()
        assertFalse(e.accepts(token))
        assertTrue(e.alreadyRetried("a"))
    }

    @Test fun `the next occurrence can retry the same song without resetting the skip cap`() {
        val e = StreamErrors(maxSkips = 1)
        assertEquals(Step.RETRY, e.failed("a", true))
        assertEquals(Step.SKIP, e.failed("a", true))
        val token = e.generation
        e.newItem()
        assertFalse(e.accepts(token))
        assertEquals(Step.RETRY, e.failed("a", true))
        assertEquals(Step.STOP, e.failed("a", true))
    }

    @Test fun `an explicit source reset regrants the retry and skip limits`() {
        val e = StreamErrors(maxSkips = 1)
        e.failed("a", true); e.failed("a", true)
        val token = e.generation
        e.reset()
        assertFalse(e.accepts(token))
        assertEquals(Step.RETRY, e.failed("a", true))
        assertEquals(Step.SKIP, e.failed("a", true))
    }

    @Test fun `the last song of the queue stops`() {
        val e = StreamErrors()
        e.failed("a", false)
        assertEquals(Step.STOP, e.failed("a", false))
    }
}
