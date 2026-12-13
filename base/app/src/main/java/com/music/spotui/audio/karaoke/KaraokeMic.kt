package com.music.spotui.audio.karaoke

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * The microphone, open only for as long as a karaoke take is being scored: 16 kHz mono PCM, read
 * forty milliseconds at a time, each frame handed to [onFrame] as its pitch (or as no pitch, when
 * the frame was the room) and the song's position at the moment it was heard.
 *
 * Nothing is written anywhere. There is no buffer kept beyond the one frame being read, no file,
 * no stream, no network — a frame is scored and dropped. [VOICE_RECOGNITION] is the source so the
 * platform's own noise suppression and automatic gain are out of the path: they flatten exactly
 * the pitch and the dynamics this is measuring.
 *
 * [stop] is the hard stop: it ends the loop, unblocks the reader and releases the recorder. Every
 * path that closes the mic — a pause, the app going away, the stage being left — comes through
 * here, and a take is never resumed behind the singer's back.
 */
class KaraokeMic(private val context: Context) {
    private val started = AtomicBoolean()
    private val released = AtomicBoolean()

    @Volatile private var record: AudioRecord? = null
    @Volatile private var reader: Thread? = null

    /** Smoothed RMS of the frames heard, 0..1, for the indicator's pulse. */
    @Volatile
    var lastLevel: Float = 0f
        private set

    /** Why the recorder could not start, when it could not; cleared by [start]. */
    @Volatile
    var failure: String? = null
        private set

    val listening: Boolean get() = started.get()

    /**
     * Opens the recorder and starts reading, unless it is already open. [position] is read on the
     * audio thread once per frame so each pitch is stamped with the song's own clock; [onFrame]
     * is called there too, so it must be quick (a scoring call, not a layout).
     */
    fun start(position: () -> Long, onFrame: (positionMs: Long, hz: Double?, clarity: Double) -> Unit): Boolean {
        if (started.get()) return true
        failure = null
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            failure = "RECORD_AUDIO permission missing"
            return false
        }
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(PitchDetector.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minBuffer = AudioRecord.getMinBufferSize(
            PitchDetector.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val built = try {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBuffer, PitchDetector.FRAME_SAMPLES * 4) * 2)
                .build()
        } catch (e: Throwable) {
            failure = "the microphone could not be opened: ${e.message}"
            return false
        }
        if (built.state != AudioRecord.STATE_INITIALIZED) {
            built.release()
            failure = "the microphone is not available"
            return false
        }
        record = built
        try {
            built.startRecording()
        } catch (e: Throwable) {
            built.release()
            record = null
            failure = "the microphone could not start: ${e.message}"
            return false
        }
        if (built.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            built.release()
            record = null
            failure = "the microphone stayed idle after start"
            return false
        }
        released.set(false)
        started.set(true)
        reader = Thread({ readLoop(position, onFrame) }, "myspoti-karaoke-mic").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
        return true
    }

    /** Closes the microphone and waits for the reader to let go of the recorder. */
    fun stop() {
        val wasOpen = started.getAndSet(false)
        lastLevel = 0f
        if (!wasOpen) {
            releaseOnce()
            return
        }
        runCatching { record?.stop() }
        reader?.let { runCatching { it.join(500) } }
        reader = null
        releaseOnce()
    }

    private fun readLoop(position: () -> Long, onFrame: (positionMs: Long, hz: Double?, clarity: Double) -> Unit) {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        val shorts = ShortArray(PitchDetector.FRAME_SAMPLES)
        val floats = FloatArray(PitchDetector.FRAME_SAMPLES)
        try {
            while (started.get()) {
                val recorder = record ?: break
                val read = recorder.read(shorts, 0, shorts.size, AudioRecord.READ_BLOCKING)
                if (!started.get()) break
                if (read <= 0) {
                    if (read < 0) {
                        if (started.get()) failure = "the microphone stopped (error $read)"
                        break
                    }
                    continue
                }
                if (read < shorts.size) continue
                var squares = 0.0
                for (i in 0 until read) {
                    val value = shorts[i] / 32768f
                    floats[i] = value
                    squares += value * value
                }
                val rms = sqrt(squares / read).toFloat()
                lastLevel = (lastLevel * 0.6f + rms * 0.4f).coerceIn(0f, 1f)
                val frame = PitchDetector.detect(floats)
                onFrame(position(), frame?.hz, frame?.clarity ?: 0.0)
            }
        } catch (_: Throwable) {
            // A read cut off by stop() is the normal way out. Other failures need a retry chip.
            if (started.get()) failure = "the microphone stopped"
        } finally {
            started.set(false)
            lastLevel = 0f
            releaseOnce()
        }
    }

    private fun releaseOnce() {
        if (!released.compareAndSet(false, true)) return
        record?.let { runCatching { it.release() } }
        record = null
    }
}
