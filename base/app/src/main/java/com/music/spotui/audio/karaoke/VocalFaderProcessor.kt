package com.music.spotui.audio.karaoke

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The vocal fader of the local player (downloads, the phone's files, and the streams the app
 * itself decodes): the centre of the stereo mix taken down by [CenterSuppressor], after the
 * equalizer and the spatial stage in ExoPlayer's chain. Each player has its own (the fading-out
 * copy of a crossfade too), all following [VocalFader].
 *
 * Off, or once a change back to zero has glided there, it copies its input as it came, bit for
 * bit. A change glides over a few milliseconds rather than stepping. Stereo 16-bit and float PCM
 * only: mono and multichannel pass untouched (the processor is then inactive). The stage delays
 * the sound by the suppressor's own filter length — 64 samples, under 1.5 ms — and nothing else.
 */
@UnstableApi
class VocalFaderProcessor(private val source: () -> Float? = { VocalFader.current }) : BaseAudioProcessor() {
    private var float = false
    private var suppressor: CenterSuppressor? = null
    private var amount = 0f
    private var left = FloatArray(0)
    private var right = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if ((enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) ||
            inputAudioFormat.channelCount != 2 || inputAudioFormat.sampleRate <= 0
        ) return AudioProcessor.AudioFormat.NOT_SET
        float = enc == C.ENCODING_PCM_FLOAT
        suppressor = CenterSuppressor(inputAudioFormat.sampleRate)
        left = FloatArray(0)
        right = FloatArray(0)
        return inputAudioFormat
    }

    override fun onFlush() {
        // A new stream (or a seek) starts at the setting, not gliding to it.
        suppressor?.reset()
        amount = target()
    }

    override fun onReset() {
        suppressor = null
        amount = 0f
        left = FloatArray(0)
        right = FloatArray(0)
    }

    private fun target(): Float = source()?.coerceIn(0f, CenterSuppressor.MAX_AMOUNT) ?: 0f

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val wanted = target()
        val stage = suppressor
        if (stage == null || (wanted <= 0f && amount <= SETTLED)) {
            // The exact copy: nothing heard is changed, nothing computed.
            amount = 0f
            stage?.reset()
            val out = replaceOutputBuffer(inputBuffer.remaining())
            out.put(inputBuffer)
            out.flip()
            return
        }
        val bytes = if (float) 4 else 2
        val frameBytes = bytes * 2
        val frames = inputBuffer.remaining() / frameBytes
        if (frames == 0) return
        val out = replaceOutputBuffer(frames * frameBytes)
        inputBuffer.order(ByteOrder.nativeOrder())
        if (left.size < GLIDE_FRAMES) {
            left = FloatArray(GLIDE_FRAMES)
            right = FloatArray(GLIDE_FRAMES)
        }
        var done = 0
        val glideRate = (1f - kotlin.math.exp(-GLIDE_FRAMES / (0.018f * inputAudioFormat.sampleRate.coerceAtLeast(8_000)))).coerceIn(0.01f, 0.5f)
        while (done < frames) {
            val block = min(frames - done, GLIDE_FRAMES)
            amount += (wanted - amount) * glideRate
            if (abs(wanted - amount) < SETTLED) amount = wanted
            for (i in 0 until block) {
                val l = if (float) inputBuffer.float else inputBuffer.short * (1f / 32768f)
                val r = if (float) inputBuffer.float else inputBuffer.short * (1f / 32768f)
                left[i] = if (l.isFinite()) l else 0f
                right[i] = if (r.isFinite()) r else 0f
            }
            stage.process(left, right, block, amount)
            for (i in 0 until block) {
                val lOut = if (left[i].isFinite()) left[i] else 0f
                val rOut = if (right[i].isFinite()) right[i] else 0f
                if (float) {
                    out.putFloat(lOut); out.putFloat(rOut)
                } else {
                    out.putShort((lOut * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
                    out.putShort((rOut * 32768f).roundToInt().coerceIn(-32768, 32767).toShort())
                }
            }
            done += block
        }
        out.flip()
    }

    private companion object {
        /** Frames between two steps of a glide (about 1.5 ms at 44.1 kHz). */
        const val GLIDE_FRAMES = 64
        /** The part of what is left of a change made at each step (about 18 ms to get most of the way). */
        const val GLIDE_RATE = 0.08f
        const val SETTLED = 0.001f
    }
}
