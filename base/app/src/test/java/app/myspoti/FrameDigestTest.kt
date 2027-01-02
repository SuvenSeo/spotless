/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameDigestTest {
    @Test fun oneEarlyHitchSurvivesBeforeOneMinuteAndClearsOnStop() {
        val d = FrameDigest()
        d.add(FrameSurface.HOME, FrameMaterial.LENS, 120, 30_000_001, true, 21_000_000)
        val first = d.report().single()
        assertEquals("frames HOME", first.first)
        assertTrue(first.second.contains("frames=1 jank=1 displayHz=120"))
        assertTrue(first.second.contains("ui95/99ms=31/31"))
        assertTrue(first.second.contains("missed=1/1 overrun95/99ms=21/21"))
        assertEquals(first, d.report(clear = true).single())
        assertTrue(d.report().isEmpty())
    }

    @Test fun reportsDoNotTreatUnknownTimingAsSuccess() {
        val d = FrameDigest()
        d.add(FrameSurface.OTHER, FrameMaterial.FROST, 0, 700_000_000, true, FrameDigest.UNKNOWN)
        val text = d.report().single().second
        assertTrue(text.contains("deadline=n/a"))
        assertTrue(text.contains("250+/250+ worstUiMs=700"))
    }

    @Test fun quantilesUseAllSamplesAndDescribeSwitches() {
        val d = FrameDigest()
        repeat(100) { i ->
            val normal = i < 95
            d.add(FrameSurface.SEARCH, if (normal) FrameMaterial.FROST else FrameMaterial.SOLID,
                if (normal) 60 else 120, if (normal) 7_000_000 else 30_000_000,
                !normal, if (normal) -4_000_000 else 8_000_000)
        }
        val text = d.report().single().second
        assertTrue(text.contains("displayHz=60..120 material=FROST/SOLID"))
        assertTrue(text.contains("ui95/99ms=7/30"))
        assertTrue(text.contains("missed=5/100 overrun95/99ms=0/8"))
    }

    @Test fun gpuTimeAndMovingArtworkAreReportedBesideTheFrames() {
        val d = FrameDigest()
        d.add(FrameSurface.PLAYER, FrameMaterial.LENS, 120, 3_000_000, false, 2_000_000)
        d.addRender(FrameSurface.PLAYER, 8_500_000, true)
        d.addRender(FrameSurface.PLAYER, 0, false)
        val text = d.report().single().second
        assertTrue(text, text.contains("gpu50/95/99ms=9/9/9 movingArtFrames=1"))
        assertTrue(d.report(clear = true).isNotEmpty())
        d.add(FrameSurface.PLAYER, FrameMaterial.LENS, 120, 3_000_000, false, 2_000_000)
        assertTrue(!d.report().single().second.contains("gpu"))
    }

    @Test fun routeDoesNotCarryIdentity() {
        assertEquals(FrameSurface.COLLECTION, FrameSurface.from("playlist/private-id?name=private", false, false))
        assertEquals(FrameSurface.OTHER, FrameSurface.from("unknown/private-id", false, false))
        assertEquals(FrameSurface.PLAYER, FrameSurface.from("album", true, false))
        assertEquals(FrameSurface.INTRO, FrameSurface.from("home", false, true))
    }

    @Test fun inPlacePanelsAndOverlayPhasesDoNotFallIntoTheirUnderlyingRoute() {
        fun visible(phase: FrameSurface?, panel: FrameSurface? = null) =
            FrameSurface.from("playlist/private-id", false, false, phase, panel)
        assertEquals(FrameSurface.PLAYER_OPEN, visible(FrameSurface.PLAYER_OPEN, FrameSurface.LYRICS))
        assertEquals(FrameSurface.LYRICS, visible(FrameSurface.PLAYER, FrameSurface.LYRICS))
        assertEquals(FrameSurface.QUEUE, visible(FrameSurface.PLAYER, FrameSurface.QUEUE))
        assertEquals(FrameSurface.PLAYER_BACK, visible(FrameSurface.PLAYER_BACK, FrameSurface.LYRICS))
        assertEquals(FrameSurface.PLAYER_CLOSE, visible(FrameSurface.PLAYER_CLOSE, FrameSurface.QUEUE))
        assertEquals(FrameSurface.COLLECTION, visible(null, FrameSurface.QUEUE))
    }

    @Test fun stalePaneDisposalDoesNotEraseTheNewOwnersLabel() {
        var visible: FrameSurface? = null
        val reporter = com.music.spotui.ui.navigation.FrameOwner { visible = it }
        val lyrics = Any()
        val queue = Any()
        reporter.update(lyrics, FrameSurface.LYRICS)
        reporter.update(queue, FrameSurface.QUEUE)
        reporter.update(lyrics, null)
        assertEquals(FrameSurface.QUEUE, visible)
        reporter.update(queue, null)
        assertEquals(null, visible)
    }

    @Test fun saverClearsBothCompetingHintsWhenReversed() {
        assertEquals(RefreshHint(4, 0f), refreshHint(4, 0f))
        assertEquals(RefreshHint(0, 60f), refreshHint(4, 60f))
        assertEquals(RefreshHint(9, 0f), refreshHint(9, 0f))
        assertEquals(RefreshHint(0, 0f), refreshHint(null, 0f))
    }
}
