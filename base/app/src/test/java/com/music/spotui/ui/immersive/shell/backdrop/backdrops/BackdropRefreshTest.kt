package com.music.spotui.ui.immersive.shell.backdrop.backdrops

import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse

class BackdropRefreshTest {
    @Test fun staticWashNeverTicksOnTouchOrAfterArrival() {
        val r = BackdropRefresh()
        r.attach(100L, true)
        assertTrue(r.record(101L, false))
        r.touch(200L)
        assertFalse(r.active(201L))
        assertFalse(r.record(201L, false))
        assertFalse(r.poll(300L, false))
    }

    @Test fun realFramesWinOverPollsAndLateChildStillRefreshes() {
        val r = BackdropRefresh()
        r.attach(5_000L, false)
        for (t in 5_000L..5_800L step 8L) {
            assertTrue(r.record(t, false))
            assertFalse(r.poll(t + 4, false))
        }
        assertTrue(r.poll(6_000L, false))
        assertFalse(r.poll(9_000L, false))
        r.touch(9_100L)
        assertTrue(r.record(9_110L, false))
    }

    @Test fun longSheetDismissalInvalidatesOnceEvenAfterExpiry() {
        for (static in listOf(false, true)) {
            val r = BackdropRefresh()
            r.attach(0L, static)
            assertTrue(r.record(1L, false))
            assertFalse(r.record(2L, true))
            assertFalse(r.poll(300L, true))
            assertTrue(r.record(20_000L, false))
            assertFalse(r.record(20_001L, false))
        }
    }

    @Test fun aFrozenUptimeCannotSpinTheFrameClock() {
        val r = BackdropRefresh()
        r.attach(0L, false)
        repeat(32) {
            assertTrue(r.takePoll(0L))
            assertTrue(r.delayMillis(0L) > 0L)
        }
        assertFalse(r.takePoll(0L))
        r.touch(1L)
        assertTrue(r.takePoll(1L))
        assertFalse(r.takePoll(4_001L))
        r.attach(5_000L, true)
        assertFalse(r.takePoll(5_000L))
    }

    @Test fun arrivalPollingStaysBoundedEvenAtHighRefresh() {
        val r = BackdropRefresh()
        r.attach(0L, false)
        var t = 0L
        var samples = 0
        while (r.takePoll(t)) {
            t += r.delayMillis(t) + 7L
            if (r.poll(t, false)) samples++
        }
        assertTrue(samples in 12..28)
    }
}
