package com.music.spotui.data.api

import android.content.Context
import app.myspoti.engine.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * New version check against the GitHub releases of [BuildConfig.UPDATE_REPO]
 * (set by the CI build; empty in local builds, which never check).
 * Automatic checks at most once an hour (launch/resume) and every 6 h while open. The release's
 * APK is downloaded and installed in the app ([AppUpdater]).
 */
object UpdateChecker {
    /** [apkUrl]: the release's signed APK; blank when the release has none (then its page opens). */
    /** [apkSha256]: the APK's SHA-256 as GitHub reports it for the release asset, empty when it reports none. */
    data class Release(
        val version: String, val pageUrl: String, val notes: String = "", val apkUrl: String = "", val apkSha256: String = "",
        // Display hint only: the download still verifies the actual bytes, digest and package signature.
        val apkBytes: Long = 0L,
        val history: String = "",
        val transports: List<UpdatePayload> = emptyList(),
    )

    /** Launch / resume check: not more often than this (releases can come several a day). */
    const val INTERVAL_MS = 3_600_000L
    /** While the app stays open, the check runs again this often. */
    const val PERIODIC_MS = 6 * 3_600_000L
    /** After a failed automatic check (offline, rate limit), wait this long before trying again. */
    private const val RETRY_MS = 10 * 60_000L
    private val http by lazy { app.myspoti.host.android.SharedHttp.cached.newBuilder().callTimeout(10, TimeUnit.SECONDS).addInterceptor(com.music.spotui.data.DataSaver.interceptor).build() }

    /** Answer of [refresh]: the check always asks GitHub, whatever was cached. */
    sealed interface Outcome {
        data class Found(val release: Release) : Outcome
        data object UpToDate : Outcome
        /**
         * [rateLimited]: GitHub refused for too many requests (about an hour on a shared network).
         * [noRelease]: GitHub answered but the repository carries no release this app can take
         * (none yet, or a private repository, whose releases GitHub hides without a token).
         */
        data class Failed(val rateLimited: Boolean, val noRelease: Boolean = false) : Outcome
    }

    private sealed interface Fetch {
        data class Ok(val release: Release?) : Fetch
        data class Err(val rateLimited: Boolean, val noRelease: Boolean = false) : Fetch
    }

    /**
     * Only a release build of this app's own channel can be replaced by a release APK: beta
     * and stable releases carry different package IDs (see app/build.gradle.kts), and
     * one cannot update the other. Every other id (the debug and `.dev` builds, AutoMix Lab) has
     * no APK of its own to download, so it never checks.
     */
    private fun updatable(context: Context): Boolean =
        context.applicationContext.packageName == BuildConfig.UPDATE_PACKAGE

