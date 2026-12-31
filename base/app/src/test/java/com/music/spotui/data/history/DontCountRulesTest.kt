package com.music.spotui.data.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** "Don't count this": which plays stay out, and when the switch ends by itself. */
class DontCountRulesTest {
    private val zone = TimeZone.getTimeZone("Asia/Colombo")
    private fun at(d: Int, h: Int, min: Int = 0) =
        Calendar.getInstance(zone).apply { clear(); set(2026, 11, d, h, min) }.timeInMillis

    @Test fun aPlayThatMetTheSwitchStaysOut() {
        val spans = listOf(QuietSpan(1_000, 2_000), QuietSpan(5_000, 6_000))
        assertTrue(DontCountRules.covers(spans, 1_200, 1_400))
        assertTrue("it was playing when the switch came on", DontCountRules.covers(spans, 500, 1_100))
        assertTrue("it began before the switch ended", DontCountRules.covers(spans, 1_900, 2_500))
        assertTrue("it went on all through", DontCountRules.covers(spans, 4_000, 9_000))
        assertFalse(DontCountRules.covers(spans, 2_000, 5_000))
        assertFalse(DontCountRules.covers(emptyList(), 0, Long.MAX_VALUE))
    }

    @Test fun untilTomorrowEndsInTheMorning() {
        assertEquals(at(11, 6), DontCountRules.tomorrow(at(10, 21), zone))
        assertEquals("past midnight is still tonight", at(11, 6), DontCountRules.tomorrow(at(11, 1), zone))
        assertEquals(at(12, 6), DontCountRules.tomorrow(at(11, 5, 30), zone))
        assertEquals(at(12, 6), DontCountRules.tomorrow(at(11, 8), zone))
    }

    @Test fun aSlipOfTheFingerLeavesNothingBehind() {
        assertTrue(DontCountRules.close(emptyList(), 1_000, 1_000 + DontCountRules.SLIP_MS - 1).isEmpty())
        assertEquals(1, DontCountRules.close(emptyList(), 1_000, 1_000 + DontCountRules.SLIP_MS).size)
    }

    @Test fun theTimesItWasOnAreRemembered() {
        val spans = listOf(QuietSpan(1, 2_000_000), QuietSpan(3_000_000, 4_000_000))
        assertEquals(spans, DontCountRules.decode(DontCountRules.encode(spans)))
        assertEquals(emptyList<QuietSpan>(), DontCountRules.decode(""))
        assertEquals(listOf(QuietSpan(5, 6)), DontCountRules.decode("x,5-6,9-8,7"))
    }
}
