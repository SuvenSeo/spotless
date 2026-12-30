package com.music.spotui.audio

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class HiResSinkTest {

    /** A sink that keeps what it is given; it takes a buffer whole unless told to refuse the next one. */
    private class Recorder {
        var configured: Format? = null
        val written = ArrayList<Float>()
        val shorts = ArrayList<Short>()
        var refuseNext = false
        val sink: AudioSink = Proxy.newProxyInstance(AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)) { _, m, args ->
            when (m.name) {
                "configure" -> { configured = args[0] as Format; null }
                "handleBuffer" -> {
                    if (refuseNext) { refuseNext = false; false } else {
                        val b = (args[0] as ByteBuffer).order(ByteOrder.nativeOrder())
                        if (configured?.pcmEncoding == C.ENCODING_PCM_16BIT) while (b.remaining() >= 2) shorts += b.getShort()
                        else while (b.remaining() >= 4) written += b.getFloat()
                        true
                    }
                }
                "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
                "supportsFormat" -> true
                else -> when (m.returnType) {
                    java.lang.Boolean.TYPE -> false
                    Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as AudioSink
    }

    /** Halves each float sample, and counts the buffers it is given. */
    private class Half : BaseAudioProcessor() {
        var runs = 0
        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat) =
            if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
        override fun queueInput(inputBuffer: ByteBuffer) {
            runs++
            inputBuffer.order(ByteOrder.nativeOrder())
            val out = replaceOutputBuffer(inputBuffer.remaining())
            while (inputBuffer.remaining() >= 4) out.putFloat(inputBuffer.getFloat() / 2f)
            out.flip()
        }
    }

    private fun format(encoding: Int) = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setPcmEncoding(encoding).setSampleRate(96_000).setChannelCount(2).build()

    private fun floats(vararg v: Float): ByteBuffer =
        ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).apply { v.forEach { putFloat(it) }; flip() }

    private fun pcm24(vararg v: Int): ByteBuffer = ByteBuffer.allocateDirect(v.size * 3).apply {
        v.forEach { put((it and 0xFF).toByte()); put((it shr 8 and 0xFF).toByte()); put((it shr 16 and 0xFF).toByte()) }
        flip()
    }

    @Test fun floatAudioRunsTheStagesAndStaysFloat() {
        val r = Recorder(); val half = Half()
        val sink = HiResSink(r.sink, arrayOf<AudioProcessor>(half)) { true }
        sink.configure(format(C.ENCODING_PCM_FLOAT), 0, null)
        assertTrue(sink.handleBuffer(floats(0.5f, -0.25f), 0, 1))
        assertEquals(C.ENCODING_PCM_FLOAT, r.configured?.pcmEncoding)
        assertEquals(listOf(0.25f, -0.125f), r.written)
        assertTrue(sink.path!!.floatOut)
    }

    @Test fun aBufferHandedBackRunsTheStagesOnce() {
        val r = Recorder(); val half = Half()
        val sink = HiResSink(r.sink, arrayOf<AudioProcessor>(half)) { true }
        sink.configure(format(C.ENCODING_PCM_FLOAT), 0, null)
        val buffer = floats(0.5f, 0.5f)
        r.refuseNext = true
        assertFalse(sink.handleBuffer(buffer, 0, 1))
        assertTrue(sink.handleBuffer(buffer, 0, 1))
        assertEquals(1, half.runs)
        assertEquals(listOf(0.25f, 0.25f), r.written)
    }

    @Test fun twentyFourBitIsReadAsFloatWithEveryBitKept() {
        val r = Recorder()
        val sink = HiResSink(r.sink, emptyArray<AudioProcessor>()) { true }
        sink.configure(format(C.ENCODING_PCM_24BIT), 0, null)
        assertTrue(sink.handleBuffer(pcm24(0x400000, -0x400000, 1), 0, 1))
        assertEquals(C.ENCODING_PCM_FLOAT, r.configured?.pcmEncoding)
        assertEquals(0.5f, r.written[0], 0f)
        assertEquals(-0.5f, r.written[1], 0f)
        // The smallest 24-bit step survives: 16 bits would have lost it.
        assertEquals(1f / 8_388_608f, r.written[2], 0f)
    }

    @Test fun withSilenceSkippingOnSongsTakeTheSixteenBitWay() {
        val r = Recorder()
        val sink = HiResSink(r.sink, arrayOf<AudioProcessor>(Half())) { false }
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING, sink.getFormatSupport(format(C.ENCODING_PCM_FLOAT)))
        sink.configure(format(C.ENCODING_PCM_24BIT), 0, null)
        assertTrue(sink.handleBuffer(pcm24(0x400000), 0, 1))
        assertEquals(C.ENCODING_PCM_16BIT, r.configured?.pcmEncoding)
        assertEquals(listOf<Short>(16384), r.shorts)
        assertFalse(sink.path!!.floatOut)
    }

    @Test fun sixteenBitPassesAsItIs() {
        val r = Recorder()
        val sink = HiResSink(r.sink, arrayOf<AudioProcessor>(Half())) { true }
        sink.configure(format(C.ENCODING_PCM_16BIT), 0, null)
        assertEquals(C.ENCODING_PCM_16BIT, r.configured?.pcmEncoding)
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(format(C.ENCODING_PCM_FLOAT)))
    }

    /** A bit-perfect policy that is armed and records what it was asked to prepare. */
    private class Armed(private val takes: Set<Int>) : HiResSink.OutputPolicy {
        val asked = ArrayList<Int>()
        override val armed = true
        override fun prepare(encoding: Int, sampleRate: Int, channels: Int): Boolean { asked += encoding; return encoding in takes }
    }

    @Test fun compatibleOutputKeepsSilenceAndNeverSwitchesToFloatWithUsbRequested() {
        val r = Recorder()
        val policy = Armed(setOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT))
        val sink = HiResSink(r.sink, emptyArray<AudioProcessor>(), policy) {
            com.music.spotui.data.preferences.LocalAudioCompatibility.allowFloat(compatibleOutput = true, skipSilence = false)
        }
        sink.configure(format(C.ENCODING_PCM_FLOAT), 0, null)
        assertTrue(sink.handleBuffer(floats(0f, 1f / 8_388_608f, 0.5f, 0f), 0, 1))
        assertEquals(listOf<Short>(0, 0, 16384, 0), r.shorts)
        assertEquals(C.ENCODING_PCM_16BIT, r.configured?.pcmEncoding)
        assertFalse(sink.path!!.floatOut)
        assertFalse(sink.path!!.bitPerfect)
        assertTrue(policy.asked.isEmpty())
    }

    @Test fun armedSixteenBitSongsGoOutAsSixteenBitExactly() {
        val r = Recorder(); val policy = Armed(setOf(C.ENCODING_PCM_16BIT))
        val sink = HiResSink(r.sink, emptyArray<AudioProcessor>(), policy) { true }
        sink.configure(format(C.ENCODING_PCM_FLOAT), 0, null)
        assertTrue(sink.handleBuffer(floats(0.5f, -1f, 1f / 32768f, 0f), 0, 1))
        assertEquals(C.ENCODING_PCM_16BIT, r.configured?.pcmEncoding)
        assertEquals(listOf<Short>(16384, -32768, 1, 0), r.shorts)
        assertTrue(sink.path!!.bitPerfect)
        assertEquals(listOf(C.ENCODING_PCM_16BIT), policy.asked)
    }

    @Test fun armedHiResSongsMoveToFloatAtTheirFirstFineStep() {
        val r = Recorder(); val policy = Armed(setOf(C.ENCODING_PCM_16BIT))
        val sink = HiResSink(r.sink, emptyArray<AudioProcessor>(), policy) { true }
        sink.configure(format(C.ENCODING_PCM_FLOAT), 0, null)
        // Exact silence first: 16-bit loses nothing of it.
        assertTrue(sink.handleBuffer(floats(0f, 0f), 0, 1))
        assertEquals(listOf<Short>(0, 0), r.shorts)
        // A 24-bit step: float from here, every bit kept, the DAC let go.
        val fine = 1f / 8_388_608f
        assertTrue(sink.handleBuffer(floats(fine, 0.5f), 0, 1))
        assertEquals(C.ENCODING_PCM_FLOAT, r.configured?.pcmEncoding)
        assertEquals(listOf(fine, 0.5f), r.written)
        assertFalse(sink.path!!.bitPerfect)
        assertTrue(sink.path!!.floatOut)
        assertEquals(listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT), policy.asked)
    }

    @Test fun wholeSixteenBitStepsAreTold() {
        assertTrue(PcmConvert.whole16(floats(0.5f, -1f, 32767f / 32768f)))
        assertFalse(PcmConvert.whole16(floats(1f / 65536f)))
        assertFalse(PcmConvert.whole16(floats(1f)))
    }

    @Test fun conversionsClipAtFullScale() {
        assertEquals(32767.toShort(), PcmConvert.to16(1.5f))
        assertEquals((-32768).toShort(), PcmConvert.to16(-1.5f))
    }
}
