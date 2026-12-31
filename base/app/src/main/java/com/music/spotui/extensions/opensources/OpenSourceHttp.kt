package com.music.spotui.extensions.opensources

import app.myspoti.extensions.BasicHttp
import app.myspoti.extensions.HttpRequest
import app.myspoti.extensions.HttpResponse
import app.myspoti.extensions.SafeNet
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Shared safe HTTPS transport and ranged length probe for BitChord-compatible open sources.
 * Never connects to private/local hosts, never follows HTTPS downgrades, and caps redirects/sizes.
 */
object OpenSourceHttp {
    const val USER_AGENT = "Spotless-OpenSources/1.0 (Android)"
    const val MAX_INDEX_BYTES = 4L * 1024 * 1024
    private const val LOSSLESS_FLOOR_KBPS = 200
    private const val LOSSY_FLOOR_KBPS = 128

    fun requireHttps(rawUrl: String): String? {
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return null
        if (!parsed.scheme.equals("https", ignoreCase = true)) return null
        if (SafeNet.isPrivateHost(parsed.host)) return null
        return parsed.toString()
    }

    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 8_000,
        prefixBytes: Int? = null,
    ): HttpResponse {
        val safeUrl = requireHttps(url) ?: throw IllegalArgumentException("HTTPS public URL required")
        return BasicHttp.send(
            request = HttpRequest(
                url = safeUrl,
                method = "GET",
                headers = mapOf("Accept" to "application/json, text/plain, */*") + headers,
                timeout = timeoutMs.coerceIn(1_000, 15_000),
                responsePrefixBytes = prefixBytes,
                maxRedirects = 3,
            ),
            userAgent = USER_AGENT,
            allowRedirect = { next -> requireHttps(next) != null },
        )
    }

    /**
     * BitChord-style single-byte ranged GET (`bytes=0-0`) to read total file length without
     * buffering the track. Rejects 30-second previews served under full-length catalog entries
     * without falsely rejecting high-bitrate 24-bit Hi-Res FLAC files.
     */
    fun streamTotalBytes(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 4_000): Long? =
        runCatching {
            val r = get(url, headers + ("Range" to "bytes=0-0"), timeoutMs = timeoutMs, prefixBytes = 1)
            when (r.status) {
                206 -> r.headers["content-range"]?.substringAfterLast('/')?.trim()?.toLongOrNull()
                200 -> r.headers["content-length"]?.trim()?.toLongOrNull()
                else -> null
            }?.takeIf { it > 0 }
        }.getOrNull()

    fun isTooShortForDuration(
        bytes: Long,
        format: OpenSourceStreamFormat,
        expectedSec: Int,
        toleranceSec: Int,
    ): Boolean {
        if (bytes <= 0 || expectedSec <= 0) return false
        val floorKbps = if (format.isLossless) {
            LOSSLESS_FLOOR_KBPS
        } else {
            minOf(format.kbps?.takeIf { it > 0 } ?: LOSSY_FLOOR_KBPS, LOSSY_FLOOR_KBPS)
        }
        val mostSec = (bytes * 8.0) / (floorKbps * 1000.0)
        return mostSec < (expectedSec - toleranceSec.coerceIn(2, 30))
    }
}
