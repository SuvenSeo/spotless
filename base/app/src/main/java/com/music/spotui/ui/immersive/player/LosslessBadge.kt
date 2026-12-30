/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.player

import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import app.myspoti.engine.R
import com.music.spotui.audio.BitPerfect
import com.music.spotui.audio.HiResSink
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.currentLocalInput
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.sheets.ImmersiveGlassSheet
import kotlinx.coroutines.delay

/**
 * Decoder input and the path selected by the local player. A USB mixer preference
 * is a request, not confirmation of the output hardware's active route.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object LosslessPath {
    enum class Level { LOSSLESS, HI_RES, BIT_PERFECT }

    /** What the file is, and how it leaves the player. */
    data class Reading(val level: Level, val codec: String, val bits: Int?, val sampleRate: Int, val path: HiResSink.Path)

    /** The song playing now, or null when no badge is due (read on the main thread). */
    fun read(): Reading? {
        val format = currentLocalInput() ?: return null
        val path = LocalPlayer.outputPath() ?: return null
        if (format.sampleRate > 0 && format.sampleRate != path.sampleRate) return null
        if (path.bitPerfect && BitPerfect.state !is BitPerfect.State.Playing) return null
        val depth = com.music.spotui.audio.OriginalAudio.encodedBits(format.sampleMimeType, format.sampleRate, format.channelCount, format.initializationData)
        return of(format.sampleMimeType, format.pcmEncoding, format.sampleRate, path, depth)
    }

    /** The rule itself, kept apart for the unit tests. */
    fun of(mime: String?, pcmEncoding: Int, sampleRate: Int, path: HiResSink.Path?, sourceDepth: Int = 0): Reading? {
        path ?: return null
        val codec = codecOf(mime) ?: return null
        val bits = sourceDepth.takeIf { it > 0 } ?: if (codec == "PCM") bitsOf(pcmEncoding) else null
        val rate = sampleRate
        if (rate <= 0) return null
        val hiRes = (bits ?: 16) > 16 || rate > 48_000
        // Finer than 16 bits but out as 16: cut, so no badge.
        if ((bits ?: 16) > 16 && !path.floatOut && !path.bitPerfect) return null
        val level = when {
            path.bitPerfect -> Level.BIT_PERFECT
            hiRes -> Level.HI_RES
            else -> Level.LOSSLESS
        }
        return Reading(level, codec, bits, rate, path)
    }

    private fun codecOf(mime: String?): String? {
        return when (mime.orEmpty().substringBefore(';').trim().lowercase()) {
            "audio/flac", "audio/x-flac" -> "FLAC"
            "audio/alac", "audio/x-alac" -> "ALAC"
            "audio/raw" -> "PCM"
            else -> null
        }
    }

    private fun bitsOf(encoding: Int): Int? = when (encoding) {
        C.ENCODING_PCM_16BIT -> 16
        C.ENCODING_PCM_24BIT -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
        else -> null
    }
}

/** The song's reading, read again every second while the player shows it (a song's path is set as it starts). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun rememberLosslessReading(): LosslessPath.Reading? {
    if (!LocalPlayer.active.value || SongPlayer.routing || SongPlayer.isBuffering ||
        !com.music.spotui.di.Graph.currentSongState.playingState.value) return null
    // Discard the previous value immediately on skip, before the next poll.
    return key(SongPlayer.nowPlaying.value.uri) {
        val reading by produceState<LosslessPath.Reading?>(null) {
            while (true) {
                value = LosslessPath.read()
                delay(1_000L)
            }
        }
        reading
    }
}

@Composable
private fun levelLabel(level: LosslessPath.Level): String = stringResource(
    when (level) {
        LosslessPath.Level.LOSSLESS -> R.string.lossless_badge
        LosslessPath.Level.HI_RES -> R.string.lossless_badge_hires
        LosslessPath.Level.BIT_PERFECT -> R.string.lossless_badge_bitperfect
    },
)

/**
 * The player's lossless badge, beside the song's title: input quality or a USB request, in the
 * accent. A tap opens [LosslessSheet]. Nothing at all while no badge is due.
 */
@Composable
internal fun LosslessBadge(onClick: () -> Unit) {
    val reading = rememberLosslessReading() ?: return
    val label = levelLabel(reading.level)
    val explain = stringResource(R.string.lossless_badge_explain)
    Spacer(Modifier.width(6.dp))
    Text(
        text = label,
        style = Immersive.Caption.copy(fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold),
        color = Immersive.AccentInk,
        maxLines = 1,
        modifier = Modifier
            .semantics { contentDescription = "$label. $explain" }
            .border(1.dp, Immersive.AccentInk.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
            .immersiveClickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** What the badge means for this song: the file, the player, the output, in three plain lines. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun LosslessSheet(onDismiss: () -> Unit) {
    val reading = rememberLosslessReading()
    ImmersiveGlassSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            if (reading == null) {
                Text(stringResource(R.string.lossless_sheet_none), style = Immersive.Body, color = Immersive.TextSecondary)
                return@Column
            }
            Text(levelLabel(reading.level), style = Immersive.Title, color = Immersive.Text)
            Spacer(Modifier.height(4.dp))
            val khz = BitPerfect.khz(reading.sampleRate)
            val file = if (reading.bits != null) stringResource(R.string.lossless_sheet_file_bits, reading.codec, reading.bits, khz)
                else stringResource(R.string.lossless_sheet_file, reading.codec, khz)
            Step(stringResource(R.string.lossless_sheet_file_title), file)
            Step(
                stringResource(R.string.lossless_sheet_player_title),
                stringResource(if (reading.path.floatOut) R.string.lossless_sheet_player_float else R.string.lossless_sheet_player_16),
            )
            Step(
                stringResource(R.string.lossless_sheet_output_title),
                stringResource(if (reading.path.bitPerfect) R.string.lossless_sheet_output_bitperfect else R.string.lossless_sheet_output_mixer),
            )
            if (!BitPerfect.effectsOff()) Text(
                stringResource(R.string.lossless_sheet_effects),
                style = Immersive.Caption, color = Immersive.TextSecondary,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun Step(title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(title, style = Immersive.BodyStrong, color = Immersive.Text, modifier = Modifier.width(72.dp))
        Text(text, style = Immersive.Body, color = Immersive.TextSecondary, modifier = Modifier.weight(1f))
    }
}
