/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.view.Surface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassLightTest {
    private val g = 9.81f
    private val rest = lightAngle(GlassLight.DEFAULT)
    private val frame = 33_333_333L

    /** Gravity for a phone in portrait: leaned back [lean] degrees, its left edge tipped down by [roll]. */
    private fun pose(roll: Float = 0f, lean: Float = READING_LEAN): FloatArray {
        val r = Math.toRadians(roll.toDouble())
        val l = Math.toRadians(lean.toDouble())
        return floatArrayOf(
            (g * sin(r)).toFloat(), (g * cos(r) * cos(l)).toFloat(), (g * cos(r) * sin(l)).toFloat(),
        )
    }

    private fun angle(v: FloatArray, rotation: Int = Surface.ROTATION_0) = lightAngleFor(v[0], v[1], v[2], rotation)!!

    @Test fun theReadingPoseGivesTheDefaultLight() {
        val light = lightAt(angle(pose()))
        assertEquals(GlassLight.DEFAULT.x, light.x, 0.01f)
        assertEquals(GlassLight.DEFAULT.y, light.y, 0.01f)
    }

    @Test fun theLightSlidesTowardsTheRaisedEdge() {
        assertTrue(angle(pose(roll = 20f)) > rest + 10f)
        assertTrue(angle(pose(roll = -20f)) < rest - 10f)
    }

    @Test fun uprightLiftsTheLightAndFlatLowersIt() {
        val upright = angle(pose(lean = 0f))
        val flat = angle(pose(lean = 90f))
        assertTrue(abs(upright) < abs(rest))
        assertTrue(abs(flat) > abs(rest))
    }

    @Test fun theLightNeverComesFromBelow() {
        val reach = listOf(-g, -5f, 0f, 5f, g)
        for (x in reach) for (y in reach) for (z in reach) for (rotation in 0..3) {
            val at = lightAngleFor(x, y, z, rotation) ?: continue
            assertTrue(abs(at) <= LIGHT_ARC)
            val light = lightAt(at)
            assertTrue(light.y < 0f)
            assertEquals(1f, light.getDistance(), 0.001f)
        }
    }

    @Test fun everyRotationOfTheScreenReadsTheSamePose() {
        val (x, y, z) = pose(roll = 15f)
        val portrait = angle(floatArrayOf(x, y, z))
        // The same pose in the phone's own axes, for each way the screen can be turned.
        assertEquals(portrait, angle(floatArrayOf(y, -x, z), Surface.ROTATION_90), 0.01f)
        assertEquals(portrait, angle(floatArrayOf(-x, -y, z), Surface.ROTATION_180), 0.01f)
        assertEquals(portrait, angle(floatArrayOf(-y, x, z), Surface.ROTATION_270), 0.01f)
    }

    @Test fun aFallingPhoneOrABrokenReadingSaysNothing() {
        assertNull(lightAngleFor(0f, 0f, 0f, Surface.ROTATION_0))
        assertNull(lightAngleFor(0.1f, 0.5f, 0.3f, Surface.ROTATION_0))
        assertNull(lightAngleFor(Float.NaN, 0f, g, Surface.ROTATION_0))
    }

    @Test fun angleAndVectorAgree() {
        for (a in -75..75 step 15) assertEquals(a.toFloat(), lightAngle(lightAt(a.toFloat())), 0.01f)
    }

    @Test fun theLightGlidesToItsNewPlaceWithoutOvershooting() {
        val glide = LightGlide(0f)
        var before = 0f
        var now = 1L
        repeat(60) {
            glide.next(40f, now)?.let {
                assertTrue("a step of ${it - before}", it > before && it - before < 10f)
                before = it
            }
            now += frame
        }
        assertEquals(40f, before, 2 * LightGlide.STEP)
    }

    @Test fun aPhoneHeldStillDrawsNothing() {
        val glide = LightGlide(rest)
        repeat(300) { i ->
            val tremble = if (i % 2 == 0) 0.8f else -0.8f
            assertNull(glide.next(rest + tremble, 1L + i * frame))
        }
    }

    @Test fun readingsThatComeTooFastAreSkipped() {
        val glide = LightGlide(0f)
        assertNotNull(glide.next(60f, 1L))
        assertNull(glide.next(60f, 1L + 5_000_000L))
        assertNull(glide.next(60f, 1L + 20_000_000L))
        assertNotNull(glide.next(60f, 1L + frame))
    }

    @Test fun aGapInTheReadingsIsNotAJump() {
        val glide = LightGlide(0f)
        glide.next(0f, 1L)
        val after = glide.next(60f, 1L + 5_000_000_000L)
        assertNotNull(after)
        assertTrue(after!! < 30f)
    }
}