    /** When the last successful check ran (epoch ms), 0 if never. */
    fun lastChecked(context: Context): Long =
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).getLong("checked_at", 0L)

    /**
     * Automatic check (launch, resume, periodic). [manual]: a release dismissed with "Later" is
     * offered again (the automatic check stays quiet about it). Skipped when the last
     * successful check is less than [INTERVAL_MS] old; a failed one is retried after [RETRY_MS]
     * and never erases the release already known.
     */
    suspend fun check(context: Context, manual: Boolean = false): Release? = withContext(Dispatchers.IO) {
        val repo = BuildConfig.UPDATE_REPO
        if (repo.isBlank() || !updatable(context)) return@withContext null
        val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("checked_at", 0L) < INTERVAL_MS || now - prefs.getLong("tried_at", 0L) < RETRY_MS) return@withContext pending(prefs, manual)
        store(prefs, fetch(repo, force = false), now)
        pending(prefs, manual)
    }

    /**
     * "Check now" from Settings: bypasses the throttle, the stored answer and every HTTP/CDN
     * cache, and says what happened.
     */
    suspend fun refresh(context: Context): Outcome = withContext(Dispatchers.IO) {
        val repo = BuildConfig.UPDATE_REPO
        if (repo.isBlank() || !updatable(context)) return@withContext Outcome.UpToDate
        val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        val result = fetch(repo, force = true)
        store(prefs, result, System.currentTimeMillis())
        when (result) {
            is Fetch.Err -> Outcome.Failed(result.rateLimited, result.noRelease)
            is Fetch.Ok -> pending(prefs, manual = true)?.let { Outcome.Found(it) } ?: Outcome.UpToDate
        }
    }

    private fun store(prefs: android.content.SharedPreferences, result: Fetch, now: Long) {
        val e = prefs.edit()
        when (result) {
            // A failure keeps the last answer: "up to date" must not come from a failed request.
            is Fetch.Err -> e.putLong("tried_at", now)
            is Fetch.Ok -> e.putLong("checked_at", now).putLong("tried_at", 0L)
                .putString("version", result.release?.version).putString("url", result.release?.pageUrl)
                .putString("notes", result.release?.notes).putString("apk", result.release?.apkUrl)
                .putString("apk_sha256", result.release?.apkSha256)
                .putLong("apk_bytes", result.release?.apkBytes ?: 0L)
                .putString("notes_history", result.release?.history)
                .putString("apk_transports", result.release?.let { UpdatePayloads.encode(it.transports) })
        }
        e.apply()
    }

    private fun fetch(repo: String, force: Boolean): Fetch = try {
        // Stable builds follow "latest", which never includes pre-releases. A beta build
        // reads the list: the newest beta, compared with [isNewer].
        val bust = if (force) "${if (isBeta) "&" else "?"}_=${System.currentTimeMillis()}" else ""
        val url = (if (isBeta) "https://api.github.com/repos/$repo/releases?per_page=10" else "https://api.github.com/repos/$repo/releases/latest") + bust
        val request = Request.Builder().url(url).header("Accept", "application/vnd.github+json")
            .apply { if (force) { header("Cache-Control", "no-cache, no-store, max-age=0"); header("Pragma", "no-cache") } }.build()
        http.newCall(request).execute().use { r ->
            if (!r.isSuccessful) return@use Fetch.Err(
                rateLimited = r.code == 429 || (r.code == 403 && r.header("x-ratelimit-remaining") == "0"),
                // "latest" answers 404 when there is no release at all, and for a private
                // repository too: both mean "nothing to install from here", not a network fault.
                noRelease = r.code == 404,
            )
            val text = r.body.string()
            val list = if (isBeta) org.json.JSONArray(text).let { a -> (0 until a.length()).map { a.getJSONObject(it) } } else listOf(JSONObject(text))
            // Betas and releases are two apps (different package names, one cannot update the
            // other): each one is offered its own channel only.
            Fetch.Ok(list.filter { !it.optBoolean("draft") && (!isBeta || it.optBoolean("prerelease")) }
                .map { releaseOf(it, isBeta, deviceAbis) }
                .reduceOrNull { best, next -> if (isNewer(next.version, best.version)) next else best })
        }
    } catch (e: Exception) { Fetch.Err(false) }

    /** The newer release last seen, dismissed or not (no request): what Settings > About shows. */
    fun known(context: Context): Release? =
        pending(context.getSharedPreferences("updates", Context.MODE_PRIVATE), true)

    /** The latest release known, if newer than this build and (unless [manual]) not dismissed. */
    private fun pending(prefs: android.content.SharedPreferences, manual: Boolean = false): Release? {
        val version = prefs.getString("version", null) ?: return null
        val url = prefs.getString("url", null) ?: return null
        if (!manual && prefs.getString("dismissed", null) == version) return null
        val apkUrl = prefs.getString("apk", null).orEmpty()
        val sha = prefs.getString("apk_sha256", null).orEmpty()
        val bytes = prefs.getLong("apk_bytes", 0L)
        return Release(version, url, prefs.getString("notes", null).orEmpty(), apkUrl, sha, bytes,
            prefs.getString("notes_history", null).orEmpty(),
            UpdatePayloads.restore(prefs.getString("apk_transports", null), apkUrl, bytes, sha, expectedRepo = BuildConfig.UPDATE_REPO),
        )
            .takeIf { isNewer(version, BuildConfig.VERSION_NAME) }
    }

    /** The size must belong to this device’s selected APK, not the first asset or the universal build. */
    internal fun releaseOf(json: JSONObject, beta: Boolean, abis: List<String>): Release {
        val rawUrl = apkAsset(json, beta, abis)
        val url = rawUrl.takeIf { candidate ->
            if (candidate.isEmpty()) return@takeIf true
            val parsed = okhttp3.HttpUrl.Companion.run { candidate.toHttpUrlOrNull() }
                ?: return@takeIf false
            parsed.isHttps && parsed.host == "github.com" && parsed.pathSegments.size >= 5 &&
                "${parsed.pathSegments[0]}/${parsed.pathSegments[1]}".equals(BuildConfig.UPDATE_REPO, ignoreCase = true)
        }.orEmpty()
        val bytes = assetAt(json, url)?.optLong("size", 0L) ?: 0L
        val sha = assetSha256(json, url)
        return Release(json.getString("tag_name").removePrefix("v"), json.getString("html_url"),
            cleanNotes(json.optString("body")), url, sha, bytes.coerceAtLeast(0L),
            if (beta) "" else ReleaseHistory.payload(json.optString("body")),
            UpdatePayloads.fromAssets(json.optJSONArray("assets"), url, bytes, sha, expectedRepo = BuildConfig.UPDATE_REPO),
        )
    }

    /** The APK names of each channel: the 3.x app, and the 2.x betas it still reads. */
    // 5.0.0 renamed the app: "V5-Sonnet" and "Sonnet-Beta" from here on, the old spellings kept so
    // a release published before the rename still updates.
    private const val STABLE_PREFIX = "V5-Sonnet"
    private const val BETA_PREFIX = "Sonnet-Beta"

    /**
     * Every name each channel's APKs have carried, newest first. "Spotless" is accepted ahead of a
     * future rename of the APKs, so that rename can never leave installed copies without updates.
     */
    private val STABLE_NAMES = listOf("Spotless", STABLE_PREFIX, "V3-Myspoti", "Myspoti")
    private val BETA_NAMES = listOf("Spotless-Beta", BETA_PREFIX, "Myspoti-Beta")

    /** Local test builds: never an update for an installed app. */
    private val LOCAL_BUILDS = listOf("myspoti-dev", "myspoti-automixlab", "sonnet-dev", "spotless-dev")

    /** The ABIs a release carries one APK for, and their names in it (as app/build.gradle.kts `collectApks`). */
    internal val RELEASE_ABIS = mapOf("arm64-v8a" to "ARMv8", "armeabi-v7a" to "ARMv7")

    /** The APK built for both ABIs. */
    private const val UNIVERSAL = "universal"

    /**
     * The release's APK download link for this app's channel and this phone.
     *
     * A release names its APKs after the tag, `Myspoti-<version>-ARMv8.apk`, `-ARMv7.apk`,
     * `-universal.apk` and `-TV.apk` (betas: `Myspoti-Beta-<version>-...`), or after the build's
     * versionName, `Myspoti-2.5.0-myspoti.1-ARMv8.apk`. The tag (`v2.5.0`) and the versionName
     * (`2.5.0-myspoti.1`) name the same release in different words, so the version in the middle
     * is not compared: what counts is the channel in front and the ABI at the end.
     *
     * The first of [abis] (the phone's, most preferred first) that has one wins, so a 64-bit phone
     * that also runs armeabi-v7a takes ARMv8, and the universal APK is the fallback when the
     * release has no split for this phone. 2.3.x and before used `myspoti-<beta|stable>-<version>-<abi>.apk`,
     * then one APK without an ABI, `myspoti-<beta|stable>-<version>.apk` or `myspoti-<version>.apk`;
     * those still update, matched by their exact name.
     *
     * Only this channel's APK: a release carrying both must not hand a phone the other channel's
     * build (a different package, it could not update this one), and a name that matches none
     * (or no APK for this phone's ABIs) gives no link.
     */
    internal fun apkAsset(release: JSONObject, beta: Boolean = isBeta, abis: List<String> = deviceAbis): String {
        val assets = release.optJSONArray("assets") ?: return ""
        val version = release.optString("tag_name").removePrefix("v")
        // The channel's own names first ("V5-Sonnet-5.0.0-ARMv8.apk"), then the older ones
        // ("Myspoti-2.5.0-ARMv8.apk"), so a release under either spelling is read.
        val names = if (beta) BETA_NAMES else STABLE_NAMES
        val channel = "myspoti-${if (beta) "beta" else "stable"}-$version"
        val byName = (0 until assets.length()).map { assets.getJSONObject(it) }
            .associateBy { it.optString("name").lowercase() }
        val ours = abis.filter { it in RELEASE_ABIS }
        val want = names.flatMap { n -> ours.map { "$n-$version-${RELEASE_ABIS.getValue(it)}.apk" } } +
            ours.map { "$channel-$it.apk" } +
            names.flatMap { n -> listOf("$n-$version-universal.apk") } +
            listOf("$channel-universal.apk", "$channel.apk", "myspoti-$version.apk")
        // The exact names first, then the same APKs named after another spelling of the version.
        val asset = want.firstNotNullOfOrNull { byName[it.lowercase()] }
            ?: (ours + UNIVERSAL).firstNotNullOfOrNull { wanted ->
                byName.values.firstOrNull { assetAbi(it.optString("name"), beta) == wanted }
            }
        return asset?.optString("browser_download_url").orEmpty()
    }

    /**
     * The SHA-256 GitHub reports for the asset at [url] ("digest": "sha256:..."), lowercase hex, or empty when the
     * release predates asset digests. The download is checked against it before it is installed.
     */
    internal fun assetSha256(release: JSONObject, url: String): String {
        val digest = assetAt(release, url)?.optString("digest").orEmpty()
        return digest.removePrefix("sha256:").lowercase().takeIf { digest.startsWith("sha256:") && it.length == 64 }.orEmpty()
    }

    private fun assetAt(release: JSONObject, url: String): JSONObject? {
        if (url.isEmpty()) return null
        val assets = release.optJSONArray("assets") ?: return null
        return (0 until assets.length()).asSequence().map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("browser_download_url") == url }
    }

    /**
     * The ABI a release asset carries, or null for another file, the other channel's build, the
     * TV APK (an APK for TVs, not for a phone) or an APK without an ABI (matched by exact name).
     */
    private fun assetAbi(name: String, beta: Boolean): String? {
        val lower = name.lowercase()
        if (!lower.endsWith(".apk") || LOCAL_BUILDS.any { lower.startsWith(it) }) return null
        // The beta names first: "spotless-beta-..." and "myspoti-beta-..." also start like a stable name.
        val isBeta = BETA_NAMES.any { lower.startsWith(it.lowercase() + "-") }
        val isStable = !isBeta && STABLE_NAMES.any { lower.startsWith(it.lowercase() + "-") }
        // The other channel's APK never updates this app (a different package).
        if (if (beta) !isBeta else !isStable) return null
        val stem = lower.removeSuffix(".apk")
        return when {
            stem.endsWith("-armv8") || stem.endsWith("-arm64-v8a") -> "arm64-v8a"
            stem.endsWith("-armv7") || stem.endsWith("-armeabi-v7a") -> "armeabi-v7a"
            stem.endsWith("-$UNIVERSAL") -> UNIVERSAL
            else -> null
        }
    }

    /** This phone's ABIs, most preferred first. */
    private val deviceAbis: List<String> get() = android.os.Build.SUPPORTED_ABIS.toList()

    fun dismiss(context: Context, release: Release) {
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).edit()
            .putString("dismissed", release.version).apply()
    }

    /**
     * The release description as plain lines for the update window: the CHANGELOG section,
     * without GitHub's generated part, Markdown emphasis or link syntax.
     */
    fun cleanNotes(body: String): String = body
        .substringBefore("**Full Changelog**").substringBefore("## What's Changed")
        .lines().map { it.trimEnd() }
        .filter { it.isNotBlank() }
        .joinToString("\n") { line ->
            line.replace("**", "").replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
                .replace(Regex("^(\\s*)[-*] "), "$1• ")
        }
        .trim()

    /** This build is a beta ("2.0.0-beta.1"). */
    val isBeta get() = BuildConfig.VERSION_NAME.contains("-beta")

    /**
     * "1.10.0" > "1.9.2". A release is newer than its betas ("2.0.0" > "2.0.0-beta.3"), and
     * betas compare by number ("2.0.0-beta.2" > "2.0.0-beta.1").
     *
     * A release tag and a build's versionName can name the same release in different words
     * ("v2.5.0" and "2.5.0-myspoti.1"): a suffix that is not "-beta" belongs to that release, so
     * the two are equal and neither offers the other. Without this the app would offer an update
     * to the version it is already running.
     */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate); val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        // Same version number: a release outranks its betas, then the higher beta wins. Two
        // different non-beta suffixes of one number ("2.5.0" and "2.5.0-myspoti.1") are the same
        // release, not an update of one another.
        fun rank(v: String) = if (!v.contains("-beta")) Int.MAX_VALUE else Regex("(\\d+)$").find(v)?.value?.toIntOrNull() ?: 0
        return rank(candidate) > rank(current)
    }
}
