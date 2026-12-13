/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassPillDynamicsTest {
    @Test fun tabTravelKeepsItsTuningButDoesNotSimulateWhileBackgrounded() {
        for (hz in listOf(60, 90, 120, 144, 240)) {
            val spring = PillSpringStep()
            repeat(hz) {
                spring.advance(spring.position, spring.velocity, 2.0, 1.0 / hz, 280.0, 31.4)
                assertTrue(spring.position in 0.0..2.01)
            }
            assertEquals(2.0, spring.position, .0001)
            spring.advance(.23, -5.0, 1.0, 1800.0, 280.0, 31.4)
            assertEquals(1.0, spring.position, 0.0)
            assertEquals(0.0, spring.velocity, 0.0)
        }
    }

    @Test fun deformationIsBoundedAtHighRefreshAndResetsOnGestureEnd() {
        for (hz in listOf(60, 120, 240, 500)) {
            val model = PillSquashModel()
            model.start()
            repeat(hz * 2) { i ->
                val t = i.toDouble() / hz
                assertEquals(0.0, model.track(t * 80.0, t, 1.0 / hz), .00001)
            }
            var stretched = 0.0
            repeat(hz * 2) { i ->
                val t = i.toDouble() / hz
                stretched = model.track(160.0 + 80.0 * t + 500.0 * t * t, t + 2.0, 1.0 / hz)
                assertTrue(stretched in -.12.. .12)
            }
            assertEquals(.07, stretched, .0001)
            model.stop()
            assertEquals(0.0, model.track(-10.0, 5.0, 1.0), 0.0)
        }
    }
}
