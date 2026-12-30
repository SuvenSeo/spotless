package com.music.spotui.data.scrobble

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * ListenBrainz's submit API. A user token is enough (no signature), and `import` takes listens
 * with their own timestamps, so an offline queue can be sent late in one ordered batch.
 */
object ListenBrainz {
    const val ENDPOINT = "https://api.listenbrainz.org/1/submit-listens"
    const val VALIDATE = "https://api.listenbrainz.org/1/validate-token"
    const val CLIENT = "Myspoti"

    /** The API's own cap is 1000; small batches keep a failed request cheap to retry. */
    const val BATCH = 100

    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val http by lazy { app.myspoti.host.android.SharedHttp.base.newBuilder().callTimeout(20, TimeUnit.SECONDS).build() }

    /** The `submit-listens` body for [entries], oldest first. */
    fun payload(entries: List<ScrobbleEntry>): JSONObject {
        val list = JSONArray()
        entries.take(BATCH).forEach { e ->
            val metadata = JSONObject()
                .put("artist_name", e.artist)
                .put("track_name", e.title)
            if (e.album.isNotBlank()) metadata.put("release_name", e.album)
            val extra = JSONObject().put("submission_client", CLIENT).put("media_player", CLIENT)
            if (e.durationSec > 0) extra.put("duration_ms", e.durationSec * 1000)
            if (e.source.isNotBlank()) extra.put("source", e.source)
            metadata.put("additional_info", extra)
            list.put(JSONObject().put("listened_at", e.startedAtSec).put("track_metadata", metadata))
        }
        return JSONObject().put("listen_type", "import").put("payload", list)
    }

    /** Reports one batch; the result is the number sent. */
    suspend fun submit(token: String, entries: List<ScrobbleEntry>): Result<Int> {
        if (entries.isEmpty()) return Result.success(0)
        val batch = entries.take(BATCH)
        return runCatching {
            val request = okhttp3.Request.Builder().url(ENDPOINT)
                .header("Authorization", "Token $token")
                .post(payload(batch).toString().toByteArray(Charsets.UTF_8).toRequestBody(JSON))
                .build()
            http.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw java.io.IOException("ListenBrainz: HTTP " + r.code + " " + r.body.string().take(200))
            }
            batch.size
        }
    }

    /** The ListenBrainz user name [token] belongs to (empty when the API says it is not valid). */
    suspend fun whoami(token: String): Result<String> = runCatching {
        val request = okhttp3.Request.Builder().url(VALIDATE).header("Authorization", "Token $token").build()
        http.newCall(request).execute().use { r ->
            val json = JSONObject(r.body.string())
            if (!r.isSuccessful || !json.optBoolean("valid")) error("ListenBrainz: the token was not accepted")
            json.optString("user_name")
        }
    }
}
