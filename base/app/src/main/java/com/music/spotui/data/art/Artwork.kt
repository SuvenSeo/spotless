package com.music.spotui.data.art

import android.os.SystemClock
import android.util.Log
import com.music.spotui.data.DataSaver
import com.music.spotui.data.writeTextSafely
import com.music.spotui.di.Graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.net.URLEncoder

/** [a] and [b] as the same name: case, accents, punctuation and spacing do not count. */
private fun same(a: String, b: String): Boolean {
    val left = normalized(a)
    return left.isNotBlank() && left == normalized(b)
}

/**
 * Whether [theirs] (Apple's or Deezer's credit line) is [ours]: equal, or the credited artist on
 * our side - the first of "A, B & C" - named in theirs.
 */
private fun artistMatches(theirs: String, ours: String): Boolean {
    if (same(theirs, ours)) return true
    val primary = normalized(ours.substringBefore(','))
    return primary.isNotBlank() && theirs.split(creditSeparators).any { normalized(it) == primary }
}

/**
 * A catalogue name reduced to what identifies it: no case, accents or punctuation. "(Explicit)"
 * and "(Clean)" name the same artwork and come off; "(Deluxe)", "(Remix)" and the like often do
 * not, and stay on so the two albums do not match.
 */
private val creditSeparators = Regex("""\s*,\s*|\s+(?:&|and|feat\.?|ft\.?)\s+""", RegexOption.IGNORE_CASE)
private val latinAccents = Regex("(?<=[A-Za-z])\\p{M}+")
private val wordSeparators = Regex("[^\\p{L}\\p{M}\\p{N}]+")
private val contentTag = Regex(" (explicit|clean)$")
private val appleReleaseSuffix = Regex("\\s+[-–—]\\s+(single|ep)$", RegexOption.IGNORE_CASE)

private fun normalized(name: String): String = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
    .replace(latinAccents, "")
    .lowercase(java.util.Locale.ROOT)
    .replace(wordSeparators, " ")
    .trim()
    .replace(contentTag, "")

// iTunes appends a release-type label; do not remove edition/remix words or a bare title suffix.
private fun releaseKey(name: String): String = normalized(name.trim().replace(appleReleaseSuffix, ""))
private fun sameRelease(a: String, b: String): Boolean {
    val key = releaseKey(a)
    return key.isNotBlank() && key == releaseKey(b)
}

/**
 * The sleeve, at the largest size anyone publishes for that recording.
 *
 * Spotify's own image list stops at 640 px - its CDN holds 64, 300 and 640 of one image id and
 * nothing above (measured) - which on a 1080 px screen drawn taller than 2000 px is an upscale
 * that shows. Apple's catalogue serves the same album at up to 3000-4000 px, Deezer's up to 1920,
 * and the Cover Art Archive whatever was scanned into it; so a song's cover is looked up once, by
 * recording, and the biggest one kept.
 *
 * Enlarge the art of the same release, never substitute another sleeve for the same recording.
 * An ISRC confirms the recording, not the release. A wrong cover is worse than a soft one, so a lookup
 * that is not sure finds nothing and the cover the app already had stays.
 */
object Artwork {
    private const val TAG = "Artwork"

    /**
     * The size every list, queue, widget and the lock screen asks for. Spotify's own ceiling is
     * 640, so this loses nothing against the worst case and turns an Apple master into a
     * ~20 KB request.
     */
    const val LIST_PX = 640

    /** One recording to find a sleeve for. */
    data class Lookup(val id: String, val title: String, val artist: String, val album: String) {
        /** What a result is kept under: the track, else the three names as they are written. */
        val key: String
            get() = if (id.isNotBlank()) "t:$id|${releaseKey(album)}"
            else "n:" + normalized(title) + "|" + normalized(artist) + "|" + releaseKey(album)
    }

    /** [lookup] for a song, or null when there is too little to look it up by. */
    fun lookup(id: String, title: String, artist: String, album: String): Lookup? {
        val name = title.trim()
        if (normalized(name).isBlank() || normalized(artist).isBlank() || releaseKey(album).isBlank()) return null
        return Lookup(id.trim(), name, artist.trim(), album.trim())
    }

