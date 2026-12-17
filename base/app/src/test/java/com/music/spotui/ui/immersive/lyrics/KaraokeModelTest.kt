package com.music.spotui.ui.immersive.lyrics

import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.LyricWord
import com.music.spotui.data.entity.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeModelTest {
    private fun synced(vararg lines: LyricLine) = Lyrics(lines.toList(), synced = true)

    @Test
    fun wordSyncedLinesKeepTheirWords() {
        val line = LyricLine(
            1_000, "Hello world",
            listOf(LyricWord(1_000, 1_400, "Hello"), LyricWord(1_500, 1_900, "world")),
        )
        val out = karaokeLines(synced(line, LyricLine(3_000, "Next")))
        assertEquals(2, out.size)
        assertFalse(out[0].interpolated)
        assertEquals(listOf("Hello", "world"), out[0].words.map { it.text })
        assertEquals(1_000L, out[0].words[0].startMs)
        assertEquals(1_900L, out[0].words[1].endMs)
    }

    @Test
    fun lineTimedLyricsAreInterpolated() {
        val out = karaokeLines(synced(LyricLine(2_000, "one two three"), LyricLine(5_000, "four")))
        assertTrue(out[0].interpolated)
        assertEquals(3, out[0].words.size)
        assertEquals(2_000L, out[0].words.first().startMs)
        assertEquals(5_000L, out[0].words.last().endMs)
        assertEquals("one two three", out[0].text)
    }

    @Test
    fun interpolationGivesLongerWordsMoreTime() {
        val words = interpolateWords("I wonder", 0, 2_000)
        val short = words[0].endMs - words[0].startMs
        val long = words[1].endMs - words[1].startMs
        assertTrue("a long word takes longer than a short one: $short vs $long", long > short * 2)
    }

    @Test
    fun interpolatedWordsAreInOrderAndNeverEmpty() {
        val words = interpolateWords("a bb ccc dddd", 10_000, 14_000)
        assertEquals(4, words.size)
        for (i in 1 until words.size) {
            assertTrue(words[i].startMs >= words[i - 1].endMs)
            assertTrue(words[i].endMs > words[i].startMs)
        }
        assertEquals(14_000L, words.last().endMs)
    }

    @Test
    fun sungCharactersRunFromNothingToTheWholeLine() {
        val line = karaokeLines(synced(LyricLine(1_000, "abc def"), LyricLine(3_000, "x")))[0]
        assertEquals(0f, line.sungCharsAt(1_000), 0.01f)
        assertEquals(line.text.length.toFloat(), line.sungCharsAt(3_000), 0.01f)
        assertTrue(line.sungCharsAt(2_000) > 0f)
        assertTrue(line.sungCharsAt(2_000) < line.text.length)
    }

    @Test
    fun progressReachesOneAtTheEndOfTheLine() {
        val line = karaokeLines(synced(LyricLine(0, "a line of words"), LyricLine(2_000, "next")))[0]
        assertEquals(0f, line.progressAt(0), 0.01f)
        assertEquals(1f, line.progressAt(2_000), 0.01f)
        assertTrue(line.progressAt(1_000) in 0.4f..0.6f)
    }

    @Test
    fun progressBarReusesHighlightSampleWithoutWalkingWordsAgain() {
        val source = karaokeLines(synced(LyricLine(0, "a repeated repeated line"), LyricLine(4_000, "next"))).first()
        var reads = 0
        val tracked = object : AbstractList<KaraokeWord>() {
            override val size: Int get() = source.words.size
            override fun get(index: Int): KaraokeWord { reads++; return source.words[index] }
        }
        val line = source.copy(words = tracked)
        for (ms in -10L..4_100L step 7) {
            val sung = line.sungCharsAt(ms)
            val beforeBar = reads
            assertEquals(source.progressAt(ms).toBits(), line.progressForSungChars(sung).toBits())
            assertEquals(beforeBar, reads)
        }
        assertTrue(reads > 0)
    }

    @Test
    fun activeWordFollowsThePlayhead() {
        val line = karaokeLines(synced(LyricLine(0, "one two three"), LyricLine(3_000, "next")))[0]
        assertEquals(-1, line.activeWordAt(-1))
        assertEquals(0, line.activeWordAt(line.words[0].startMs))
        assertEquals(1, line.activeWordAt(line.words[1].startMs))
        assertEquals(2, line.activeWordAt(3_000))
    }

    @Test
    fun unsyncedLyricsHaveNoStage() {
        val plain = Lyrics(listOf(LyricLine(0, "just words")), synced = false)
        assertTrue(karaokeLines(plain).isEmpty())
    }

    @Test
    fun duetVoiceIsCarriedThrough() {
        val out = karaokeLines(
            synced(
                LyricLine(0, "hers", voice = 1),
                LyricLine(1_000, "his", voice = 2),
                LyricLine(2_000, "ours", voice = 0),
            ),
        )
        assertEquals(listOf(1, 2, 0), out.map { it.voice })
    }

    @Test
    fun theLastLineGetsAnEstimatedEnd() {
        val out = karaokeLines(synced(LyricLine(10_000, "the end")))
        assertTrue(out.last().endMs > 10_000L)
        assertTrue(out.last().words.all { it.endMs > it.startMs })
    }

    @Test
    fun indexFollowsTheClock() {
        val lines = karaokeLines(synced(LyricLine(1_000, "one"), LyricLine(2_000, "two"), LyricLine(3_000, "three")))
        assertEquals(-1, karaokeIndexAt(lines, 500))
        assertEquals(0, karaokeIndexAt(lines, 1_500))
        assertEquals(2, karaokeIndexAt(lines, 9_000))
    }

    @Test
    fun blankLinesAreNotSung() {
        val out = karaokeLines(synced(LyricLine(0, "one"), LyricLine(1_000, "  "), LyricLine(2_000, "two")))
        assertEquals(listOf("one", "two"), out.map { it.text })
    }
}
