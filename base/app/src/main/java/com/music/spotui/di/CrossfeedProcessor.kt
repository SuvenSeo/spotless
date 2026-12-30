package com.music.spotui.di

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The crossfeed the local player's headphones stage follows: a strength 0..1, or null when it is
 * off (see EqualizerPref). Read on the audio thread.
 */
object Crossfeed {
    /** Below this the blend is inaudible: the stage copies its input again. */
    const val MIN_STRENGTH = 0.1f
    const val MAX_STRENGTH = 1f
    /** A middle setting: about -12 dB of the opposite channel in the bass, per ear. */
    const val DEFAULT_STRENGTH = 0.6f

    @Volatile var current: Float? = null
}

/**
 * The maths of a Bauer-style crossfeed, apart from the stream it runs on so it can be tested
 * against known values (see [CrossfeedProcessor]).
 *
 * On speakers each ear hears both channels: the far one arrives later (the interaural time
 * difference, ~250 µs) and dulled by the head's shadow (a low pass around 700 Hz). Headphones
 * give each ear its own channel only, which is why hard-panned sounds sit inside the head. The
 * crossfeed feeds a dulled, slightly delayed copy of the opposite channel into each ear — the
 * classic Bauer circuit — which pulls the image out to the ears and tames the extremes.
 *
 * The blend is normalised so a centre sound keeps its level: the direct and the cross paths sum to
 * one at the bass, where they are in phase, and no output can pass the input's peak, so nothing
 * clips without a limiter.
 */
object CrossfeedMath {
    /** The interaural time difference a pair of speakers at ±30° gives an average head, in seconds. */
    const val ITD_SECONDS = 0.00027f
    /** The corner of the head's shadow, in Hz. */
    const val CUTOFF_HZ = 700f
    /** Butterworth: no ripple, -3 dB at [CUTOFF_HZ]. */
    const val Q = 0.70710678f
    /** The strongest blend: -6 dB of the opposite channel, Bauer's own figure. */
    const val MAX_CROSS = 0.5f

    /** A biquad as its normalised coefficients: y = b0 x + b1 x₁ + b2 x₂ − a1 y₁ − a2 y₂. */
    data class Biquad(val b0: Float, val b1: Float, val b2: Float, val a1: Float, val a2: Float)

    /** The head's shadow: a two-pole low pass (RBJ cookbook) at [hz], [q] deep at the corner. */
    fun lowPass(rate: Int, hz: Float = CUTOFF_HZ, q: Float = Q): Biquad {
        val w0 = 2.0 * PI * hz / rate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha
        return Biquad(
            b0 = ((1.0 - cosW) / 2.0 / a0).toFloat(),
            b1 = ((1.0 - cosW) / a0).toFloat(),
            b2 = ((1.0 - cosW) / 2.0 / a0).toFloat(),
            a1 = (-2.0 * cosW / a0).toFloat(),
            a2 = ((1.0 - alpha) / a0).toFloat(),
        )
    }

    /** How many samples the cross path is held back: the interaural delay at [rate], at least one. */
    fun delaySamples(rate: Int, itd: Float = ITD_SECONDS): Int = max(1, (rate * itd).roundToInt())

    /** What the opposite channel is multiplied by at [strength]: 0 at 0, [MAX_CROSS] at 1. */
    fun crossGain(strength: Float): Float = strength.coerceIn(0f, 1f) * MAX_CROSS

    /** What both channels are multiplied by so a centre sound keeps its level at the bass. */
    fun directGain(cross: Float): Float = 1f / (1f + cross.coerceIn(0f, MAX_CROSS))

    /**
     * |H| of [b] at [hz]: the filter's response on the unit circle, z = e^{-jω}, for tests and for
     * anyone checking what the stage does to a tone.
     */
    fun magnitude(b: Biquad, hz: Float, rate: Int): Double {
        val w = 2.0 * PI * hz / rate
        val c1 = cos(-w); val s1 = sin(-w)
        val c2 = cos(-2 * w); val s2 = sin(-2 * w)
        val numRe = b.b0 + b.b1 * c1 + b.b2 * c2
        val numIm = b.b1 * s1 + b.b2 * s2
        val denRe = 1.0 + b.a1 * c1 + b.a2 * c2
        val denIm = b.a1 * s1 + b.a2 * s2
        val den = denRe * denRe + denIm * denIm
        return if (den <= 0.0) 1.0 else sqrt((numRe * numRe + numIm * numIm) / den)
    }
}

/**
 * Crossfeed for headphones on the local player (extensions' streams, downloads, the phone's
 * files), after the equalizer and ahead of the spatial stage in ExoPlayer's chain, so the spatial
 * limiter still guards the very last peak. See [CrossfeedMath] for the model. Each player has its
 * own (the fading-out copy of a crossfade too), all following [source].
 *
 * Off (or at strength 0), and once a change back to 0 has glided there, it copies its input as it
 * came, bit for bit. A change of strength glides over a few milliseconds rather than stepping.
 * Stereo 16-bit and float PCM only: mono and multichannel pass untouched (the processor is then
 * inactive). The blend is normalised so it cannot push a peak past full scale (see
 * [CrossfeedMath.directGain]), which is why there is no limiter here.
 */
