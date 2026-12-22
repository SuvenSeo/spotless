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
    suspend fun inspect(context: Context, uri: Uri, flacOnly: Boolean): LocalTrack? = withContext(Dispatchers.IO) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@withContext null
        try {
            val cr = context.contentResolver
            val format = cr.openAssetFileDescriptor(uri, "r")?.use { fd ->
                val extractor = MediaExtractor()
                try {
                    if (fd.declaredLength >= 0) extractor.setDataSource(fd.fileDescriptor, fd.startOffset, fd.declaredLength)
                    else if (fd.startOffset == 0L) extractor.setDataSource(fd.fileDescriptor)
                    else return@use null
                    if (extractor.trackCount != 1) return@use null
                    extractor.selectTrack(0)
                    if (extractor.sampleSize <= 0 || (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) return@use null
                    extractor.getTrackFormat(0)
                } finally { extractor.release() }
            } ?: return@withContext null
            val mime = format.getString(MediaFormat.KEY_MIME)
            val pcm = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else 0
            val knownPcm = pcm in setOf(AudioFormat.ENCODING_PCM_8BIT, AudioFormat.ENCODING_PCM_16BIT,
                AudioFormat.ENCODING_PCM_FLOAT) || (android.os.Build.VERSION.SDK_INT >= 31 &&
                pcm in setOf(AudioFormat.ENCODING_PCM_24BIT_PACKED, AudioFormat.ENCODING_PCM_32BIT))
            if (!OriginalAudio.canOpen(mime, knownPcm, flacOnly)) return@withContext null
            if (mime != "audio/raw" && android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
                    .findDecoderForFormat(format) == null) return@withContext null
            val name = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }?.takeIf { it.isNotBlank() } ?: return@withContext null
            val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION)/1000 else 0
            val id = (UUID.nameUUIDFromBytes(uri.toString().toByteArray(Charsets.UTF_8)).leastSignificantBits and
                0x1fff_ffff_ffff_ffffL) or (1L shl 62) // separate from realistic MediaStore IDs and negative download/radio IDs
            LocalTrack(id, uri, name, "", "", duration.coerceAtLeast(0), Uri.EMPTY)
        } catch (_: java.io.IOException) { null }
          catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
          catch (_: RuntimeException) { null }
    }
}
