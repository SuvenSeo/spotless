/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FloatTweenSpec
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FluidPlayerLandingTest {
    @Test fun fullBleedCoverFillsTheGrowingBarWithoutMissingEitherEndpoint() {
        org.junit.Assert.assertEquals(0f, fullBleedDockWidth(0f), 0f)
        org.junit.Assert.assertEquals(1f, fullBleedDockWidth(1f), 0f)
        var last = 0f
        repeat(1001) { i ->
            val input = i / 1000f
            val current = fullBleedDockWidth(input)
            org.junit.Assert.assertTrue(current >= input && current >= last && current <= 1f)
            last = current
        }
        org.junit.Assert.assertTrue(fullBleedDockWidth(0.25f) >= 0.40f)
    }

    @Test fun theBarHasOneArrivalTimeOnLowAndHighDensityPhones() {
        for (height in listOf(480f, 860f, 1980f, 3400f)) {
            assertEquals(420, FluidPlayerLanding(height, 0f, height, 0f).millis)
            assertEquals(345, FluidPlayerLanding(0f, height, height, 0f).millis)
            assertEquals(0, FluidPlayerLanding(0f, 0f, height, 0f).millis)
            assertEquals(0, FluidPlayerLanding(height, 0f, 0f, 0f).millis)
            assertEquals(0, FluidPlayerLanding(height, 0f, Float.NaN, 0f).millis)
            assertTrue(FluidPlayerLanding(0.04f * height, 0f, height, 0f).millis < 160)
        }
    }

    @Test fun tapFlingAndBackAreMonotonicAndLandWithoutASecondBounce() {
        for (height in listOf(480f, 860f, 1980f, 3400f)) {
            for (fraction in listOf(0.001f, 0.14f, 0.25f, 0.5f, 0.75f, 1f)) {
                for (closing in listOf(true, false)) {
                    val from = height * if (closing) 1f - fraction else fraction
                    val to = if (closing) height else 0f
                    for (speed in listOf(-40f, -2f, 0f, 1f, 3f, 60f, Float.NaN)) {
                        val curve = FluidPlayerLanding(from, to, height, speed * height)
                        assertEquals(0f, curve.at(-1f), 0f)
                        assertEquals(1f, curve.at(1.1f), 0f)
                        var prev = 0f
                        for (step in 1..1000) {
                            val p = curve.at(step / 1000f)
                            assertTrue("step=$step p=$p prev=$prev", p in prev..1f)
                            prev = p
                        }
                        assertEquals(1f, prev, 0f)
                        assertTrue(1f - curve.at(.99f) < .00001f)
                    }
                }
            }
        }
    }

    @Test fun composeTweenReversesFromTheLastDisplayedPositionAtDifferentCadences() {
        val height = 1980f
        for (hz in listOf(60L, 90L, 120L)) {
            val frame = 1_000_000_000L / hz
            val open = FluidPlayerLanding(height, 0f, height, 0f)
            val up = FloatTweenSpec(open.millis, 0, Easing(open::at))
            for (cut in listOf(1L, 2L, 3L)) {
                val elapsed = up.getDurationNanos(height, 0f, 0f) * cut / 4 / frame * frame
                val start = up.getValueFromNanos(elapsed, height, 0f, 0f)
                val close = FluidPlayerLanding(start, height, height, 0f)
                val down = FloatTweenSpec(close.millis, 0, Easing(close::at))
                val duration = down.getDurationNanos(start, height, 0f)
                assertEquals(start, down.getValueFromNanos(0, start, height, 0f), 0f)
                var previous = start
                for (nanos in frame..(duration + frame) step frame) {
                    val y = down.getValueFromNanos(nanos, start, height, 0f)
                    assertTrue(y in previous..height)
                    previous = y
                }
                assertEquals(height, previous, 0f)
            }
        }
    }

    @Test fun theReleaseCarriesVelocityTowardsTheTargetNotAwayFromIt() {
        for (sign in listOf(-1f, 1f)) {
            val start = 1000f
            val end = start + 900f * sign
            val speed = 1600f * sign
            val take = FluidPlayerLanding(start, end, 2000f, speed)
            val reversed = FluidPlayerLanding(start, end, 2000f, -speed)
            fun initialVelocity(curve: FluidPlayerLanding): Float =
                (end - start) * curve.at(.0001f) * 1000f / (.0001f * curve.millis)
            assertEquals(speed, initialVelocity(take), 3f)
            assertTrue(abs(initialVelocity(reversed)) < 3f)
        }
    }

    @Test fun aReversalStartsAtTheDisplayedFrameAndKeepsTheSleeveInsideTheSheet() {
        for (bar in listOf(Rect(14f, 700f, 376f, 756f), Rect(84f, 780f, 370f, 836f))) {
            val mini = Rect(bar.left + 12f, bar.top + 8f, bar.left + 52f, bar.top + 48f)
            val page = Rect(0f, 0f, 390f, 860f)
            val cover = Rect(0f, 0f, 390f, 422f)
            val opening = FluidPlayerLanding(bar.top, 0f, bar.top, 0f)
            for (cut in listOf(.25f, .50f, .75f)) {
                val before = opening.at(cut)
                val back = FluidPlayerLanding((1f - before) * bar.top, bar.top, bar.top, 0f)
                val start = dockedBounds(mini, cover, before)
                for (frame in 0..240) {
                    val t = before * (1f - back.at(frame / 240f))
                    val sleeve = dockedBounds(mini, cover, t)
                    val sheet = dockedBounds(bar, page, t)
                    if (frame == 0) assertEquals(start, sleeve)
                    if (frame == 240) assertEquals(mini, sleeve)
                    assertTrue(sleeve.left >= sheet.left && sleeve.right <= sheet.right)
                    assertTrue(sleeve.top >= sheet.top && sleeve.bottom <= sheet.bottom)
                    val crop = dockSleeveCrop(cover.size, sleeve.size)
                    assertTrue(crop.scale > 0f)
                    assertEquals(sleeve.width, crop.bounds.width * crop.scale, 0.001f)
                    assertEquals(sleeve.height, crop.bounds.height * crop.scale, 0.001f)
                }
            }
        }
    }
}
