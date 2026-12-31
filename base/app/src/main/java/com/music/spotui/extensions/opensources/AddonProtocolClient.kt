package com.music.spotui.extensions.opensources

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

/**
 * Client for open BitChord-compatible HTTP addon servers (`/manifest.json`, `/search`, `/stream/{id}`).
 * Never sends or spoofs BitChord attestation tokens; addons declaring `bitchordAuth` or returning
 * `401 WWW-Authenticate: BitChord` are clearly reported as unsupported in Spotless.
 */
object AddonProtocolClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    const val AUTH_UNSUPPORTED_MESSAGE = "Requires BitChord app verification — unsupported in Spotless"

    fun detect(rawUrl: String): DetectedOpenSource {
        val safeUrl = OpenSourceHttp.requireHttps(rawUrl)
            ?: return DetectedOpenSource.Unsupported("Enter a public HTTPS URL.")
        val base = safeUrl.trimEnd('/')
        val isJsonUrl = base.substringBefore('?').endsWith(".json", ignoreCase = true)

        if (isJsonUrl) {
            val direct = runCatching { OpenSourceHttp.get(base, timeoutMs = 6_000) }.getOrNull()
            if (direct != null && direct.status in 200..299) {
                parseModuleIndex(base, direct.body)?.let { return it }
                val rootBase = base.substringBeforeLast('/')
                parseAddonManifest(rootBase, direct.body)?.let { return it }
            }
        }

        val manifestUrl = if (isJsonUrl) "${base.substringBeforeLast('/')}/manifest.json" else "$base/manifest.json"
        val manifestResp = runCatching { OpenSourceHttp.get(manifestUrl, timeoutMs = 6_000) }.getOrNull()
        if (manifestResp != null && manifestResp.status == 401 && isBitChordAuthChallenge(manifestResp.headers)) {
            return DetectedOpenSource.Unsupported(AUTH_UNSUPPORTED_MESSAGE)
        }
        if (manifestResp != null && manifestResp.status in 200..299) {
            parseAddonManifest(if (isJsonUrl) base.substringBeforeLast('/') else base, manifestResp.body)?.let { return it }
        }

        val root = if (isJsonUrl) base.substringBeforeLast('/') else base
        val probe = runCatching {
            OpenSourceHttp.get("$root/search?q=test&limit=1", timeoutMs = 6_000)
        }.getOrNull()
        if (probe != null && probe.status == 401 && isBitChordAuthChallenge(probe.headers)) {
            return DetectedOpenSource.Unsupported(AUTH_UNSUPPORTED_MESSAGE)
        }
        if (probe != null && probe.status in 200..299 && looksLikeSearchResponse(probe.body)) {
            val host = runCatching { java.net.URI(root).host }.getOrNull().orEmpty()
            return DetectedOpenSource.Addon(
                baseUrl = root,
                name = host.ifBlank { "Addon" },
                allowDownloads = true,
                checkValidLossless = false,
                qualityOptions = emptyList(),
                requiresExternalAuth = false,
            )
        }
        return DetectedOpenSource.Unsupported("URL did not return an addon manifest, module index, or /search answer.")
    }

    internal fun isBitChordAuthChallenge(headers: Map<String, String>): Boolean =
        headers.entries.any { (k, v) ->
            k.equals("www-authenticate", ignoreCase = true) && v.contains("BitChord", ignoreCase = true)
        }

    internal fun parseAddonManifest(baseUrl: String, rawBody: String): DetectedOpenSource.Addon? {
        val obj = runCatching { json.parseToJsonElement(rawBody) as? JsonObject }.getOrNull() ?: return null
        val id = obj["id"]?.stringValue()?.takeIf { it.isNotBlank() } ?: return null
        val resources = (obj["resources"] as? JsonArray)?.mapNotNull { it.stringValue()?.lowercase() }.orEmpty()
        if (resources.isNotEmpty() && !resources.contains("search")) return null
        val requiresAuth = obj["bitchordAuth"].flagValue(false)
        val allowDownloads = obj["allowDownloads"].flagValue(true)
        val checkValidLossless = obj["checkValidLossless"].flagValue(false)
        val name = obj["name"]?.stringValue()?.takeIf { it.isNotBlank() } ?: id
        val qualityOptions = (obj["quality"] as? JsonArray)?.mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.contentOrNull?.takeIf { it.isNotBlank() }?.let { OpenSourceQualityOption(it, it) }
                is JsonObject -> {
                    val v = el["value"]?.stringValue() ?: el["id"]?.stringValue() ?: return@mapNotNull null
                    val l = el["label"]?.stringValue() ?: el["name"]?.stringValue() ?: v
                    OpenSourceQualityOption(v, l)
                }
                else -> null
            }
        }.orEmpty()
        return DetectedOpenSource.Addon(
            baseUrl = baseUrl.trimEnd('/'),
            name = name,
            allowDownloads = allowDownloads,
            checkValidLossless = checkValidLossless,
            qualityOptions = qualityOptions,
            requiresExternalAuth = requiresAuth,
        )
    }

    internal fun parseModuleIndex(indexUrl: String, rawBody: String): DetectedOpenSource.ModuleIndex? {
        val obj = runCatching { json.parseToJsonElement(rawBody) as? JsonObject }.getOrNull() ?: return null
        var count = 0
        for ((k, v) in obj) {
            if (k.startsWith("category:") && v is JsonArray) count += v.size
            else if (k == "modules" && v is JsonArray) count += v.size
        }
        if (count == 0) return null
        val name = obj["name"]?.stringValue()?.takeIf { it.isNotBlank() }
            ?: runCatching { java.net.URI(indexUrl).host }.getOrNull()
            ?: "Module Index"
        return DetectedOpenSource.ModuleIndex(indexUrl = indexUrl, name = name, moduleCount = count)
    }

    fun health(config: OpenSourceConfig): OpenSourceHealth {
        if (config.requiresExternalAuth) return OpenSourceHealth.AuthRequired(AUTH_UNSUPPORTED_MESSAGE)
        return when (val d = detect(config.baseUrl)) {
            is DetectedOpenSource.Addon -> if (d.requiresExternalAuth) {
                OpenSourceHealth.AuthRequired(AUTH_UNSUPPORTED_MESSAGE)
            } else OpenSourceHealth.Ok(d.name)
            is DetectedOpenSource.ModuleIndex -> OpenSourceHealth.Ok("${d.moduleCount} module${if (d.moduleCount == 1) "" else "s"}")
            is DetectedOpenSource.Unsupported -> OpenSourceHealth.Rejected(d.reason)
        }
    }

    fun search(config: OpenSourceConfig, query: String, limit: Int = 10, timeoutMs: Int = 6_000): Result<List<OpenSourceTrackCandidate>> {
        if (config.requiresExternalAuth) return Result.failure(IllegalStateException(AUTH_UNSUPPORTED_MESSAGE))
        val encoded = URLEncoder.encode(query, "UTF-8")
        val quality = config.activeQuality?.value?.let { "&quality=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val url = "${config.baseUrl.trimEnd('/')}/search?q=$encoded&limit=$limit&tier=LOSSLESS$quality"
        return runCatching {
            val r = OpenSourceHttp.get(url, timeoutMs = timeoutMs)
            if (r.status == 401 && isBitChordAuthChallenge(r.headers)) {
                OpenSourceStore.updatePolicy(config.id, config.allowDownloads, config.checkValidLossless, config.qualityOptions, true)
                throw IllegalStateException(AUTH_UNSUPPORTED_MESSAGE)
            }
            if (r.status !in 200..299) throw IllegalStateException("HTTP ${r.status}")
            parseSearchTracks(r.body)
        }
    }

    fun stream(config: OpenSourceConfig, trackId: String, timeoutMs: Int = 6_000): Result<OpenSourceResolvedStream> {
        if (config.requiresExternalAuth) return Result.failure(IllegalStateException(AUTH_UNSUPPORTED_MESSAGE))
        val encId = URLEncoder.encode(trackId, "UTF-8")
        val quality = config.activeQuality?.value?.let { "&quality=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val url = "${config.baseUrl.trimEnd('/')}/stream/$encId?tier=LOSSLESS$quality"
        return runCatching {
            val r = OpenSourceHttp.get(url, timeoutMs = timeoutMs)
            if (r.status == 401 && isBitChordAuthChallenge(r.headers)) {
                OpenSourceStore.updatePolicy(config.id, config.allowDownloads, config.checkValidLossless, config.qualityOptions, true)
                throw IllegalStateException(AUTH_UNSUPPORTED_MESSAGE)
            }
            if (r.status !in 200..299) throw IllegalStateException("HTTP ${r.status}")
            parseStreamResponse(config, r.body) ?: throw IllegalStateException("Unusable stream response")
        }
    }

    internal fun looksLikeSearchResponse(body: String): Boolean {
        val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return false
        return obj["tracks"] is JsonArray || obj["items"] is JsonArray || obj["results"] is JsonArray
    }

    internal fun parseSearchTracks(body: String): List<OpenSourceTrackCandidate> {
        val obj = json.parseToJsonElement(body).jsonObject
        val arr = (obj["tracks"] ?: obj["items"] ?: obj["results"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.stringValue() ?: o["trackId"]?.stringValue() ?: return@mapNotNull null
            val title = o["title"]?.stringValue() ?: o["name"]?.stringValue() ?: return@mapNotNull null
            val artist = o["artist"]?.stringValue()
                ?: (o["artists"] as? JsonArray)?.mapNotNull { a ->
                    if (a is JsonPrimitive) a.contentOrNull else (a as? JsonObject)?.get("name")?.stringValue()
                }?.joinToString(", ")
                .orEmpty()
            val album = when (val alb = o["album"]) {
                is JsonPrimitive -> alb.contentOrNull.orEmpty()
                is JsonObject -> alb["title"]?.stringValue() ?: alb["name"]?.stringValue().orEmpty()
                else -> ""
            }
            val rawDur = o["duration"]?.jsonPrimitive?.doubleOrNull
                ?: o["durationSec"]?.jsonPrimitive?.doubleOrNull
                ?: o["durationMs"]?.jsonPrimitive?.doubleOrNull?.div(1000.0)
                ?: 0.0
            val durSec = if (rawDur > 1_000) (rawDur / 1000.0).toInt() else rawDur.toInt()
            OpenSourceTrackCandidate(
                id = id,
                title = title,
                artist = artist,
                album = album,
                durationSec = durSec.coerceAtLeast(0),
                isrc = o["isrc"]?.stringValue().orEmpty(),
                qualityLabel = o["audioQuality"]?.stringValue() ?: o["quality"]?.stringValue().orEmpty(),
                isVideo = o["isVideo"]?.jsonPrimitive?.booleanOrNull == true,
            )
        }
    }

    internal fun parseStreamResponse(config: OpenSourceConfig, body: String): OpenSourceResolvedStream? {
        val obj = json.parseToJsonElement(body).jsonObject
        val url = (obj["url"] ?: obj["streamUrl"] ?: obj["stream_url"])?.stringValue()?.let {
            OpenSourceHttp.requireHttps(it)
        } ?: return null
        val headers = (obj["headers"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
            v.stringValue()?.let { k to it }
        }?.toMap().orEmpty()
        val mime = (obj["mimeType"] ?: obj["mime_type"])?.stringValue()
        val qualityText = (obj["quality"] ?: obj["audioQuality"])?.stringValue().orEmpty()
        val codec = (obj["codec"] ?: obj["format"])?.stringValue()?.lowercase()
            ?: mime?.substringAfterLast('/')?.substringBefore(';')?.trim()?.lowercase()
            ?: if (qualityText.contains("FLAC", ignoreCase = true) || qualityText.contains("LOSSLESS", ignoreCase = true)) "flac"
            else url.substringBefore('?').substringAfterLast('.').lowercase().takeIf { it in setOf("flac", "m4a", "mp3", "opus", "webm", "wav", "alac") }
        val rawSr = (obj["sampleRate"] ?: obj["sample_rate"])?.jsonPrimitive?.intOrNull
        val srHz = rawSr?.let { if (it in 1..999) it * 1000 else it }?.takeIf { it > 0 }
        val bitDepth = (obj["bitDepth"] ?: obj["bit_depth"])?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val kbps = (obj["bitrate"] ?: obj["kbps"])?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
        val rawDur = (obj["durationMs"] ?: obj["duration"])?.jsonPrimitive?.doubleOrNull
        val durMs = rawDur?.let { if (it < 10_000) (it * 1000).toLong() else it.toLong() }?.takeIf { it > 0 }
        return OpenSourceResolvedStream(
            sourceId = "addon:${config.id}",
            sourceName = config.displayName,
            url = url,
            headers = headers,
            format = OpenSourceStreamFormat(
                codec = codec,
                mimeType = mime,
                kbps = kbps,
                sampleRateHz = srHz,
                bitDepth = bitDepth,
            ),
            durationMs = durMs,
        )
    }

    private fun JsonElement.stringValue(): String? = (this as? JsonPrimitive)?.contentOrNull

    private fun JsonElement?.flagValue(default: Boolean): Boolean {
        val p = this as? JsonPrimitive ?: return default
        return p.booleanOrNull ?: when (p.contentOrNull?.trim()?.lowercase()) {
            "1", "true", "yes" -> true
            "0", "false", "no" -> false
            else -> default
        }
    }
}
