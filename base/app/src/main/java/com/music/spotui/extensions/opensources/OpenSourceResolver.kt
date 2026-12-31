package com.music.spotui.extensions.opensources

import app.myspoti.extensions.AudioStream
import app.myspoti.extensions.TrackInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * BitChord-style parallel resolver across user-added Addon and Module Index sources.
 * Races every eligible configured source simultaneously, checks ranged byte length to reject
 * short previews without rejecting Hi-Res FLAC, and returns the highest-ranked valid match.
 */
object OpenSourceResolver {
    suspend fun resolve(
        track: TrackInfo,
        requireFlac: Boolean,
        timeoutMs: Long = 10_000L,
        configs: List<OpenSourceConfig> = OpenSourceStore.enabledConfigs(),
        toleranceSec: Int = OpenSourceStore.toleranceSec.value,
    ): AudioStream? = withContext(Dispatchers.IO) {
        val eligible = configs.filter { it.enabled && !it.requiresExternalAuth && it.baseUrl.isNotBlank() }
        if (eligible.isEmpty() || track.title.isBlank()) return@withContext null
        val expSec = if (track.durationMs > 0) (track.durationMs / 1000L).toInt() else 0

        val hits = withTimeoutOrNull(timeoutMs) {
            coroutineScope {
                eligible.map { cfg ->
                    async {
                        resolveOne(cfg, track, expSec, toleranceSec, requireFlac, timeoutMs)
                    }
                }.awaitAll().filterNotNull()
            }
        }.orEmpty()

        val best = hits.maxByOrNull { it.format.rankScore } ?: return@withContext null
        AudioStream(
            url = best.url,
            headers = best.headers,
            mimeType = best.format.mimeType ?: if (best.format.isStrictFlac) "audio/flac" else null,
            durationMs = best.durationMs ?: track.durationMs.takeIf { it > 0 },
            providerId = best.sourceId,
            bitDepth = best.format.bitDepth,
            sampleRate = best.format.sampleRateHz,
            codec = best.format.codec ?: if (best.format.isStrictFlac) "flac" else null,
            source = listOfNotNull(
                best.sourceName,
                if (best.format.isStrictFlac) "FLAC" else best.format.codec?.uppercase(),
                best.format.bitDepth?.let { "$it-bit" },
                best.format.sampleRateHz?.let { sr ->
                    if (sr % 1000 == 0) "${sr / 1000} kHz" else "%.1f kHz".format(java.util.Locale.US, sr / 1000.0)
                },
            ).joinToString(" · ").take(80),
        )
    }

    private suspend fun resolveOne(
        cfg: OpenSourceConfig,
        track: TrackInfo,
        expSec: Int,
        toleranceSec: Int,
        requireFlac: Boolean,
        timeoutMs: Long,
    ): OpenSourceResolvedStream? {
        val stream = when (cfg.kind) {
            OpenSourceKind.ADDON -> resolveAddon(cfg, track, expSec, toleranceSec, timeoutMs)
            OpenSourceKind.MODULE_INDEX -> ModuleIndexClient.searchAndStream(
                cfg, track.title, track.artist, expSec, track.isrc.orEmpty(), toleranceSec, timeoutMs,
            )
        } ?: return null

        if (requireFlac && !stream.format.isStrictFlac) return null
        val bytes = OpenSourceHttp.streamTotalBytes(stream.url, stream.headers, timeoutMs = 3_000)
        if (bytes != null && OpenSourceHttp.isTooShortForDuration(bytes, stream.format, expSec, toleranceSec)) {
            return null
        }
        return stream
    }

    private fun resolveAddon(
        cfg: OpenSourceConfig,
        track: TrackInfo,
        expSec: Int,
        toleranceSec: Int,
        timeoutMs: Long,
    ): OpenSourceResolvedStream? {
        val perCall = (timeoutMs / 2).coerceIn(2_000L, 6_000L).toInt()
        val queries = OpenSourceTrackMatcher.queriesFor(track.title, track.artist)
        for (q in queries) {
            val candidates = AddonProtocolClient.search(cfg, q, limit = 10, timeoutMs = perCall).getOrNull() ?: return null
            val match = OpenSourceTrackMatcher.pickBest(candidates, track.title, track.artist, expSec, track.isrc.orEmpty(), toleranceSec)
                ?: continue
            val resolved = AddonProtocolClient.stream(cfg, match.id, timeoutMs = perCall).getOrNull() ?: continue
            return resolved.copy(matchedTrack = "${match.artist} - ${match.title}")
        }
        return null
    }
}