    /**
     * Whether a catalogue row is this recording: its title and album as written, and our artist
     * named in its credit line. The one rule every lookup goes through, so a remix single or a
     * same-named song by someone else can never stand in for the track.
     */
    fun matches(lookup: Lookup, title: String, artist: String, album: String): Boolean =
        same(title, lookup.title) && sameRelease(album, lookup.album) && artistMatches(artist, lookup.artist)

    internal fun matchesIsrcRelease(lookup: Lookup, title: String, album: String, expectedIsrc: String, actualIsrc: String): Boolean =
        expectedIsrc.isNotBlank() && expectedIsrc.equals(actualIsrc, ignoreCase = true) &&
            same(title, lookup.title) && sameRelease(album, lookup.album)

    internal fun canEnhance(url: String): Boolean = url.isBlank() ||
        url.startsWith("https://i.scdn.co/image/") || url.startsWith("spotify:image:") ||
        spotifyCoverHost.matches(url)

    private val spotifyCoverHost = Regex("""https://[a-z0-9-]+\.spotifycdn\.com/image/.+""")

    /** The sleeve to draw now: a display-sized cover or the one found for [lookup] before. */
    fun cover(lookup: Lookup?, url: String): String =
        displayUrl(lookup?.key?.takeIf { canEnhance(url) }?.let(cache::get)?.takeIf(String::isNotBlank) ?: url)

    // ── The biggest size of a url ──

    // Apple names the size in the path and answers the master whatever is asked for, up to 10000
    // (11000 is refused as an invalid parameter); Deezer's CDN refuses to go above 1920 (403 at
    // 1921); the Cover Art Archive keeps the original upload beside its -250/-500/-1200 copies.
    private val APPLE_SIZE = Regex("/\\d+x\\d+bb\\.(jpg|jpeg|png)$", RegexOption.IGNORE_CASE)
    private val DEEZER_SIZE = Regex("/\\d+x\\d+-000000-80-0-0\\.jpg$")
    private val ARCHIVE_THUMB = Regex("-\\d+\\.jpg$")
    private const val APPLE_FULL = "/10000x10000bb.jpg"
    // Match the Immersive sleeve decode cap instead of downloading an Apple catalogue master
    // to immediately downsample it. Keep the master URL for the candidate-size probe only.
    private const val APPLE_PLAYER = "/2048x2048bb.jpg"
    private const val DEEZER_FULL = "/1920x1920-000000-80-0-0.jpg"

    /**
     * [url] at the biggest size its CDN serves: Spotify's 640 px cover, Apple's master (the path
     * asks for more than exists and the server gives what the label uploaded), Deezer's 1920, the
     * Cover Art Archive's original. Anything else, a file of the device included, as it is.
     */
    fun larger(url: String): String {
        if (url.isBlank()) return url
        val spotify = app.myspoti.host.android.Covers.large(url)
        if (spotify != url) return spotify
        return when {
            url.contains("mzstatic.com/image/thumb/") -> url.replace(APPLE_SIZE, APPLE_FULL)
            url.contains("dzcdn.net/images/cover/") -> url.replace(DEEZER_SIZE, DEEZER_FULL)
            url.contains("coverartarchive.org/") -> archiveThumbnail(url.replace(ARCHIVE_THUMB, ".jpg"), 1200, frontOnly = true)
            else -> url
        }
    }

    /** Apple artwork at the player decode size; the other providers retain their supported tier. */
    internal fun displayUrl(url: String): String {
        val source = larger(url)
        return if (source.contains("mzstatic.com/image/thumb/")) source.replace(APPLE_SIZE, APPLE_PLAYER)
            else source
    }

