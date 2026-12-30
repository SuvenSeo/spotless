package com.music.spotui.audio.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeScorerTest {
    private val words = listOf(1_000L, 2_000L, 3_000L)

    private fun line(start: Long = 1_000L, end: Long = 4_000L) =
        ScoreLine(start, end, words.map { start + (it - 1_000L) }, interpolated = false)

    private fun scorer(vararg lines: ScoreLine) = KaraokeScorer(lines.toList())

    /** Feeds a pitch from [from] to [to] every frame; null is a silent frame. */
    private fun KaraokeScorer.sing(from: Long, to: Long, hz: Double?, clarity: Double = 0.95) {
        var t = from
        while (t <= to) {
            add(t, hz, clarity)
            t += 40
        }
    }

    @Test
    fun aSteadyTakeInTuneScoresFullMarks() {
        val scorer = scorer(line())
        scorer.sing(1_000, 4_000, 220.0)
        val score = scorer.scoreLine(0, nowMs = 5_000)!!
        assertEquals(100, score.pitch)
        assertEquals(100, score.rhythm)
        assertEquals(100, score.total)
        assertEquals(LineGrade.GOOD, score.grade)
        assertTrue(score.complete)
        assertEquals("A", scorer.key()?.noteName)
    }

    @Test
    fun singingNothingIsMissed() {
        val scorer = scorer(line())
        scorer.sing(1_000, 4_000, null, clarity = 0.0)
        val score = scorer.scoreLine(0, nowMs = 5_000)!!
        assertEquals(0, score.pitch)
        assertEquals(0, score.rhythm)
        assertEquals(LineGrade.MISSED, score.grade)
    }

    @Test
    fun comingInLateCostsRhythmMoreThanPitch() {
        val scorer = scorer(line())
        // Four hundred milliseconds late: the first word entry is gone, the other two are hit.
        scorer.sing(1_400, 4_000, 220.0)
        val score = scorer.scoreLine(0, nowMs = 5_000)!!
        assertEquals(67, score.rhythm)
        assertTrue("rhythm ${score.rhythm} should trail pitch ${score.pitch}", score.rhythm < score.pitch)
    }

    @Test
    fun notesOutsideTheTakesKeyLosePitch() {
        // A C major scale three times over sets the key, then a D-sharp: sung and held, but a
        // semitone off every note of that key.
        val melody = listOf(261.63, 293.66, 329.63, 349.23, 392.0, 440.0, 493.88)
        val starts = ArrayList<Long>()
        var t = 1_000L
        repeat(3) { melody.forEach { starts += t; t += 400 } }
        val tune = ScoreLine(1_000, t, starts.toList(), interpolated = false)
        // A breath between the tune and the odd note, so the note is scored on its own.
        val badStart = t + 400
        val odd = ScoreLine(badStart, badStart + 400, listOf(badStart), interpolated = false)
        val scorer = scorer(tune, odd)
        var p = 1_000L
        while (p < badStart) {
            scorer.add(p, melody[((p - 1_000) / 400 % 7).toInt()], 0.95)
            p += 40
        }
        while (p <= badStart + 400) {
            scorer.add(p, 311.13, 0.95)
            p += 40
        }
        val inKey = scorer.scoreLine(0, nowMs = badStart + 1_000)!!
        val outOfKey = scorer.scoreLine(1, nowMs = badStart + 1_000)!!
        assertTrue("the in-key line should be near full marks: ${inKey.pitch}", inKey.pitch >= 90)
        assertTrue("the out-of-key line scored ${outOfKey.pitch}, in-key ${inKey.pitch}", outOfKey.pitch <= 78)
    }

    @Test
    fun wobblingAcrossALineIsLessSteadyThanAHeldNote() {
        val held = scorer(line())
        held.sing(1_000, 4_000, 220.0)
        val wobbly = scorer(line())
        var t = 1_000L
        var turn = 1.0
        while (t <= 4_000) {
            wobbly.add(t, 220.0 * turn, 0.95)
            turn = if (turn == 1.0) 1.08 else 1.0
            t += 40
        }
        val steadyScore = held.scoreLine(0, nowMs = 5_000)!!
        val wobblyScore = wobbly.scoreLine(0, nowMs = 5_000)!!
        assertTrue("wobbling ${wobblyScore.pitch} vs held ${steadyScore.pitch}", wobblyScore.pitch < steadyScore.pitch)
    }

    @Test
    fun aRunningScoreArrivesOnlyAfterALineCloses() {
        val lineA = line(1_000, 4_000)
        val lineB = ScoreLine(5_000, 8_000, listOf(5_000, 6_000, 7_000), interpolated = false)
        val scorer = scorer(lineA, lineB)
        scorer.sing(1_000, 4_000, 220.0)
        assertEquals(1, scorer.scores(nowMs = 4_500).size)
        assertEquals(0, scorer.scores(nowMs = 3_900).size)
        scorer.sing(5_000, 8_000, null, clarity = 0.0)
        val song = scorer.song(nowMs = 9_000)
        assertEquals(2, song.lines)
        assertEquals(1, song.good)
        assertEquals(1, song.missed)
        assertEquals(50, song.total)
    }

    @Test
    fun aRunningLineIsJudgedLiveButNotFinished() {
        val scorer = scorer(line())
        scorer.sing(1_000, 1_400, 220.0)
        val live = scorer.scoreLine(0, nowMs = 1_500)
        assertNotNull(live)
        assertTrue(live!!.complete.not())
        assertEquals(0, scorer.scores(nowMs = 1_500).size)
    }

    @Test
    fun theKeyComesFromWhatWasSung() {
        val scorer = scorer(ScoreLine(1_000, 20_000, listOf(1_000, 5_000, 9_000), interpolated = false))
        // A C major arpeggio, three notes over two seconds each.
        var t = 1_000L
        val notes = listOf(261.63, 329.63, 392.0)
        var i = 0
        while (t < 19_000) {
            scorer.add(t, notes[(t / 2_000 % 3).toInt()], 0.9)
            t += 40
            i++
        }
        val key = scorer.key()
        assertNotNull(key)
        assertEquals("C", key!!.noteName)
        assertTrue("a C major arpeggio should read as major", !key.minor)
    }

    @Test
    fun tooLittleSingingHasNoKey() {
        val scorer = scorer(line())
        scorer.sing(1_000, 1_100, 220.0)
        assertNull(scorer.key())
    }

    @Test
    fun framesOutsideTheSongAreDropped() {
        val scorer = scorer(line())
        scorer.add(0, 220.0, 0.95)
        assertTrue(!scorer.heard())
        scorer.add(20_000, 220.0, 0.95)
        assertTrue(!scorer.heard())
        scorer.add(2_000, 220.0, 0.95)
        assertTrue(scorer.heard())
    }

    @Test
    fun anInterpolatedLineLeansLessOnRhythm() {
        val timed = scorer(line())
        timed.sing(1_400, 4_000, 220.0)
        val spread = scorer(line().copy(interpolated = true))
        spread.sing(1_400, 4_000, 220.0)
        assertTrue(
            "an interpolated line should not be marked down as hard for rhythm",
            spread.scoreLine(0, nowMs = 5_000)!!.total >= timed.scoreLine(0, nowMs = 5_000)!!.total,
        )
    }

    @Test
    fun singingOnlyBeforeOrAfterTheWordsIsNotANote() {
        for (start in listOf(500L, 3_600L)) {
            val scorer = scorer(line())
            for (at in 400L..4_000L step 40L) {
                scorer.add(at, if (at in start until start + 200L) 220.0 else null, 0.95)
            }
            val summary = scorer.summary(5_000L)
            assertEquals(0, summary.song.pitch)
            assertEquals(LineGrade.MISSED, summary.verdicts[0]?.grade)
            assertEquals(summary.verdicts[0], summary.active)
        }
    }

    @Test
    fun snapshotKeepsRepeatedBoundariesAndFramesAfterASeek() {
        val scorer = scorer(line(), line(5_000, 8_000))
        repeat(5) { scorer.add(400L, null, 0.0) }
        assertNotNull(scorer.summary(1_000L).active)
        scorer.sing(5_000, 8_000, 220.0)
        scorer.sing(1_000, 4_000, 220.0)
        val summary = scorer.summary(9_000)
        assertEquals(2, summary.song.good)
        assertEquals(scorer.scores(9_000), summary.verdicts.values.toList())
        scorer.reset()
        assertEquals(0, scorer.summary(9_000).song.lines)
        assertEquals(2, summary.song.lines)
    }

    @Test
    fun resetForgetsTheTake() {
        val scorer = scorer(line())
        scorer.sing(1_000, 4_000, 220.0)
        scorer.reset()
        assertTrue(!scorer.heard())
        assertEquals(LineGrade.MISSED, scorer.scoreLine(0, nowMs = 5_000)!!.grade)
        assertEquals(0, scorer.song(nowMs = 5_000).lines)
    }
}
