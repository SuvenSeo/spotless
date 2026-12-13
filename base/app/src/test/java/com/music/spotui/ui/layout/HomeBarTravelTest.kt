/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.layout

import com.music.spotui.ui.immersive.screens.HomeBarTravel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeBarTravelTest {
    @Test fun measuredHeightWorksForCompactAndTallBars() {
        for (height in listOf(56, 107, 125, 170)) {
            val quarter = height / 4f
            assertEquals(.25f, HomeBarTravel.drag(0f, -quarter, 0f, 0f, height), .001f)
            assertEquals(1f, HomeBarTravel.drag(.25f, -height.toFloat(), 0f, 0f, height), .001f)
            assertEquals(.75f, HomeBarTravel.drag(1f, quarter, 0f, 0f, height), .001f)
            assertEquals(0f, HomeBarTravel.drag(.75f, height.toFloat(), 0f, 0f, height), .001f)
        }
    }

    @Test fun ignoresHorizontalShelvesAndCannotHideOnAnUnscrollableFeed() {
        assertEquals(.4f, HomeBarTravel.drag(.4f, -10f, 0f, -40f, 100), 0f)
        assertEquals(0f, HomeBarTravel.drag(0f, 0f, -120f, 0f, 100), 0f)
        assertEquals(0f, HomeBarTravel.drag(0f, -40f, 0f, 0f, 0), 0f)
    }

    @Test fun onlyConsumedTravelHidesButPullDownAtTheTopStillReveals() {
        assertEquals(.2f, HomeBarTravel.drag(0f, -20f, -100f, 0f, 100), .001f)
        assertEquals(.55f, HomeBarTravel.drag(1f, 15f, 30f, 0f, 100), .001f)
    }

    @Test fun decisiveReleaseFollowsVelocityAndSmallReleaseChoosesClosestEdge() {
        assertEquals(0f, HomeBarTravel.settle(.35f, 0f, 550f), 0f)
        assertEquals(1f, HomeBarTravel.settle(.65f, 0f, 550f), 0f)
        assertEquals(1f, HomeBarTravel.settle(.25f, -800f, 550f), 0f)
        assertEquals(0f, HomeBarTravel.settle(.8f, 800f, 550f), 0f)
        assertEquals(1f, HomeBarTravel.settle(1f, 0f, 550f), 0f)
        assertEquals(0f, HomeBarTravel.settle(0f, 0f, 550f), 0f)
    }

    @Test fun landingsAreContinuousAndNeverReverseEvenAtExtremeVelocity() {
        for (start in listOf(.01f, .25f, .6f, .99f)) {
            for (end in listOf(0f, 1f)) {
                for (speed in listOf(-25000f, -850f, 0f, 850f, 25000f)) {
                    val landing = HomeBarTravel.Landing(start, end, speed, 122)
                    val samples = (0..120).map { landing.at(it / 120f) }
                    assertEquals(start, samples.first(), .00001f)
                    assertEquals(end, samples.last(), .00001f)
                    assertTrue(samples.zipWithNext().all { (a, b) ->
                        if (end == 0f) b <= a + .00001f else b >= a - .00001f
                    })
                }
            }
        }
        assertTrue(HomeBarTravel.Landing(.1f, 0f, 0f, 100).millis <
            HomeBarTravel.Landing(1f, 0f, 0f, 100).millis)
        assertTrue(HomeBarTravel.Landing(.8f, 0f, 900f, 100).at(.1f) <
            HomeBarTravel.Landing(.8f, 0f, 0f, 100).at(.1f))
    }

    @Test fun opacityTucksTheBarAwayWithoutAnEndpointFlash() {
        val samples = (0..100).map { HomeBarTravel.opacity(it / 100f) }
        assertEquals(1f, samples.first(), .0001f)
        assertEquals(0f, samples.last(), .0001f)
        assertTrue(samples.zipWithNext().all { (a,b) -> b <= a })
    }
}