    /**
     * [url] at [px] on the same CDNs [larger] knows: the size the *lists* should ask for.
     *
     * A row, a queue line, a widget and the lock screen draw the same URL as the player, and
     * [larger] would hand them the master (up to 10000 px, 1-3 MB for an mzstatic file) where
     * 640 is already more than a 72 dp thumbnail or a 160 px widget can show. Glide downsamples
     * the decode either way; what this saves is the download, the JPEG decode and the disk
     * cache, which at master sizes holds a hundred covers instead of thousands.
     */
    fun thumb(url: String, px: Int): String {
        if (url.isBlank()) return url
        return when {
            url.contains("mzstatic.com/image/thumb/") -> url.replace(APPLE_SIZE, "/${px}x${px}bb.jpg")
            url.contains("dzcdn.net/images/cover/") -> url.replace(DEEZER_SIZE, "/${px}x${px}-000000-80-0-0.jpg")
            url.contains("coverartarchive.org/") -> archiveThumbnail(url, px)
            else -> url
        }
    }

    // ── The lookup, once per track ──

    /**
     * Find the best candidate once per recording, deliver its size for the player. A second
     * surface requesting the same recording follows the in-flight result without new network work.
     */
    suspend fun resolve(lookup: Lookup, from: String): String? {
        if (!canEnhance(from)) return null
        cache.awaitLoaded()
        val key = lookup.key
        cache.get(key)?.let { return it.takeIf(String::isNotBlank)?.let(::displayUrl) }
        if (DataSaver.active || recentMiss(key)) return null
        return try {
            flights.resolve(key) fetch@ {
                // The previous lookup may have completed since the first cache read.
                cache.get(key)?.let { return@fetch it.takeIf(String::isNotBlank) }
                if (DataSaver.active) return@fetch null
                if (recentMiss(key)) return@fetch null
                val started = SystemClock.elapsedRealtime()
                var acquired = false
                val found = try {
                    withTimeoutOrNull(BUDGET_MS) {
                        lookups.acquire()
                        acquired = true
                    } ?: return@fetch null
                    val left = BUDGET_MS - (SystemClock.elapsedRealtime() - started)
                    if (left <= 0 || DataSaver.active) return@fetch null
                    search(lookup, left)
                } finally {
                    if (acquired) lookups.release()
                }
                if (found == null) rememberMiss(key) else cache.remember(key, found)
                if (found == null) Log.d(TAG, "${lookup.title}: no bigger art than ${displayUrl(from)}")
                else Log.d(TAG, "${lookup.title}: art ${displayUrl(found)}")
                found
            }?.let(::displayUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "${lookup.title}: art lookup failed: $e")
            null
        }
    }

    /**
     * Parallel, same-release lookups. Compare the image headers, not providers' advertised sizes.
     * A slow lane may miss the deadline but cannot erase a better cover we've already measured.
     */
    private suspend fun search(lookup: Lookup, remainingMs: Long): String? = supervisorScope {
        val isrc = async { withTimeoutOrNull(ISRC_WAIT_MS) { lookupOrNull { isrcOf(lookup) } } }
        suspend fun measure(index: Int, url: String?): CoverCandidate? =
            url?.let { imageEdge(it)?.let { edge -> CoverCandidate(url, edge, index) } }
        try {
            compareCoverSources(remainingMs, Dispatchers.IO, listOf(
                { measure(0, apple(lookup)) },
                { measure(1, isrc.await()?.let { deezerByIsrc(lookup, it) }) },
                { measure(2, deezerByName(lookup)) },
                { isrc.await()?.let { coverArtArchive(it, lookup.album) } },
            ))?.url
        } finally {
            isrc.cancel()
        }
    }