@UnstableApi
class CrossfeedProcessor(private val source: () -> Float? = { Crossfeed.current }) : BaseAudioProcessor() {
    private var float = false
    private var taps = 0
    /** The current blend, gliding toward [target]; 0 is the exact copy. */
    private var cross = 0f
    private var glideRate = GLIDE_RATE
    private var biquad = CrossfeedMath.lowPass(44_100)
    private val lpL = FloatArray(2)
    private val lpR = FloatArray(2)
    private var delayedL = FloatArray(0)
    private var delayedR = FloatArray(0)
    private var write = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if ((enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) || inputAudioFormat.channelCount != 2 || inputAudioFormat.sampleRate <= 0)
            return AudioProcessor.AudioFormat.NOT_SET
        float = enc == C.ENCODING_PCM_FLOAT
        val rate = inputAudioFormat.sampleRate
        glideRate = (1f - kotlin.math.exp(-GLIDE_FRAMES / (0.018f * rate))).coerceIn(0.01f, 0.5f)
        biquad = CrossfeedMath.lowPass(rate)
        taps = CrossfeedMath.delaySamples(rate)
        // One slot more than the delay, so the write never lands on the slot being read.
        delayedL = FloatArray(taps + 1)
        delayedR = FloatArray(taps + 1)
        return inputAudioFormat
    }

    override fun onFlush() {
        // A new stream (or a seek) starts at the strength, not gliding to it, with empty history.
        cross = target()
        clear()
    }

    override fun onReset() {
        cross = 0f
        clear()
    }

    private fun clear() {
        lpL[0] = 0f; lpL[1] = 0f; lpR[0] = 0f; lpR[1] = 0f
        delayedL.fill(0f); delayedR.fill(0f)
        write = 0
    }

    private fun target(): Float =
        source()?.let { CrossfeedMath.crossGain(it) } ?: 0f

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val target = target()
        if (target <= 0f && cross < SETTLED) {
            // The exact copy: nothing heard is changed, nothing computed.
            cross = 0f
            clear()
            val out = replaceOutputBuffer(inputBuffer.remaining())
            out.put(inputBuffer)
            out.flip()
            return
        }
        val frameBytes = if (float) 8 else 4
        val frames = inputBuffer.remaining() / frameBytes
        if (frames == 0) return
        val out = replaceOutputBuffer(frames * frameBytes)
        inputBuffer.order(ByteOrder.nativeOrder())
        var left = frames
        while (left > 0) {
            val block = min(left, GLIDE_FRAMES)
            cross += (target - cross) * glideRate
            if (abs(target - cross) < SETTLED) cross = target
            val direct = CrossfeedMath.directGain(cross)
            repeat(block) {
                val rawL = if (float) inputBuffer.float else inputBuffer.short * (1f / 32768f)
                val rawR = if (float) inputBuffer.float else inputBuffer.short * (1f / 32768f)
                val l = if (rawL.isFinite()) rawL else 0f
                val r = if (rawR.isFinite()) rawR else 0f
                // Head's shadow on each channel, then the interaural delay.
                delayedL[write] = filter(lpL, l)
                delayedR[write] = filter(lpR, r)
                val read = if (write >= taps) write - taps else write - taps + delayedL.size
                val outL = direct * (l + cross * delayedR[read])
                val outR = direct * (r + cross * delayedL[read])
                write = if (write + 1 == delayedL.size) 0 else write + 1
                if (float) {
                    out.putFloat(outL); out.putFloat(outR)
                } else {
                    out.putShort((outL * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
                    out.putShort((outR * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
                }
            }
            left -= block
        }
        out.flip()
    }

    /** One two-pole section (transposed direct form II) over [x], its state in [s]. */
    private fun filter(s: FloatArray, x: Float): Float {
        val y = biquad.b0 * x + s[0]
        if (!y.isFinite()) {
            s[0] = 0f; s[1] = 0f
            return 0f
        }
        s[0] = biquad.b1 * x - biquad.a1 * y + s[1]
        s[1] = biquad.b2 * x - biquad.a2 * y
        if (!s[0].isFinite() || abs(s[0]) < 1e-12f) s[0] = 0f
        if (!s[1].isFinite() || abs(s[1]) < 1e-12f) s[1] = 0f
        return y
    }

    private companion object {
        /** Frames between two steps of a glide (about 1.5 ms at 44.1 kHz). */
        const val GLIDE_FRAMES = 64
        /** The part of what is left of a change made at each step (about 18 ms to get most of the way). */
        const val GLIDE_RATE = 0.08f
        const val SETTLED = 0.001f
    }
}
