package com.music.spotui.extensions.opensources

import app.myspoti.extensions.Action
import app.myspoti.extensions.ActionRequest
import app.myspoti.extensions.BasicHttp
import app.myspoti.extensions.ExtensionRuntime
import app.myspoti.extensions.Hook
import app.myspoti.extensions.Host
import app.myspoti.extensions.HttpRequest
import app.myspoti.extensions.HttpResponse
import app.myspoti.extensions.Manifest
import app.myspoti.extensions.Storage
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs BitChord-compatible JS module index descriptors (`category:*` JSON indices) inside Spotless's
 * existing sandboxed Rhino [ExtensionRuntime]: zero Java access, no cookies, strict HTTPS + SSRF
 * checks via [OpenSourceHttp]. Supports ES-module `export function searchTracks` /
 * `getTrackStreamUrl` via a lightweight sandbox adapter.
 */
object ModuleIndexClient {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private const val INDEX_TTL_MS = 10 * 60_000L

    data class ModuleDescriptor(val id: String, val name: String, val scriptUrl: String)

    private class CachedIndex(val at: Long, val modules: List<ModuleDescriptor>)
    private val indexCache = ConcurrentHashMap<String, CachedIndex>()
    private val scriptCache = ConcurrentHashMap<String, String>()

    fun fetchIndex(indexUrl: String, force: Boolean = false): Result<List<ModuleDescriptor>> {
        val safeUrl = OpenSourceHttp.requireHttps(indexUrl)
            ?: return Result.failure(IllegalArgumentException("HTTPS public URL required"))
        if (!force) {
            indexCache[safeUrl]?.takeIf { System.currentTimeMillis() - it.at < INDEX_TTL_MS }?.let {
                return Result.success(it.modules)
            }
        }
        return runCatching {
            val r = OpenSourceHttp.get(safeUrl, timeoutMs = 8_000)
            if (r.status !in 200..299) throw IllegalStateException("HTTP ${r.status}")
            val modules = parseIndex(safeUrl, r.body)
            indexCache[safeUrl] = CachedIndex(System.currentTimeMillis(), modules)
            modules
        }
    }

    internal fun parseIndex(indexUrl: String, rawBody: String): List<ModuleDescriptor> {
        val obj = json.parseToJsonElement(rawBody).jsonObject
        val base = indexUrl.substringBeforeLast('/')
        val out = mutableListOf<ModuleDescriptor>()
        for ((key, value) in obj) {
            if (!key.startsWith("category:") && key != "modules") continue
            val arr = value as? JsonArray ?: continue
            for (el in arr) {
                val m = el as? JsonObject ?: continue
                val id = m["id"]?.str() ?: continue
                val rawScript = m["scriptUrl"]?.str() ?: m["url"]?.str() ?: m["script"]?.str() ?: continue
                val absUrl = if (rawScript.startsWith("https://", ignoreCase = true)) rawScript
                else if (rawScript.startsWith("http://", ignoreCase = true)) continue
                else "$base/${rawScript.trimStart('/')}"
                if (OpenSourceHttp.requireHttps(absUrl) != null) {
                    out += ModuleDescriptor(id = id, name = m["name"]?.str() ?: id, scriptUrl = absUrl)
                }
            }
        }
        return out.distinctBy { it.id }
    }

    suspend fun searchAndStream(
        config: OpenSourceConfig,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int,
        expectedIsrc: String,
        toleranceSec: Int,
        timeoutMs: Long,
    ): OpenSourceResolvedStream? {
        val modules = fetchIndex(config.baseUrl).getOrNull()?.take(4) ?: return null
        val queries = OpenSourceTrackMatcher.queriesFor(expectedTitle, expectedArtist)
        if (queries.isEmpty()) return null
        val perModuleMs = timeoutMs.coerceIn(2_500L, 10_000L)
        return coroutineScope {
            val jobs = modules.map { mod ->
                async {
                    runModule(config, mod, queries.first(), expectedTitle, expectedArtist, expectedDurationSec, expectedIsrc, toleranceSec, perModuleMs)
                }
            }
            val hits = jobs.mapNotNull { runCatching { it.await() }.getOrNull() }
            hits.maxByOrNull { it.format.rankScore }
        }
    }

