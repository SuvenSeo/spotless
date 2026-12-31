package com.music.spotui.extensions.opensources

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class OpenSourceKind {
    ADDON,
    MODULE_INDEX,
}

@Serializable
data class OpenSourceQualityOption(
    val value: String,
    val label: String = value,
)

@Serializable
data class OpenSourceConfig(
    val id: String = UUID.randomUUID().toString(),
    val kind: OpenSourceKind,
    val label: String = "",
    val baseUrl: String,
    val enabled: Boolean = true,
    val allowDownloads: Boolean = true,
    val checkValidLossless: Boolean = false,
    val qualityOptions: List<OpenSourceQualityOption> = emptyList(),
    val pickedQuality: String? = null,
    val requiresExternalAuth: Boolean = false,
) {
    val activeQuality: OpenSourceQualityOption?
        get() = qualityOptions.firstOrNull { it.value == pickedQuality } ?: qualityOptions.firstOrNull()

    val displayName: String
        get() = label.ifBlank {
            runCatching { java.net.URI(baseUrl).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: when (kind) {
                OpenSourceKind.ADDON -> "Addon"
                OpenSourceKind.MODULE_INDEX -> "Module Index"
            }
        }
}

sealed interface OpenSourceHealth {
    data class Ok(val summary: String) : OpenSourceHealth
    data class AuthRequired(val reason: String) : OpenSourceHealth
    data class Rejected(val reason: String) : OpenSourceHealth
    data class Unreachable(val reason: String) : OpenSourceHealth
}

sealed interface DetectedOpenSource {
    data class Addon(
        val baseUrl: String,
        val name: String,
        val allowDownloads: Boolean,
        val checkValidLossless: Boolean,
        val qualityOptions: List<OpenSourceQualityOption>,
        val requiresExternalAuth: Boolean,
    ) : DetectedOpenSource

    data class ModuleIndex(
        val indexUrl: String,
        val name: String,
        val moduleCount: Int,
    ) : DetectedOpenSource

    data class Unsupported(val reason: String) : DetectedOpenSource
}

data class OpenSourceTrackCandidate(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationSec: Int = 0,
    val isrc: String = "",
    val qualityLabel: String = "",
    val isVideo: Boolean = false,
)

data class OpenSourceStreamFormat(
    val codec: String? = null,
    val mimeType: String? = null,
    val kbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
) {
    val isLossless: Boolean
        get() {
            val c = codec?.lowercase()
            if (c != null) return c == "flac" || c == "alac" || c == "wav"
            val m = mimeType?.substringBefore(';')?.trim()?.lowercase()
            return m == "audio/flac" || m == "audio/x-flac" || m == "audio/alac" || m == "audio/wav"
        }

    val isStrictFlac: Boolean
        get() {
            val c = codec?.lowercase()
            if (c != null) return c == "flac"
            val m = mimeType?.substringBefore(';')?.trim()?.lowercase()
            return m == "audio/flac" || m == "audio/x-flac"
        }

    val rankScore: Long
        get() {
            val base = when {
                isStrictFlac -> 100_000_000L
                isLossless -> 90_000_000L
                else -> 0L
            }
            val depth = (bitDepth ?: 0).coerceIn(0, 64) * 1_000_000L
            val sr = (sampleRateHz ?: 0).coerceIn(0, 768_000).toLong()
            val br = (kbps ?: 0).coerceIn(0, 20_000).toLong()
            return base + depth + sr + br
        }
}

data class OpenSourceResolvedStream(
    val sourceId: String,
    val sourceName: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val format: OpenSourceStreamFormat,
    val durationMs: Long? = null,
    val matchedTrack: String = "",
)

/**
 * Shared recording matcher for BitChord-compatible Addon and Module Index sources.
 * Honors configurable track length tolerance and avoids cross-edition swaps.
 */
object OpenSourceTrackMatcher {
    private val EDITION_MARKERS = Regex(
        """\b(live|unplugged|acoustic|remix|rmx|karaoke|instrumental|sped\s*up|slowed|nightcore|cover|reprise|demo)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val STRIP_FEAT = Regex("""\s*[\(\[{]\s*(?:feat\.?|ft\.?|featuring|with)\s+[^\)\]}]*[\)\]}]\s*|\s+(?:feat\.?|ft\.?|featuring)\s+.+$""", RegexOption.IGNORE_CASE)
    private val STRIP_CLEANUP = Regex("""[\(\[{]\s*(?:remaster(?:ed)?|deluxe|bonus|explicit|clean|album\s+version|single\s+version|original\s+master)[^\)\]}]*[\)\]}]?""", RegexOption.IGNORE_CASE)

    fun normalize(value: String): String {
        val noFeat = STRIP_FEAT.replace(value, " ")
        val noNoise = STRIP_CLEANUP.replace(noFeat, " ").lowercase()
        val decomposed = java.text.Normalizer.normalize(noNoise, java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
        return decomposed
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
            .replace(Regex("""\s+"""), " ")
    }

    private fun editions(title: String): Set<String> =
        EDITION_MARKERS.findAll(title).map { it.value.lowercase().replace(Regex("""\s+"""), " ") }.toSet()

    private fun normalizedIsrc(raw: String): String =
        raw.replace(Regex("""[\s-]+"""), "").uppercase().takeIf { it.matches(Regex("""[A-Z]{2}[A-Z0-9]{3}[0-9]{7}""")) }.orEmpty()

    fun queriesFor(title: String, artist: String): List<String> {
        val core = STRIP_CLEANUP.replace(STRIP_FEAT.replace(title, " "), " ")
            .replace(Regex("""\s+-\s+.*(?:remaster|deluxe|mono|stereo|anniversary).*$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val primaryArtist = artist.split(Regex("""\s*(?:,|;|&|\bfeat\.?\b|\bft\.?\b)\s*""", RegexOption.IGNORE_CASE))
            .firstOrNull().orEmpty().trim()
        return listOfNotNull(
            listOf(core, artist).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() },
            listOf(core, primaryArtist).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() },
            core.takeIf { it.isNotBlank() },
        ).distinctBy { it.lowercase() }
    }

    fun pickBest(
        candidates: List<OpenSourceTrackCandidate>,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int,
        expectedIsrc: String,
        toleranceSec: Int,
    ): OpenSourceTrackCandidate? {
        val wantIsrc = normalizedIsrc(expectedIsrc)
        val wantTitle = normalize(expectedTitle)
        val wantArtistTokens = artistTokens(expectedArtist)
        val wantEd = editions(expectedTitle)
        if (wantTitle.isBlank()) return null

        var best: OpenSourceTrackCandidate? = null
        var bestScore = 0.0
        for (c in candidates) {
            if (c.isVideo || c.id.isBlank()) continue
            val candTitle = normalize(c.title)
            if (candTitle.isBlank()) continue
            val candEd = editions(c.title)
            if (candEd != wantEd && (candEd.contains("karaoke") || candEd.contains("instrumental") || wantEd != candEd)) continue

            val durDiff = if (expectedDurationSec > 0 && c.durationSec > 0) kotlin.math.abs(c.durationSec - expectedDurationSec) else null
            if (durDiff != null && durDiff > toleranceSec.coerceIn(2, 30)) continue

            val candIsrc = normalizedIsrc(c.isrc)
            if (wantIsrc.isNotEmpty() && candIsrc.isNotEmpty() && wantIsrc != candIsrc) continue
            if (wantIsrc.isNotEmpty() && candIsrc == wantIsrc) {
                if (bestScore < 2.0) {
                    best = c
                    bestScore = 2.0
                }
                continue
            }

            val titleScore = tokenSimilarity(wantTitle, candTitle)
            if (titleScore < 0.78) continue
            val candArtistTokens = artistTokens(c.artist)
            val sharedArtist = wantArtistTokens.isEmpty() || wantArtistTokens.any { it in candArtistTokens }
            if (!sharedArtist) continue

            val durBonus = when {
                durDiff == null -> 0.0
                durDiff <= 2 -> 0.15
                durDiff <= 5 -> 0.06
                else -> -0.04
            }
            val score = titleScore + durBonus
            if (score > bestScore) {
                bestScore = score
                best = c
            }
        }
        return best
    }

    private fun artistTokens(raw: String): Set<String> =
        raw.split(Regex("""\s*(?:,|;|&|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b)\s*""", RegexOption.IGNORE_CASE))
            .map(::normalize)
            .filter { it.isNotBlank() }
            .toSet()

    private fun tokenSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.replace(" ", "") == b.replace(" ", "")) return 0.96
        val ta = a.split(' ').filter { it.isNotBlank() }.toSet()
        val tb = b.split(' ').filter { it.isNotBlank() }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val overlap = ta.count { it in tb }
        return (2.0 * overlap) / (ta.size + tb.size)
    }
}
