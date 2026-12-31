/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.shell

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.music.spotui.ui.look.rememberReduceMotion
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where the light on the glass comes from: a unit vector in screen coordinates (y down) pointing from
 * a surface towards the light. Read it while drawing, so a tilt redraws the glass without recomposing.
 */
internal object GlassLight {
    /** Up and a little to the left, where a phone held in the hand is usually lit from. */
    val DEFAULT = Offset(-0.5f, -0.866f)

    var toLight by mutableStateOf(DEFAULT)
}

/** How far the light may swing to either side of straight up, in degrees: it never comes from below. */
internal const val LIGHT_ARC = 75f

/** How far the screen leans back from upright in a normal reading pose, in degrees. */
internal const val READING_LEAN = 45f

/** Degrees the light travels for each degree the phone rolls to a side. */
private const val ROLL_GAIN = 1f

/** The same for tilting it forward or back, which only drifts the light: overhead when upright, to its side when flat. */
private const val LEAN_GAIN = 0.35f

/** Below this pull (m/s²) the phone is falling or the sensor has nothing to say yet. */
private const val MIN_PULL = 2f

private const val DEGREES = (180.0 / PI).toFloat()

/** Degrees clockwise from straight up of a direction in screen coordinates. */
internal fun lightAngle(toLight: Offset): Float = atan2(toLight.x, -toLight.y) * DEGREES

/** The unit vector for [lightAngle]. */
internal fun lightAt(angle: Float): Offset = Offset(sin(angle / DEGREES), -cos(angle / DEGREES))

/**
 * Where the light sits for a gravity reading in the phone's own axes (x right, y up, z out of the
 * screen), as degrees clockwise from straight up. The light stays put in the room: tip the left edge
 * down and it slides right across the glass. Null when the reading says nothing about the pose.
 */
internal fun lightAngleFor(x: Float, y: Float, z: Float, rotation: Int): Float? {
    val pull = sqrt(x * x + y * y + z * z)
    // Written this way round so that a reading that is not a number is dropped too.
    if (!(pull >= MIN_PULL)) return null
    // Across the screen as it is drawn now. Its own up axis is not needed: the lean comes from z.
    val across = when (rotation) {
        Surface.ROTATION_90 -> -y
        Surface.ROTATION_180 -> -x
        Surface.ROTATION_270 -> y
        else -> x
    }
    val roll = asin((across / pull).coerceIn(-1f, 1f)) * DEGREES
    val lean = asin((z / pull).coerceIn(-1f, 1f)) * DEGREES
    val angle = lightAngle(GlassLight.DEFAULT) + ROLL_GAIN * roll - LEAN_GAIN * (lean - READING_LEAN)
    return angle.coerceIn(-LIGHT_ARC, LIGHT_ARC)
}

/**
 * Turns a stream of angles into the few worth drawing: it glides towards each one, and answers only
 * when the light has moved [STEP] degrees since the last answer, at most once per [MIN_GAP_NS].
 */
internal class LightGlide(start: Float) {
    private var angle = start
    private var shown = start
    private var last = 0L

    /** True when a reading at [now] (nanoseconds) is due; the ones in between are skipped. */
    fun due(now: Long): Boolean = last == 0L || now - last >= MIN_GAP_NS

    /** The angle to draw from now on, or null while the one on screen will do. */
    fun next(target: Float, now: Long): Float? {
        if (!due(now)) return null
        // After a gap in the readings the light still glides instead of jumping there.
        val dt = if (last == 0L) MIN_GAP_NS else (now - last).coerceAtMost(MAX_GAP_NS)
        last = now
        angle += (target - angle) * (1f - exp(-dt.toFloat() / GLIDE_NS))
        if (abs(angle - shown) < STEP) return null
        shown = angle
        return angle
    }

    companion object {
        /** Degrees. Smaller moves cannot be seen, and a phone lying still never adds up to one. */
        const val STEP = 1f

        /** Just under a 30th of a second, so a sensor running at 30 a second is not cut to 15. */
        const val MIN_GAP_NS = 32_000_000L
        const val MAX_GAP_NS = 100_000_000L

        /** The light covers two thirds of the way to its new place in this time. */
        const val GLIDE_NS = 200_000_000f
    }
}

private const val SAMPLE_US = 33_333

/**
 * Follows the phone's tilt while the shell is on screen and the app is resumed. The light rests at
 * [GlassLight.DEFAULT], with no sensor running, when animations are removed, when the phone needs the
 * glass lowered (battery saver, heat, low RAM) and when the glass is solid.
 */
@Composable
internal fun ObserveGlassLight() {
    val follow = !rememberReduceMotion() && GlassDevice.ceiling == GlassTier.GLASS && !GlassDevice.solid
    if (!follow) return
    val view = LocalView.current
    // Left first, so it is undone last: once the sensor is off, the light goes back to its place.
    DisposableEffect(Unit) { onDispose { GlassLight.toLight = GlassLight.DEFAULT } }
    LifecycleResumeEffect(view) {
        val sensors = view.context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            private val glide = LightGlide(lightAngle(GlassLight.toLight))

            override fun onSensorChanged(event: SensorEvent) {
                if (!glide.due(event.timestamp)) return
                // Read each time: turning the phone from one landscape to the other changes no configuration.
                val rotation = view.display?.rotation ?: Surface.ROTATION_0
                val (x, y, z) = event.values
                val target = lightAngleFor(x, y, z, rotation) ?: return
                glide.next(target, event.timestamp)?.let { GlassLight.toLight = lightAt(it) }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensor != null) runCatching { sensors?.registerListener(listener, sensor, SAMPLE_US) }
        onPauseOrDispose { runCatching { sensors?.unregisterListener(listener) } }
    }
}