    private fun runModule(
        config: OpenSourceConfig,
        mod: ModuleDescriptor,
        query: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int,
        expectedIsrc: String,
        toleranceSec: Int,
        perModuleMs: Long,
    ): OpenSourceResolvedStream? {
        val rawScript = scriptCache[mod.scriptUrl] ?: runCatching {
            val resp = OpenSourceHttp.get(mod.scriptUrl, timeoutMs = 6_000)
            if (resp.status !in 200..299 || resp.body.length > OpenSourceHttp.MAX_INDEX_BYTES) return@runCatching null
            resp.body
        }.getOrNull()?.also { scriptCache[mod.scriptUrl] = it } ?: return null

        val adapted = adaptModuleScript(rawScript)
        val runtime = createRuntime(config, mod, adapted)
        try {
            runtime.start()
            val reqJson = """{"id":"","title":${jsonStr(query)},"artist":"","album":"","durationMs":0,"isrc":${jsonStr(expectedIsrc)},"requireFlac":true,"query":${jsonStr(query)}}"""
            val out = runtime.call(Hook.AUDIO_SOURCE, reqJson, perModuleMs) ?: return null
            return parseModulePayload(config, mod, out, expectedTitle, expectedArtist, expectedDurationSec, expectedIsrc, toleranceSec)
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { runtime.close() }
        }
    }

    internal fun adaptModuleScript(source: String): String {
        val rewritten = source
            .replace(Regex("""\bexport\s+default\s+"""), "var __modDefault = ")
            .replace(Regex("""\bexport\s+async\s+function\s+"""), "function ")
            .replace(Regex("""\bexport\s+function\s+"""), "function ")
            .replace(Regex("""\bexport\s+(?:const|let|var)\s+"""), "var ")
            .replace(Regex("""\bexport\s*\{[^}]*\}\s*;?"""), "")
        return """
            (function(){
              var __exports = {};
              $rewritten
              function __resolve(v){
                if (v && typeof v.then === 'function') {
                  var done = null;
                  v.then(function(x){ done = x; });
                  return done;
                }
                return v;
              }
              myspoti.provide('audio-source', function(input){
                var fnSearch = typeof searchTracks === 'function' ? searchTracks : (__modDefault && __modDefault.searchTracks);
                var fnStream = typeof getTrackStreamUrl === 'function' ? getTrackStreamUrl : (__modDefault && __modDefault.getTrackStreamUrl);
                if (typeof fnSearch !== 'function' || typeof fnStream !== 'function') return null;
                var res = __resolve(fnSearch(input.query || input.title || '', 8, { quality: 'LOSSLESS', fallbackMode: 'strict' }));
                var tracks = (res && (res.tracks || res.items || res.results)) || (Array.isArray(res) ? res : []);
                if (!tracks.length) return null;
                var picked = tracks[0];
                var stream = __resolve(fnStream(String(picked.id || picked.trackId || ''), 'LOSSLESS', { quality: 'LOSSLESS', fallbackMode: 'strict' }));
                if (!stream || !(stream.streamUrl || stream.url)) return null;
                var meta = stream.track || {};
                var mime = String(meta.mimeType || stream.mimeType || '');
                var qual = String(meta.audioQuality || stream.audioQuality || '');
                var url = String(stream.streamUrl || stream.url || '');
                var isFlac = /flac/i.test(mime) || /flac|lossless/i.test(qual) || /\.flac(\?|$)/i.test(url);
                var pArtist = picked.artist || (Array.isArray(picked.artists) ? picked.artists.map(function(a){ return typeof a === 'string' ? a : (a && a.name); }).filter(Boolean).join(', ') : '');
                var pDur = Number(picked.duration || picked.durationSec || (picked.durationMs ? picked.durationMs / 1000 : 0) || 0);
                if (pDur > 1000) pDur = Math.round(pDur / 1000);
                return {
                  url: url,
                  mimeType: mime || (isFlac ? 'audio/flac' : undefined),
                  codec: isFlac ? 'flac' : undefined,
                  sampleRate: meta.sampleRate ? (meta.sampleRate < 1000 ? meta.sampleRate * 1000 : meta.sampleRate) : undefined,
                  bitDepth: meta.bitDepth || undefined,
                  source: qual || (isFlac ? 'FLAC' : undefined),
                  title: String(picked.title || picked.name || ''),
                  artist: String(pArtist || ''),
                  isrc: String(picked.isrc || ''),
                  durationMs: pDur > 0 ? pDur * 1000 : undefined
                };
              });
            })();
        """.trimIndent()
    }

