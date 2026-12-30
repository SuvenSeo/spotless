/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsListeningFocusTest {
    @Test fun timelineIncludesDuplicatesAndPreservesUnsortedProviderOrder() {
        for (times in listOf(longArrayOf(), longArrayOf(100, 200, 200, 400), longArrayOf(500, 100, 200, 20))) {
            val timeline = LyricTimeline(times)
            // Forward, back and into a repeated onset must agree with the previous scan.
            for (now in listOf(0L, 99L, 100L, 199L, 200L, 400L, 580L, 200L, 99L)) {
                assertEquals(times.indexOfLast { it <= now }, timeline.indexAt(now))
            }
        }
    }

    @Test fun lineOnlyCadenceHonorsTravelAndAudibleOnsetsAndBoundsSeekDelay() {
        val t = LyricTimeline(longArrayOf(1000, 1100, 4000))
        assertEquals(60L, t.nextSampleMs(-1, 0, 350))
        assertEquals(10L, t.nextSampleMs(-1, 640, 350))
        assertEquals(10L, t.nextSampleMs(-1, 740, 350))
        assertEquals(10L, t.nextSampleMs(-1, 990, 350))
        assertEquals(10L, t.nextSampleMs(0, 1090, 0))
        assertEquals(60L, t.nextSampleMs(2, 4000, 0))
        assertEquals(0L, LyricTimeline(longArrayOf(300, 100)).nextSampleMs(-1, 0, 350))
    }

    @Test fun reducedMotionDoesNotSnapToTheNextLineEarly() {
        assertEquals(3, LyricsListeningFocus.scrollTarget(3, 4, reduceMotion = true))
        assertEquals(4, LyricsListeningFocus.scrollTarget(3, 4, reduceMotion = false))
        assertEquals(-1, LyricsListeningFocus.scrollTarget(-1, 0, reduceMotion = true))
    }

    @Test fun appliesOnlyForOptedInTimedLyricsAndNotWhileReadingOrSelecting() {
        assertTrue(LyricsListeningFocus.applies(edition = true, synced = true, browsing = false))
        assertFalse(LyricsListeningFocus.applies(edition = false, synced = true, browsing = false))
        assertFalse(LyricsListeningFocus.applies(edition = true, synced = false, browsing = false))
        assertFalse(LyricsListeningFocus.applies(edition = true, synced = true, browsing = true))
    }

    @Test fun audibleLineIsCrispWithReadableUpcomingLinesAndUndimmedSelection() {
        val active = 5
        val alpha = (-4..4).associateWith { LyricsListeningFocus.rowAlpha(active, active + it, selected = false) }
        assertEquals(1f, alpha.getValue(0), 0f)
        assertTrue(alpha.getValue(1) < alpha.getValue(0))
        assertTrue(alpha.getValue(1) > alpha.getValue(2))
        assertTrue(alpha.getValue(2) > alpha.getValue(-1))
        assertTrue(alpha.values.all { it >= 0.75f })
        assertEquals(1f, LyricsListeningFocus.rowAlpha(active, active + 4, selected = true), 0f)
        assertEquals(1f, LyricsListeningFocus.rowAlpha(-1, 0, selected = false), 0f)
    }

    @Test fun cueDoesNotReplaceSelectionOrAppearOnBreaks() {
        assertTrue(LyricsListeningFocus.showCue(isActive = true, isGap = false, selected = false))
        assertFalse(LyricsListeningFocus.showCue(isActive = false, isGap = false, selected = false))
        assertFalse(LyricsListeningFocus.showCue(isActive = true, isGap = true, selected = false))
        assertFalse(LyricsListeningFocus.showCue(isActive = true, isGap = false, selected = true))
    }
}
