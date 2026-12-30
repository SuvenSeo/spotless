package com.music.spotui.data.offline

/*
 * Ported from Spotui (https://github.com/Spotui/Spotui), GPL-3.0.
 */

import android.util.Log

/**
 * Downloads an MPEG-DASH stream of FLAC in fragmented MP4 (FLAC-in-ISOBMFF) and remuxes it
 * into a real single `.flac` file, no ffmpeg:
 *   1. take STREAMINFO from the init segment's `dfLa` box,
 *   2. concatenate every media segment's `mdat` payload (the FLAC frames),
 *   3. write `fLaC` + STREAMINFO metadata block + frames.
 * A plain container operation: the manifest is a download-source extension's `dash-flac` file
 * (one `SegmentTemplate` with `initialization`, `media` with `$Number$`, and a
 * `SegmentTimeline`), the segments are fetched with the extension's headers.
 */
internal object DashFlacRemux {
    private const val TAG = "DashFlacRemux"
    private val UA get() = OfflineDownloader.DownloadUa
    private const val PARALLEL_SEGMENTS = 3

    private const val MAX_SEGMENTS = 1000
    private const val MAX_SEGMENT_BYTES = 32 * 1024 * 1024

    /** [streamUrl] is either a `data:application/dash+xml;base64,…` URI or the MPD text itself. */
    fun download(streamUrl: String, outFile: java.io.File, headers: Map<String, String> = emptyMap()): Boolean {
        var succeeded = false
        return runCatching {
            val mpd = mpdFromUrl(streamUrl) ?: return@runCatching false
            val initUrl = htmlUnescape(Regex("initialization=\"([^\"]+)\"").find(mpd)?.groupValues?.get(1) ?: return@runCatching false)
            val mediaTmpl = htmlUnescape(Regex("media=\"([^\"]+)\"").find(mpd)?.groupValues?.get(1) ?: return@runCatching false)
            val startNumber = Regex("startNumber=\"(\\d+)\"").find(mpd)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val segCount = segmentCount(mpd)
            if (segCount !in 1..MAX_SEGMENTS) return@runCatching false

            val initBytes = httpBytes(initUrl, headers) ?: return@runCatching false
            val streamInfo = flacStreamInfoFromInit(initBytes) ?: return@runCatching false

            java.io.BufferedOutputStream(java.io.FileOutputStream(outFile)).use { out ->
                out.write(byteArrayOf(0x66, 0x4c, 0x61, 0x43)) // "fLaC"
                // metadata block header: last-block(0x80) | STREAMINFO(0) + 24-bit length
                out.write(0x80)
                out.write((streamInfo.size ushr 16) and 0xFF)
                out.write((streamInfo.size ushr 8) and 0xFF)
                out.write(streamInfo.size and 0xFF)
                out.write(streamInfo)
                // Three segments in flight at once, written in order.
                val pool = java.util.concurrent.Executors.newFixedThreadPool(PARALLEL_SEGMENTS)
                try {
                    val numbers = (startNumber until startNumber + segCount).toList()
                    for (batch in numbers.chunked(PARALLEL_SEGMENTS * 2)) {
                        val parts = batch.map { n -> pool.submit<ByteArray?> { httpBytes(mediaTmpl.replace("\$Number$", n.toString()), headers) } }
                        for (p in parts) {
                            val bytes = p.get() ?: return@runCatching false
                            writeMdatPayloads(bytes, out)
                        }
                    }
                } finally {
                    pool.shutdownNow()
                }
            }
            succeeded = true
            Log.d(TAG, "DASH remuxed to FLAC ($segCount segments)")
            true
        }.getOrElse {
            Log.w(TAG, "DASH remux failed: ${it.message}")
            false
        }.also {
            if (!succeeded) runCatching { outFile.delete() }
        }
    }

    private fun mpdFromUrl(url: String): String? = when {
        url.startsWith("data:application/dash+xml;base64,") ->
            runCatching { String(java.util.Base64.getMimeDecoder().decode(url.substringAfter("base64,"))) }.getOrNull()
        url.contains("<MPD") -> url
        else -> null
    }