    private suspend fun <T> lookupOrNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Spotify's ISRC for the track (one request through the Web Player's metadata), when it knows one. */
    private suspend fun isrcOf(lookup: Lookup): String? {
        if (lookup.id.isBlank()) return null
        return runCatching {
            app.myspoti.host.android.MyspotiRuntime.api.catalog.isrc("spotify:track:${lookup.id}")
        }.getOrNull()?.takeIf { it.isNotBlank() }?.uppercase()
    }

    // ── Apple (the iTunes catalogue: the art the Music app itself shows) ──

    /**
     * The song of exactly this title, artist and album, at the master size. Apple's search is
     * loose ("Blinding Lights" finds the remix single first), so every name has to match.
     */
    private suspend fun apple(lookup: Lookup): String? {
        if (lookup.album.isBlank()) return null
        val term = URLEncoder.encode("${lookup.artist} ${lookup.title}", "UTF-8")
        val hits = getJson("https://itunes.apple.com/search?term=$term&entity=song&limit=15")
            ?.optJSONArray("results") ?: return null
        for (i in 0 until hits.length()) {
            val row = hits.optJSONObject(i) ?: continue
            val title = row.optString("trackName")
            val album = row.optString("collectionName")
            if (!matches(lookup, title, row.optString("artistName"), album)) continue
            val art = row.optString("artworkUrl100")
            if (art.isNotBlank()) return larger(art)
        }
        return null
    }

    // ── Deezer (by ISRC, which names the recording exactly, else by its names) ──

    private suspend fun deezerByIsrc(lookup: Lookup, isrc: String): String? {
        val o = getJson("https://api.deezer.com/track/isrc:$isrc") ?: return null
        val release = o.optJSONObject("album") ?: return null
        // The same recording can appear on many releases (e.g. Happier and 4 ALL AGES).
        if (!matchesIsrcRelease(lookup, o.optString("title"), release.optString("title"), isrc, o.optString("isrc"))) return null
        return deezerCover(release)
    }

    private suspend fun deezerByName(lookup: Lookup): String? {
        if (lookup.album.isBlank()) return null
        val query = URLEncoder.encode("${lookup.artist} ${lookup.title}", "UTF-8")
        val hits = getJson("https://api.deezer.com/search?q=$query&limit=15")?.optJSONArray("data") ?: return null
        for (i in 0 until hits.length()) {
            val row = hits.optJSONObject(i) ?: continue
            val album = row.optJSONObject("album") ?: continue
            val artist = row.optJSONObject("artist")?.optString("name").orEmpty()
            if (!matches(lookup, row.optString("title"), artist, album.optString("title"))) continue
            deezerCover(album)?.let { return it }
        }
        return null
    }

    /** [album]'s cover at the largest size Deezer's CDN serves for it. */
    private fun deezerCover(album: JSONObject?): String? {
        album ?: return null
        val md5 = album.optString("md5_image")
        if (md5.isNotBlank()) return "https://cdn-images.dzcdn.net/images/cover/$md5$DEEZER_FULL"
        return album.optString("cover_xl").takeIf { it.isNotBlank() }?.let(::larger)
    }

    // ── Cover Art Archive (MusicBrainz's front scans: last, as users make them and sizes vary) ──

    /**
     * The front scan of the release this ISRC plays on - of the release titled [album] when there
     * is one - but only when the file behind it really is a large cover: a release with no art, or
     * a 250 px photo of a jewel case, must not replace a cover the app already has.
     */
    private val musicBrainzGate = Mutex()
    private var lastMusicBrainzQuery = -1000L

    private suspend fun coverArtArchive(isrc: String, album: String): CoverCandidate? {
        val hits = musicBrainzGate.withLock {
            val wait = 1000L - (SystemClock.elapsedRealtime() - lastMusicBrainzQuery)
            if (wait > 0) delay(wait)
            lastMusicBrainzQuery = SystemClock.elapsedRealtime()
            getJson("https://musicbrainz.org/ws/2/recording/?query=isrc:$isrc&fmt=json&limit=3")
        }?.optJSONArray("recordings") ?: return null
        for (i in 0 until hits.length()) {
            val releases = hits.optJSONObject(i)?.optJSONArray("releases") ?: continue
            val found = (0 until releases.length()).mapNotNull { releases.optJSONObject(it) }
            val pick = found.firstOrNull { sameRelease(it.optString("title"), album) } ?: continue
            val mbid = pick.optString("id")
            if (mbid.isBlank()) continue
            val url = "https://coverartarchive.org/release/$mbid/front-1200"
            val edge = imageEdge(url)
            if (edge != null && edge >= 800) return CoverCandidate(url, edge, 3)
        }
        return null
    }

    // ── The size a url really has ──

    /** A small partial read identifies the actual image, not the size in the URL. */
    private suspend fun imageEdge(url: String): Int? =
        getBytes(url, 16 * 1024, ranged = true)?.let(::coverShortEdge)

    // ── The cache: one answer per track, kept on disk ──

    /** How long a lookup may take in all: what is not found by then leaves the cover the app has. */
    private const val BUDGET_MS = 6_000L
    /** How long the ISRC read may take before the lookups that need it go on without it. */
    private const val ISRC_WAIT_MS = 2_500L
    /** Lookups in flight at once: a screenful of sleeves must not starve the screen's own calls. */
    private val lookups = Semaphore(3)

    // Old entries could hold compilation art by ISRC alone. Never read them under the new policy.
    private const val FILE = "artwork_release_v3.json"
    // A timeout or server failure is not a permanent verdict. Throttle repeated misses only
    // in memory; after a few minutes (or a restart) the player's fallback can be improved.
    private const val MISS_RETRY_MS = 3 * 60 * 1000L
    private val misses = android.util.LruCache<String, Long>(256)
    private fun recentMiss(key: String): Boolean =
        misses.get(key)?.let { SystemClock.elapsedRealtime() - it < MISS_RETRY_MS } ?: false
    private fun rememberMiss(key: String) { misses.put(key, SystemClock.elapsedRealtime()) }
    /** Tracks remembered before the least recently used are dropped: ~90 bytes each, under 1 MB. */
    private const val MAX_ENTRIES = 2000
    private val flights = ArtworkLookupFlights()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val file: File by lazy { File(Graph.app.filesDir, FILE) }
    private val cache = ArtworkLookupCache(MAX_ENTRIES, io, read = {
        runCatching {
            if (!file.exists()) emptyMap() else {
                val stored = JSONObject(file.readText())
                buildMap { stored.keys().forEach { put(it, stored.optString(it)) } }
            }
        }.onFailure { Log.d(TAG, "artwork cache unreadable: $it") }.getOrDefault(emptyMap())
    }, write = { snapshot ->
        runCatching {
            val stored = JSONObject()
            snapshot.forEach { (key, value) -> stored.put(key, value) }
            writeTextSafely(file, stored.toString(), sync = false)
        }.onFailure { Log.d(TAG, "artwork cache could not save: $it") }
    })

    /** First frame can use the base cover; the suspending resolver waits for the disk cache. */
    fun warm() = cache.warm()

    // ── HTTP ──

    private suspend fun getJson(spec: String): JSONObject? {
        val body = getBytes(spec, 256 * 1024) ?: return null
        return runCatching { JSONObject(String(body, Charsets.UTF_8)) }.getOrNull()
    }

    private val http by lazy {
        app.myspoti.host.android.SharedHttp.base.newBuilder()
            .connectTimeout(2300L, TimeUnit.MILLISECONDS)
            .readTimeout(2700L, TimeUnit.MILLISECONDS)
            .callTimeout(BUDGET_MS, TimeUnit.MILLISECONDS)
            .addInterceptor(DataSaver.interceptor)
            .build()
    }

    /** Bounded, cancellable header reads. A CDN ignoring Range never causes a full cover download. */
    private suspend fun getBytes(spec: String, limit: Int, ranged: Boolean = false): ByteArray? {
        DataSaver.check()
        val request = Request.Builder().url(spec).header("User-Agent", UA)
            .apply { if (ranged) header("Range", "bytes=0-${limit - 1}") }.build()
        val call = http.newCall(request)
        return awaitCoverBytes(call::cancel) { finish ->
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = finish(null)

                override fun onResponse(call: Call, response: Response) {
                    val bytes = runCatching {
                        response.use {
                            if (!it.isSuccessful || call.isCanceled() || DataSaver.active) return@use null
                            val input = it.body.byteStream()
                            val buffer = ByteArray(limit)
                            var read = 0
                            while (read < limit) {
                                if (call.isCanceled() || DataSaver.active) return@use null
                                val n = input.read(buffer, read, limit - read)
                                if (n <= 0) break
                                read += n
                            }
                            buffer.copyOf(read)
                        }
                    }.getOrNull()
                    finish(bytes)
                }
            })
        }
    }

    private const val UA = "Spotless/1.0 (https://github.com/SuvenSeo/spotless)"
}
