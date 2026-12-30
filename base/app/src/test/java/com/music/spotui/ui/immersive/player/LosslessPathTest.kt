package com.music.spotui.ui.immersive.player

import androidx.media3.common.C
import androidx.media3.common.Format
import com.music.spotui.audio.HiResSink
import com.music.spotui.ui.immersive.player.LosslessPath.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LosslessPathTest {
    private fun path(float: Boolean, bitPerfect: Boolean = false) =
        HiResSink.Path(C.ENCODING_PCM_FLOAT, 96_000, 2, floatOut = float, bitPerfect = bitPerfect)

    @Test fun cdQualityFlacIsLossless() {
        val r = LosslessPath.of("audio/flac", C.ENCODING_PCM_16BIT, 44_100, path(float = true), sourceDepth = 16)!!
        assertEquals(Level.LOSSLESS, r.level)
        assertEquals("FLAC", r.codec)
        assertEquals(16, r.bits)
    }

    @Test fun twentyFourBitKeptIsHiRes() =
        assertEquals(Level.HI_RES, LosslessPath.of("audio/flac", C.ENCODING_PCM_24BIT, 96_000, path(float = true))!!.level)

    @Test fun twentyFourBitCutToSixteenGetsNoBadge() =
        assertNull(LosslessPath.of("audio/flac", C.ENCODING_PCM_24BIT, 96_000, path(float = false), sourceDepth = 24))

    @Test fun lossyStreamsGetNoBadge() =
        assertNull(LosslessPath.of("audio/mpeg", Format.NO_VALUE, 44_100, path(float = true)))

    @Test fun aClaimInTheMimeParametersCannotTurnAnAacStreamIntoFlac() =
        assertNull(LosslessPath.of("audio/mp4; name=track.flac", Format.NO_VALUE, 44_100, path(float = true)))

    @Test fun invalidRatesAreNotShownAsMeasuredQuality() =
        assertNull(LosslessPath.of("audio/flac", Format.NO_VALUE, 0, path(float = true)))

    @Test fun rawPcmDoesNotImplyAWavContainer() =
        assertEquals("PCM", LosslessPath.of("audio/raw", C.ENCODING_PCM_16BIT, 44_100, path(float = true))!!.codec)

    @Test fun outputFloatIsNotAnEncodedThirtyTwoBitMaster() =
        assertNull(LosslessPath.of("audio/flac", C.ENCODING_PCM_FLOAT, 44_100, path(float = true))!!.bits)

    @Test fun unknownSourceRateIsNotReadFromTheSink() =
        assertNull(LosslessPath.of("audio/flac", Format.NO_VALUE, Format.NO_VALUE, path(float = true)))

    @Test fun nothingPlayingGetsNoBadge() =
        assertNull(LosslessPath.of("audio/flac", C.ENCODING_PCM_16BIT, 44_100, null))

    @Test fun bitPerfectWins() =
        assertEquals(Level.BIT_PERFECT, LosslessPath.of("audio/flac", C.ENCODING_PCM_16BIT, 44_100, path(float = false, bitPerfect = true))!!.level)

    @Test fun highRateWithUnknownDepthIsHiRes() =
        assertEquals(Level.HI_RES, LosslessPath.of("audio/alac", Format.NO_VALUE, 96_000, path(float = true))!!.level)
}
