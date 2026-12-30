package com.music.spotui.data.scrobble

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Last.fm's API: the desktop web authorisation (a token, approved in the user's browser, then a
 * session key) and `track.scrobble`. Every call is signed with the application's shared secret;
 * neither the secret nor the session key is ever logged.
 */
object LastFm {
    const val ENDPOINT = "https://ws.audioscrobbler.com/2.0/"
    const val AUTH_URL = "https://www.last.fm/api/auth/"
    /** Where the browser comes back to after the approval ([Scrobbler.onAuthCallback] takes the token). */
    val CALLBACK = "${app.myspoti.engine.BuildConfig.APPLICATION_ID}://lastfm"

    /** A batch is capped by the API; the queue flushes in slices of this size. */
    const val BATCH = 50

    data class Session(val user: String, val key: String)

    private val http by lazy {
        app.myspoti.host.android.SharedHttp.base.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()
    }

    /** api_sig: md5 of the parameters sorted by name, name and value concatenated, then the secret. */
    fun signature(params: Map<String, String>, secret: String): String {
        val text = params.entries
            .filter { it.key != "format" && it.key != "callback" && it.key != "api_sig" }
            .sortedBy { it.key }
            .joinToString("") { (k, v) -> k + v } + secret
        return md5(text)
    }

    fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    /** [params] with the signature added, ready to be form-encoded. */
    fun signed(params: Map<String, String>, secret: String): Map<String, String> =
        params + ("api_sig" to signature(params, secret))

    /** The page the user approves the application on; it comes back to [CALLBACK] with a token. */
    fun authUrl(apiKey: String): String =
        AUTH_URL + "?api_key=" + java.net.URLEncoder.encode(apiKey, "UTF-8") + "&cb=" + java.net.URLEncoder.encode(CALLBACK, "UTF-8")

    fun tokenParams(apiKey: String) = mapOf("method" to "auth.getToken", "api_key" to apiKey)

    fun sessionParams(apiKey: String, token: String) =
        mapOf("method" to "auth.getSession", "api_key" to apiKey, "token" to token)

    /** `track.scrobble` for [entries], one indexed parameter per listen (the API's batch form). */
    fun scrobbleParams(apiKey: String, sessionKey: String, entries: List<ScrobbleEntry>): Map<String, String> {
        val params = LinkedHashMap<String, String>()
        params["method"] = "track.scrobble"
        params["api_key"] = apiKey
        params["sk"] = sessionKey
        entries.take(BATCH).forEachIndexed { i, e ->
            params["artist[$i]"] = e.artist
            params["track[$i]"] = e.title
            params["timestamp[$i]"] = e.startedAtSec.toString()
            if (e.album.isNotBlank()) params["album[$i]"] = e.album
            if (e.durationSec > 0) params["duration[$i]"] = e.durationSec.toString()
        }
        return params
    }

    suspend fun requestToken(apiKey: String, secret: String): Result<String> = call(signed(tokenParams(apiKey), secret))
        .mapCatching { it.getString("token").takeIf { t -> t.isNotBlank() } ?: error("Last.fm sent no token") }

    suspend fun session(apiKey: String, secret: String, token: String): Result<Session> =
        call(signed(sessionParams(apiKey, token), secret)).mapCatching {
            val s = it.getJSONObject("session")
            Session(user = s.optString("name"), key = s.getString("key").takeIf { k -> k.isNotBlank() } ?: error("Last.fm sent no session key"))
        }

    /** Outcome of one Last.fm batch: which input indices were accepted or permanently ignored. */
    data class BatchOutcome(val accepted: Int, val settledIndices: Set<Int>)

    /** Reports one batch. The result is the number the API accepted. */
    suspend fun scrobble(apiKey: String, secret: String, sessionKey: String, entries: List<ScrobbleEntry>): Result<Int> =
        scrobbleBatch(apiKey, secret, sessionKey, entries).map { it.accepted }

    /** Reports one batch and parses per-item `ignoredMessage.code` so rejected items don't block the queue. */
    suspend fun scrobbleBatch(apiKey: String, secret: String, sessionKey: String, entries: List<ScrobbleEntry>): Result<BatchOutcome> {
        if (entries.isEmpty()) return Result.success(BatchOutcome(0, emptySet()))
        val batch = entries.take(BATCH)
        val params = signed(scrobbleParams(apiKey, sessionKey, batch), secret)
        return call(params).mapCatching { parseBatchOutcome(it, batch.size) }
    }

    internal fun parseBatchOutcome(json: JSONObject, batchSize: Int): BatchOutcome {
        val scrobbles = json.optJSONObject("scrobbles") ?: return BatchOutcome(batchSize, (0 until batchSize).toSet())
        val attr = scrobbles.optJSONObject("attr") ?: scrobbles.optJSONObject("@attr")
        val accepted = attr?.optInt("accepted", batchSize) ?: batchSize
        val array = scrobbles.optJSONArray("scrobble")
        val single = scrobbles.optJSONObject("scrobble")
        val items = when {
            array != null -> (0 until minOf(array.length(), batchSize)).mapNotNull { array.optJSONObject(it) }
            single != null && batchSize == 1 -> listOf(single)
            else -> emptyList()
        }
        if (items.size != batchSize) {
            // Fall back safely when the server omits per-item details.
            return BatchOutcome(accepted.coerceIn(0, batchSize), (0 until accepted.coerceIn(0, batchSize)).toSet())
        }
        val settled = LinkedHashSet<Int>()
        for (i in items.indices) {
            val ignoredCode = items[i].optJSONObject("ignoredMessage")?.optString("code")?.trim().orEmpty()
            // Code "0" or empty means accepted; non-zero codes are permanent rejections (invalid/old/filtered),
            // so both settle this queue entry and prevent head-of-line blocking.
            settled += i
            if (ignoredCode.isNotEmpty() && ignoredCode != "0") {
                // Permanently ignored by Last.fm; counted as settled so retries move forward.
            }
        }
        return BatchOutcome(accepted.coerceIn(0, batchSize), settled)
    }

    private suspend fun call(params: Map<String, String>): Result<JSONObject> = runCatching {
        val body = params.entries.joinToString("&") { (k, v) ->
            java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v, "UTF-8")
        }.toRequestBody(FORM)
        http.newCall(okhttp3.Request.Builder().url(ENDPOINT).post(body).build()).execute().use { r ->
            val text = r.body.string()
            val json = JSONObject(text)
            if (!r.isSuccessful || json.has("error")) throw java.io.IOException("Last.fm: " + json.optString("message", "error " + r.code))
            json
        }
    }

    private val FORM = "application/x-www-form-urlencoded".toMediaType()
}
