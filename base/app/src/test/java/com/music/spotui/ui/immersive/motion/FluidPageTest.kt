/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FluidPageTest {
    @Test fun predictiveBackCanReverseWithoutLeavingAnyTransform() {
        val peek = FluidPage.travel(.55f)
        assertTrue(peek in .55f..0.75f)
        for (progress in listOf(0f, .23f, .55f, .37f, .09f, .55f, 0f)) {
            val away = FluidPage.travel(progress)
            if (progress == .55f) assertEquals(peek, away, 0f)
            if (progress == 0f) {
                assertEquals(1f, FluidPage.scale(away), 0f)
                assertEquals(0f, FluidPage.corner(away), 0f)
                assertEquals(1f, FluidPage.alpha(away, tab = false, switchingTabs = false), 0f)
            }
        }
        assertEquals(1f, FluidPage.travel(1f), 0f)
        assertEquals(.32f, FluidPage.REVEAL + (1f - FluidPage.scale(1f)) / 2f, .0001f)
        assertEquals(0f, FluidPage.alpha(1f, tab = false, switchingTabs = false), .0001f)
    }

    @Test fun noOpacityDipOrOvershootWhenPeekingAndCommitting() {
        var previous = 0f
        for (frame in 0..1000) {
            val away = FluidPage.travel(frame / 1000f)
            assertTrue(away in previous..1f)
            assertTrue(FluidPage.scale(away) in .853f..1f)
            assertTrue(FluidPage.corner(away) in 0f..26f)
            val foreground = FluidPage.alpha(away, tab = false, switchingTabs = false)
            val home = FluidPage.alpha(1f - away, tab = true, switchingTabs = false)
            assertTrue(home in .7f..1f)
            assertTrue(foreground + home * (1f - foreground) > .92f)
            previous = away
        }
        assertTrue(FluidPage.travel(.01f) > 1f - FluidPage.travel(.99f))
    }

    @Test fun siblingsHaveABriefHandoffRatherThanADetailReveal() {
        assertTrue(FluidPage.TAB_FADE_MS < FluidPage.DURATION_MS)
        assertTrue(FluidPage.TAB_TRAIL < FluidPage.TAB_SHIFT)
        assertEquals(0f, FluidPage.alpha(1f, tab = true, switchingTabs = true), .0001f)
        assertEquals(1f, FluidPage.alpha(0f, tab = true, switchingTabs = true), 0f)
    }
}
