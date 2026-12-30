/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.local

import android.content.ContentResolver
import android.content.Context
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.music.spotui.audio.OriginalAudio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/** Inspect one local document selected by Android's picker. No network, library-wide access or retained grant. */
internal object PickedOriginal {
    // Read the mandatory native FLAC STREAMINFO from the same descriptor that supplied the sample,
    // without disturbing its position or reading beyond an asset subrange. A pipe is not proof.
    private fun prefix(fd: android.content.res.AssetFileDescriptor): ByteArray? {
        if (fd.declaredLength in 0L until 42L || fd.startOffset < 0 ||
            fd.startOffset > Long.MAX_VALUE - 42) return null
        val bytes = ByteArray(42)
        var done = 0
        try {
            while (done < bytes.size) {
                val n = android.system.Os.pread(fd.fileDescriptor, bytes, done, bytes.size - done, fd.startOffset + done)
                if (n <= 0) return bytes.copyOf(done)
                done += n
            }
        } catch (_: android.system.ErrnoException) { return null }
          catch (_: java.io.InterruptedIOException) { return null }
        return bytes
    }

    suspend fun inspect(context: Context, uri: Uri, flacOnly: Boolean): LocalTrack? = withContext(Dispatchers.IO) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@withContext null
        try {
            val cr = context.contentResolver
            val (format, sourcePrefix) = cr.openAssetFileDescriptor(uri, "r")?.use { fd ->
                val extractor = MediaExtractor()
                try {
                    if (fd.declaredLength >= 0) extractor.setDataSource(fd.fileDescriptor, fd.startOffset, fd.declaredLength)
                    else if (fd.startOffset == 0L) extractor.setDataSource(fd.fileDescriptor)
                    else return@use null
                    val audioIndex = (0 until extractor.trackCount).firstOrNull { idx ->
                        extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                    } ?: return@use null
                    extractor.selectTrack(audioIndex)
                    if (extractor.sampleSize <= 0 || (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) return@use null
                    val f = extractor.getTrackFormat(audioIndex)
                    f to if (f.getString(MediaFormat.KEY_MIME) == "audio/raw") prefix(fd) else null
                } finally { extractor.release() }
            } ?: return@withContext null
            val mime = format.getString(MediaFormat.KEY_MIME)
            val pcm = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else 0
            val knownPcm = pcm in setOf(AudioFormat.ENCODING_PCM_8BIT, AudioFormat.ENCODING_PCM_16BIT,
                AudioFormat.ENCODING_PCM_FLOAT) || (android.os.Build.VERSION.SDK_INT >= 31 &&
                pcm in setOf(AudioFormat.ENCODING_PCM_24BIT_PACKED, AudioFormat.ENCODING_PCM_32BIT))
            val rate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0
            val sourceMime = OriginalAudio.preflightMime(mime, knownPcm, flacOnly, rate, channels, sourcePrefix)
                ?: return@withContext null
            if (sourceMime != "audio/raw") {
                // Media3 opens the original encoded file, not the platform extractor's PCM output.
                val decoderFormat = if (sourceMime == mime) format else MediaFormat.createAudioFormat(sourceMime, rate, channels)
                if (android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
                        .findDecoderForFormat(decoderFormat) == null) return@withContext null
            }
            val name = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: return@withContext null
            val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION)/1000 else 0
            val id = (UUID.nameUUIDFromBytes(uri.toString().toByteArray(Charsets.UTF_8)).leastSignificantBits and
                0x1fff_ffff_ffff_ffffL) or (1L shl 62) // separate from realistic MediaStore IDs and negative download/radio IDs
            LocalTrack(id, uri, name, "", "", duration.coerceAtLeast(0), Uri.EMPTY)
        } catch (_: java.io.IOException) { null }
          catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
          catch (_: RuntimeException) { null }
    }
}
