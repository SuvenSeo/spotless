/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

/** An optional wire representation of the ordinary, independently hashed signed APK. */
data class UpdatePayload(val url: String, val sha256: String, val bytes: Long, val baseSha256: String?)

/** Only siblings of the selected APK in the configured GitHub release are eligible. */
internal object UpdatePayloads {
    const val MAX_BYTES = 200L * 1024 * 1024
    const val MAX_ALTERNATIVES = 5
    private val digest = Regex("[a-f0-9]{64}")
    private val patch = Regex("""[.]from-([a-f0-9]{64})[.]spdelta[.]xz""")

    fun fromAssets(
        assets: JSONArray?,
        apkUrl: String,
        apkBytes: Long,
        apkSha: String,
        expectedRepo: String? = null,
    ): List<UpdatePayload> {
        if (assets == null || apkBytes !in 1..MAX_BYTES || !digest.matches(apkSha)) return emptyList()
        val apk = apkUrl.toHttpUrlOrNull() ?: return emptyList()
        val path = apk.pathSegments
        val repoMatch = expectedRepo == null ||
            "${path.getOrNull(0)}/${path.getOrNull(1)}".equals(expectedRepo, ignoreCase = true)
        if (!apk.isHttps || apk.host != "github.com" || apk.port != 443 || apk.username.isNotEmpty() ||
            apk.password.isNotEmpty() || apk.query != null || apk.fragment != null || path.size != 6 ||
            !repoMatch || path[2] != "releases" || path[3] != "download" ||
            !path.last().matches(Regex("Spotless-[A-Za-z0-9.-]+[.]apk"))
        ) return emptyList()
        return (0 until assets.length()).asSequence().mapNotNull { assets.optJSONObject(it) }
            .mapNotNull { asset ->
                val name = asset.optString("name")
                val suffix = name.removePrefix(path.last())
                val base = if (suffix == ".xz") null else patch.matchEntire(suffix)?.groupValues?.get(1)
                    ?: return@mapNotNull null
                val url = asset.optString("browser_download_url")
                val sha = asset.optString("digest").removePrefix("sha256:").lowercase()
                val bytes = asset.optLong("size")
                if (url != apkUrl + suffix || name != path.last() + suffix ||
                    !asset.optString("digest").startsWith("sha256:") || !digest.matches(sha) ||
                    bytes !in 1 until apkBytes || base == apkSha ||
                    (asset.has("state") && asset.optString("state") != "uploaded")
                ) return@mapNotNull null
                UpdatePayload(url, sha, bytes, base)
            }
            .sortedBy { it.bytes }.distinctBy { it.baseSha256 }.take(MAX_ALTERNATIVES).toList()
    }

    // Persist only validated siblings. Revalidate persisted fields on read with the same rules.
    fun encode(values: List<UpdatePayload>): String = JSONArray().apply {
        values.take(MAX_ALTERNATIVES).forEach {
            put(JSONObject().put("name", it.url.substringAfterLast('/')).put("browser_download_url", it.url)
                .put("digest", "sha256:${it.sha256}").put("size", it.bytes))
        }
    }.toString()

    fun restore(raw: String?, apkUrl: String, apkBytes: Long, apkSha: String, expectedRepo: String? = null): List<UpdatePayload> {
        if (raw.isNullOrBlank() || raw.length > 8192) return emptyList()
        return try { fromAssets(JSONArray(raw), apkUrl, apkBytes, apkSha, expectedRepo = expectedRepo) }
        catch (_: org.json.JSONException) { emptyList() }
    }

    fun usable(release: UpdateChecker.Release, expectedRepo: String? = null): List<UpdatePayload> =
        restore(encode(release.transports), release.apkUrl, release.apkBytes, release.apkSha256, expectedRepo = expectedRepo)
}
