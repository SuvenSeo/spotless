package com.music.spotui.audio.capture

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * The haptic envelope of Show mode: one short buzz per beat, with the amplitude following the
 * sound's level. It only buzzes while the tempo is [Tempo.trusted] — a buzz on a tempo the
 * analyser does not believe would be a rhythm the music is not playing.
 *
 * Beats are laid out from the moment the tempo arrives (period from the BPM) rather than from the
 * captured window's phase, which is measured at the analyser's own moment; the screen shows the
 * phase itself. Buzzes are coalesced: a late frame buzzes once, never a burst.
 */
class BeatHaptics(context: Context) {
    private val appContext = context.applicationContext
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    private var nextBeatAt = 0L
    private var appliedBpm = 0.0

    /** Feeds a frame; [offsetMs] shifts the beat grid (0 when unknown). */
    fun onFrame(tempo: Tempo?, level: Float, nowMillis: Long = SystemClock.elapsedRealtime()) {
        val vibrator = vibrator ?: return
        if (tempo == null || !tempo.trusted || tempo.bpm !in 40.0..220.0) {
            nextBeatAt = 0
            appliedBpm = 0.0
            return
        }
        val periodMs = 60_000.0 / tempo.bpm
        if (appliedBpm != tempo.bpm || nextBeatAt == 0L) {
            appliedBpm = tempo.bpm
            nextBeatAt = nowMillis + periodMs.toLong()
            return
        }
        if (nowMillis < nextBeatAt) return
        // One buzz for however many beats were missed, then back in step.
        while (nextBeatAt <= nowMillis) nextBeatAt += periodMs.toLong().coerceAtLeast(1)
        buzz(vibrator, level)
    }

    private fun buzz(vibrator: Vibrator, level: Float) {
        // Show mode remains separately opt-in. App Off and Android Off take precedence.
        if (com.music.spotui.data.preferences.HapticModePref.mode == com.music.spotui.data.preferences.HapticMode.OFF ||
            !com.music.spotui.di.Haptics.systemOn(appContext)
        ) return
        val amplitude = (90 + 150 * level.coerceIn(0f, 1f)).toInt().coerceIn(1, 255)
        runCatching {
            if (vibrator.hasAmplitudeControl()) vibrator.vibrate(VibrationEffect.createOneShot(BUZZ_MS, amplitude))
            else vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        }
    }

    fun stop() {
        nextBeatAt = 0
        appliedBpm = 0.0
        runCatching { vibrator?.cancel() }
    }

    companion object {
        const val BUZZ_MS = 18L
    }
}
