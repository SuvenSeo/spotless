/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.di

import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import app.myspoti.automix.MixPlan
import com.music.spotui.data.preferences.EqualizerPref
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = app.myspoti.MyspotiApplication::class)
class LocalPlayerAutoMixDisableTest {
    private class Deck(var params: PlaybackParameters, var gain: Float = 0.5f) {
        var released = false
        val player = Proxy.newProxyInstance(ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)) { _, m, args ->
            when (m.name) {
                "getPlaybackParameters" -> params
                "setPlaybackParameters" -> { params = args[0] as PlaybackParameters; null }
                "getVolume" -> gain
                "setVolume" -> { gain = args[0] as Float; null }
                "release" -> { released = true; null }
                else -> when (m.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 0f
                    else -> null
                }
            }
        } as ExoPlayer
    }

    @Test fun disablingAnAudibleAutoMixRestoresPitchAndReleasesTheOldDeck() {
        val ctx = RuntimeEnvironment.getApplication()
        val prior = EqualizerPref.speed
        EqualizerPref.setSpeed(ctx, 1f)
        val incoming = Deck(PlaybackParameters(1f, 0.94f))
        val outgoing = Deck(PlaybackParameters.DEFAULT)
        val local = LocalPlayer::class.java
        fun field(name: String) = local.getDeclaredField(name).apply { isAccessible = true }
        val runType = local.declaredClasses.single { it.simpleName == "MixRun" }
        val plan = MixPlan(MixPlan.Style.BLEND, 1.0, 0.0, 3.0, 0.94, 4, 0.5, 0.2, 1.0, 3.0, "test")
        val run = runType.declaredConstructors.single { it.parameterCount == 7 }.apply { isAccessible = true }
            .newInstance(plan, 1, "test", incoming.player, null, 0L, false)
        runType.getDeclaredField("state").apply { isAccessible = true }.set(run, LocalPlayer.MixState.MIXING)
        field("mix").set(LocalPlayer, run)
        field("exo").set(LocalPlayer, incoming.player)
        field("outgoing").set(LocalPlayer, outgoing.player)
        try {
            LocalPlayer.autoMixChanged(false)
            assertNull(field("mix").get(LocalPlayer))
            assertNull(field("outgoing").get(LocalPlayer))
            assertTrue(outgoing.released)
            assertEquals(PlaybackParameters.DEFAULT, incoming.params)
            assertEquals(1f, incoming.gain, 0f)
        } finally {
            field("mix").set(LocalPlayer, null)
            field("outgoing").set(LocalPlayer, null)
            field("exo").set(LocalPlayer, null)
            EqualizerPref.setSpeed(ctx, prior)
        }
    }
}