    private fun parseModulePayload(
        config: OpenSourceConfig,
        mod: ModuleDescriptor,
        out: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int,
        expectedIsrc: String,
        toleranceSec: Int,
    ): OpenSourceResolvedStream? {
        val stream = AddonProtocolClient.parseStreamResponse(config, out) ?: return null
        val obj = runCatching { json.parseToJsonElement(out).jsonObject }.getOrNull() ?: return null
        val candTitle = obj["title"]?.str().orEmpty()
        val candArtist = obj["artist"]?.str().orEmpty()
        val candIsrc = obj["isrc"]?.str().orEmpty()
        val candDurSec = obj["durationMs"]?.jsonPrimitive?.doubleOrNull?.div(1000.0)?.toInt() ?: 0
        if (candTitle.isBlank()) return null
        val match = OpenSourceTrackMatcher.pickBest(
            listOf(OpenSourceTrackCandidate(mod.id, candTitle, candArtist, durationSec = candDurSec, isrc = candIsrc)),
            expectedTitle, expectedArtist, expectedDurationSec, expectedIsrc, toleranceSec,
        ) ?: return null
        return stream.copy(
            sourceId = "module:${config.id}:${mod.id}",
            sourceName = "${config.displayName} · ${mod.name}",
            matchedTrack = "${match.artist} - ${match.title}",
        )
    }

    private fun createRuntime(config: OpenSourceConfig, mod: ModuleDescriptor, script: String): ExtensionRuntime {
        val manifest = Manifest(
            id = "openmod.${config.id.take(12)}.${mod.id.take(12)}",
            name = mod.name,
            version = "1.0.0",
            versionCode = 1,
            author = "User",
            main = "${mod.id}.js",
            actions = listOf(
                ActionRequest(name = Action.AUDIO_SOURCE.key, why = "User-added module source"),
                ActionRequest(name = Action.NETWORK.key, hosts = listOf("*"), why = "User-added module network"),
            ),
        )
        val granted = setOf(Action.AUDIO_SOURCE.key, Action.NETWORK.key, Action.NETWORK_ANY)
        val host = object : Host {
            override fun http(extensionId: String, request: HttpRequest): HttpResponse {
                val safeUrl = OpenSourceHttp.requireHttps(request.url)
                    ?: throw IllegalArgumentException("HTTPS public URL required")
                return BasicHttp.send(
                    request = request.copy(url = safeUrl, maxRedirects = request.maxRedirects.coerceIn(0, 3)),
                    userAgent = OpenSourceHttp.USER_AGENT,
                    allowRedirect = { next -> OpenSourceHttp.requireHttps(next) != null },
                )
            }
            override fun log(extensionId: String, message: String) {}
            override fun storage(extensionId: String): Storage = MemoryStorage
            override fun setting(extensionId: String, key: String): String? = null
        }
        return ExtensionRuntime(manifest, script, host, granted)
    }

    private object MemoryStorage : Storage {
        private val map = ConcurrentHashMap<String, String>()
        override fun get(key: String): String? = map[key]
        override fun set(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun size(): Int = map.values.sumOf { it.length }
    }

    private fun kotlinx.serialization.json.JsonElement.str(): String? = (this as? JsonPrimitive)?.contentOrNull
    private fun jsonStr(s: String): String = Json.encodeToString(kotlinx.serialization.serializer(), s)
}