    /** Segment count from a SegmentTimeline (`<S d= r=/>`; r is a repeat count). */
    internal fun segmentCount(mpd: String): Int {
        var total = 0L
        for (m in Regex("<S\\b[^>]*/?>").findAll(mpd)) {
            val rMatch = Regex("\\br=\"([^\"]+)\"").find(m.value)?.groupValues?.get(1)
            val r = if (rMatch != null) rMatch.toLongOrNull()?.takeIf { it >= 0 && it < MAX_SEGMENTS } ?: return -1 else 0L
            total += 1L + r
            if (total > MAX_SEGMENTS) return -1
        }
        return total.toInt()
    }

    /** Pull the 34-byte STREAMINFO out of an init segment's `dfLa` box. */
    internal fun flacStreamInfoFromInit(init: ByteArray): ByteArray? {
        val tag = byteArrayOf(0x64, 0x66, 0x4c, 0x61) // "dfLa"
        var searchFrom = 0
        while (searchFrom <= init.size - 12) {
            val k = indexOf(init, tag, searchFrom)
            if (k < 4 || k + 12 > init.size) return null
            val boxSize = ((init[k - 4].toLong() and 0xFF) shl 24) or ((init[k - 3].toLong() and 0xFF) shl 16) or
                ((init[k - 2].toLong() and 0xFF) shl 8) or (init[k - 1].toLong() and 0xFF)
            val blockType = init[k + 8].toInt() and 0x7F
            val len = ((init[k + 9].toInt() and 0xFF) shl 16) or
                ((init[k + 10].toInt() and 0xFF) shl 8) or (init[k + 11].toInt() and 0xFF)
            if (boxSize >= 12 + 34 && blockType == 0 && len == 34 && k + 12 + len <= init.size) {
                return init.copyOfRange(k + 12, k + 12 + len)
            }
            searchFrom = k + 4
        }
        return null
    }

    /** Append every `mdat` box payload (the FLAC frames) from an MP4 fragment. */
    internal fun writeMdatPayloads(seg: ByteArray, out: java.io.OutputStream) {
        var i = 0L
        val total = seg.size.toLong()
        while (i + 8L <= total) {
            val idx = i.toInt()
            var size = ((seg[idx].toLong() and 0xFF) shl 24) or ((seg[idx + 1].toLong() and 0xFF) shl 16) or
                ((seg[idx + 2].toLong() and 0xFF) shl 8) or (seg[idx + 3].toLong() and 0xFF)
            var hdr = 8L
            if (size == 1L) {
                if (i + 16L > total) break
                size = (0..7).fold(0L) { acc, b -> (acc shl 8) or (seg[idx + 8 + b].toLong() and 0xFF) }
                hdr = 16L
            } else if (size == 0L) {
                size = total - i
            }
            if (size < hdr || size > total - i) break
            if (seg[idx + 4] == 0x6D.toByte() && seg[idx + 5] == 0x64.toByte() &&
                seg[idx + 6] == 0x61.toByte() && seg[idx + 7] == 0x74.toByte() // "mdat"
            ) {
                out.write(seg, (i + hdr).toInt(), (size - hdr).toInt())
            }
            i += size
        }
    }

    private fun httpBytes(url: String, headers: Map<String, String>): ByteArray? = runCatching {
        // The safe client (see MediaHttp): no local address, redirects re-checked, the extension's headers kept on its own host only.
        com.music.spotui.extensions.MediaHttp.open(url, headers = headers, fixed = mapOf("User-Agent" to UA), timeoutMs = 30_000).use { c ->
            if (c.response.code !in 200..299) null else readBounded(c.response.body.byteStream(), MAX_SEGMENT_BYTES)
        }
    }.getOrNull()

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun htmlUnescape(s: String): String =
        s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")

    private fun indexOf(haystack: ByteArray, needle: ByteArray, from: Int = 0): Int {
        outer@ for (i in from..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
