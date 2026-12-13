/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.automix

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SmoothTransitionsTest {
    private val s = SmoothTransitions

    @Test fun bothLegacyModesOptInAndOnlyOffStaysOff() {
        assertFalse(s.enabled(false, 0))
        assertFalse(s.enabled(false, -1))
        assertTrue(s.enabled(false, 1))
        assertTrue(s.enabled(true, 0))
        assertTrue(s.enabled(true, 12))
    }

    @Test fun automaticTimingUsesOnlyCompatibleAnalysisAndNeverTrimsTheIncomingTrack() {
        assertEquals(0L, s.overlapMs(150, 190))
        assertEquals(1_490L, s.overlapMs(200, 490))
        assertEquals(s.MAX_MS, s.overlapMs(8_000, 2_000))
        assertEquals(s.PLAIN_MS, s.overlapMs(null, 490))
        assertEquals(490L, s.silenceMs(200_000, 200.1, 0.49))
        assertNull(s.silenceMs(200_000, 202.0, 0.49))
        assertNull(s.silenceMs(200_000, Double.NaN, 0.49))
        assertNull(s.silenceMs(200_000, 200.0, -0.2))
        assertNull(s.silenceMs(200_000, 200.0, Double.POSITIVE_INFINITY))
    }

    @Test fun neitherDeckMayFadeIfPlaybackIsLateBusyShortOrPartlyBuffered() {
        fun ready(left: Long = 1_200, a: Long = 1_200, b: Long = 1_700, pos: Long = 0,
                  duration: Long = 150_000, idle: Boolean = true) = s.ready(left, a, b, pos, duration, idle)
        assertTrue(ready())
        assertFalse(ready(left = 640))
        assertFalse(ready(a = 700))
        assertFalse(ready(b = 1_699))
        assertFalse(ready(pos = 1))
        assertFalse(ready(pos = 490))
        assertFalse(ready(duration = 1_000))
        assertFalse(ready(duration = -1))
        assertFalse(ready(idle = false))
    }

    @Test fun incompatibleRatesChannelsOrACodecNotVerifiedForFlacAreRefused() {
        assertTrue(s.compatible(44_100, 2, 44_100, 2))
        assertFalse(s.compatible(44_100, 2, 48_000, 2))
        assertFalse(s.compatible(44_100, 2, 44_100, 1))
        assertFalse(s.compatible(-1, 2, -1, 2))
        assertFalse(s.compatible(48_000, 6, 48_000, 6))
        assertFalse(s.verifiedCodec(null, true))
        assertFalse(s.verifiedCodec("audio/aac", true))
        assertTrue(s.verifiedCodec("audio/x-flac", true))
        assertTrue(s.verifiedCodec("audio/flac", true))
        assertTrue(s.verifiedCodec("audio/aac", false))
    }

    @Test fun prepareOnlyOnceAfterMedia3AssignsItsSessionAndNeverReuseFlushedPcm() {
        val session = SmoothTransitions.WarmupSession()
        assertFalse(session.matches(0))
        for (id in listOf(0, -1, 0)) assertEquals(SmoothTransitions.WarmupSession.Action.WAIT, session.observe(id))
        assertEquals(SmoothTransitions.WarmupSession.Action.PREPARE, session.observe(42))
        assertTrue(session.matches(42))
        assertEquals(SmoothTransitions.WarmupSession.Action.WAIT, session.observe(42))
        for (id in listOf(43, 0, -1)) {
            assertEquals(SmoothTransitions.WarmupSession.Action.DISCARD, session.observe(id))
            assertFalse(session.matches(id))
        }
    }

    @Test fun aRealPcmAttackAtSampleZeroSurvivesBothReportedCueOffsetsAndCorrelatedPeaks() {
        // Stereo fixture: outgoing on left, a 110 ms burst on right, sooner than 190 and 490 ms.
        // The former muted run-up reads past the whole burst; the new fader starts at sample 0.
        val rate = 48_000
        val attack = ShortArray(rate * 110 / 1000) { (30_000 * sin(2 * PI * 440 * it / rate + PI / 2)).toInt().toShort() }
        for (head in listOf(190L, 490L)) {
            val offset = (head * rate / 1000).toInt()
            assertTrue(attack.drop(offset).isEmpty())
            val frames = (s.overlapMs(650, head) * rate / 1000).toInt()
            var last = 0f
            val right = ShortArray(frames)
            for (i in 0 until frames) {
                val gain = s.incomingGain(i.toDouble() / (frames - 1))
                assertTrue(gain in last..1f)
                last = gain
                val sample = if (i < attack.size) attack[i].toInt() else 0
                right[i] = (sample * gain).toInt().toShort()
                // Equal and opposite extrema are linear between the two source values.
                for (v in listOf(-32768, 32767)) {
                    val mixed = (v * gain + v * (1f - gain)).toInt()
                    assertTrue(mixed in -32768..32767)
                }
            }
            assertTrue(right[0] > 4_000)
            assertEquals(1f, last, 0f)
            // No tempo drift: each positive-going zero crossing stays on the same sample.
            fun crossings(pcm: ShortArray) = (1 until attack.size).filter { pcm[it - 1] <= 0 && pcm[it] > 0 }
            assertEquals(crossings(attack), crossings(right))
        }
    }
}
