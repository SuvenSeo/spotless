package com.music.spotui.data.ask

import com.music.spotui.data.api.ScreenCache
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.offline.OfflineLyrics
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.writeTextSafely
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The song index behind "Ask your library": every song the app already keeps on the phone, once,
 * with the words it can be described by — title, artists, album, year, length, plays counted here,
 * the last listen, and the lyrics kept on disk. Nothing here asks the network: a question is
 * answered from what is already on the phone, which is what makes it work offline.
 *
 * The index is built off the main thread when the screen opens (or in the background at startup),
 * reports its progress as [status], and is written to a file so the next launch reads it back
 * before rebuilding. See [AskIndexBuilder] for the folding and [AskRanking] for the search.
 */
object AskLibrary {
    private const val VERSION = 2
    private const val FILE = "ask_library_index.json"
    /** A cache older than this is rebuilt on the next open, even when nothing else changed. */
    private const val STALE_MS = 6 * 3_600_000L
    private const val MAX_LYRICS_FILES = 400

    enum class Phase { IDLE, READING, PLAYLISTS, LYRICS, READY, FAILED }

    data class Status(
        val phase: Phase = Phase.IDLE,
        val done: Int = 0,
        val total: Int = 0,
        val songs: Int = 0,
        val lyrics: Int = 0,
        val fromCache: Boolean = false,
        val error: String? = null,
    ) {
        val running: Boolean get() = phase == Phase.READING || phase == Phase.PLAYLISTS || phase == Phase.LYRICS
        val progress: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var revision = 0L
    private var buildJob: Job? = null
    @Volatile private var lastFingerprint: String? = null
    @Volatile private var builtAt = 0L

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private val _tracks = MutableStateFlow<List<AskTrack>>(emptyList())
    val tracks: StateFlow<List<AskTrack>> = _tracks

    /** Never let an old search, progress event or cached answer repopulate a new login. */
    @Synchronized internal fun clearSession() {
        revision++
        buildJob?.cancel()
        buildJob = null
        lastFingerprint = null
        builtAt = 0
        _tracks.value = emptyList()
        _status.value = Status()
    }

    private data class Build(val session: Long, val revision: Long, val target: File)

    @Synchronized private fun publish(build: Build, change: () -> Unit) {
        if (build.revision != revision || build.session != LibraryIndex.session) throw CancellationException()
        change()
    }

    @Synchronized fun ensureBuilt(force: Boolean = false) {
        val token = LibraryIndex.ready.value ?: return
        val dir = LibraryIndex.directory(token) ?: return
        if (buildJob?.isActive == true && !force) return
        buildJob?.cancel()
        val build = Build(token, ++revision, File(dir, FILE))
        buildJob = scope.launch { runBuild(build, force) }
    }

    /** Discard a long-running ranking if the account changed while it was computing. */
    fun search(text: String, limit: Int = AskRanking.DEFAULT_LIMIT): List<AskTrack> {
        val token = LibraryIndex.ready.value ?: return emptyList()
        val current = LibraryIndex.items.value
        val searchable = _tracks.value.map { it.withCurrentPlays(current[it.uri]) }
        val answer = AskRanking.answer(searchable, AskParser.parse(text.trim()), limit)
        return if (token == LibraryIndex.session) answer else emptyList()
    }

    /** The parsed form of [text], for the line under the field that says what was understood. */
    fun parse(text: String): AskQuery = AskParser.parse(text.trim())

    // ── Build ──

    private fun runBuild(build: Build, force: Boolean) {
        val target = build.target
        val started = System.currentTimeMillis()
        try {
            if (!force && _tracks.value.isEmpty()) {
                readCache(target)?.let { cached ->
                    publish(build) {
                        _tracks.value = cached.tracks
                        lastFingerprint = cached.fingerprint
                        builtAt = cached.builtAt
                        _status.value = Status(Phase.READY, songs = cached.tracks.size, fromCache = true)
                    }
                }
            }
            val fp = fingerprint()
            if (!force && _tracks.value.isNotEmpty() && fp == lastFingerprint && started - builtAt < STALE_MS && builtAt != 0L) {
                publish(build) { _status.value = _status.value.copy(phase = Phase.READY, fromCache = true) }
                return
            }

            publish(build) { _status.value = Status(Phase.READING) }
            val songs = ArrayList<SongsModel>(512)
            ScreenCache.liked.read()?.let { songs += it }
            val rows = LibraryIndex.items.value.values

            val pages = ScreenCache.savedPages()
            val seen = HashSet<String>(pages.size)
            publish(build) { _status.value = Status(Phase.PLAYLISTS, done = 0, total = pages.size, songs = songs.size) }
            pages.forEachIndexed { i, page ->
                if (!seen.add(page.id)) return@forEachIndexed
                runCatching {
                    val saved = if (page.offline) ScreenCache.offlinePage(page.id).read() else ScreenCache.page(page.id).read()
                    saved?.tracks?.let { songs += it }
                }
                if (i % 4 == 3) publish(build) { _status.value = _status.value.copy(done = i + 1, songs = songs.size) }
            }

            val albumYears = HashMap<String, Int>(64)
            ScreenCache.savedAlbumPages().forEach { page ->
                runCatching {
                    val saved = ScreenCache.albumPage(page.id).read() ?: return@runCatching
                    val year = Regex("\\b(?:19|20)\\d{2}\\b").find(saved.metaLine)?.value?.toIntOrNull() ?: return@runCatching
                    val key = AskText.fold(saved.name)
                    if (key.isNotBlank() && year > 0) albumYears[key] = year
                }
            }

            val lyrics = readLyrics(build)
            publish(build) { _status.value = Status(Phase.LYRICS, done = lyrics.done, total = lyrics.total, songs = songs.size) }
            val tracks = AskIndexBuilder.build(songs, rows, lyrics.lines, albumYears).map { it.withCurrentPlays(null) }
            val completed = System.currentTimeMillis()
            val indexed = tracks.count { it.lyrics.isNotEmpty() }
            publish(build) {
                _tracks.value = tracks
                lastFingerprint = fp
                builtAt = completed
                _status.value = Status(
                    Phase.READY, done = lyrics.total, total = lyrics.total,
                    songs = tracks.size, lyrics = indexed,
                )
            }
            writeCache(target, fp, tracks, completed)
            android.util.Log.d("AskLibrary", "${tracks.size} songs indexed in ${System.currentTimeMillis() - started} ms")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Exception) {
            publish(build) { _status.value = Status(Phase.FAILED, songs = _tracks.value.size, error = t.javaClass.simpleName) }
        }
    }

    private class LyricsRead(val lines: Map<String, List<String>>, val done: Int, val total: Int)

    /**
     * The lyrics the app kept: the resolver's disk cache (files/lyrics_cache2, keyed by track id or
     * "title|artist") and the ones kept with downloaded songs.
     */
    private fun readLyrics(build: Build): LyricsRead {
        val out = HashMap<String, List<String>>(512)
        val dir = runCatching { File(com.music.spotui.di.Graph.app.filesDir, LYRICS_DIR) }.getOrNull()
        val files = runCatching { dir?.listFiles { f -> f.isFile && f.name.endsWith(".json") } }.getOrNull().orEmpty()
            .sortedByDescending { it.lastModified() }
            .take(MAX_LYRICS_FILES)
        var done = 0
        for (f in files) {
            runCatching {
                val o = JSONObject(f.readText())
                val key = o.optString("key")
                if (key.isBlank()) return@runCatching
                val lines = linesOf(o.optJSONArray("lines"))
                if (lines.isNotEmpty()) out[AskText.fold(key)] = lines
            }
            done++
            if (done % 10 == 0) publish(build) { _status.value = _status.value.copy(phase = Phase.LYRICS, done = done, total = files.size) }
        }
        // Lyrics kept with downloaded songs, keyed by track id.
        runCatching {
            if (!com.music.spotui.data.offline.OfflineAccounts.ownedBy(com.music.spotui.di.Graph.app, build.target.parentFile!!.name)) return@runCatching
            OfflineStore.list().forEach { t ->
                if (t.isEpisode || !OfflineLyrics.isKept(t.trackId)) return@forEach
                OfflineLyrics.read(t.trackId)?.let { text ->
                    val lines = linesOf(JSONObject(text).optJSONArray("lines"))
                    if (lines.isNotEmpty()) out[AskText.fold(t.trackId)] = lines
                }
            }
        }
        return LyricsRead(out, done, files.size)
    }

    private fun linesOf(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val out = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val line = runCatching { array.getJSONObject(i).optString("x") }.getOrNull()
            if (!line.isNullOrBlank()) out += line
        }
        return out
    }

    private fun fingerprint(): String {
        val app = com.music.spotui.di.Graph.app
        val cacheDir = ScreenCache.currentDirectory() ?: throw CancellationException()
        val pages = runCatching { cacheDir.listFiles { f -> f.name.endsWith(".json") } }.getOrNull().orEmpty()
        val newest = pages.maxOfOrNull { it.lastModified() } ?: 0L
        val lyrics = runCatching {
            File(app.filesDir, LYRICS_DIR).listFiles { f -> f.name.endsWith(".json") }?.size ?: 0
        }.getOrDefault(0)
        return "${pages.size}:${newest}:${lyrics}:${LibraryIndex.items.value.size}"
    }

    // ── Storage ──

    private data class Cached(val tracks: List<AskTrack>, val fingerprint: String?, val builtAt: Long)
    private fun readCache(target: File): Cached? = runCatching {
        if (!target.exists()) return null
        val o = JSONObject(target.readText())
        if (o.optInt("v") != VERSION) return null
        val fp = o.optString("fp").ifBlank { null }
        val at = o.optLong("at")
        val array = o.getJSONArray("tracks")
        val tracks = List(array.length()) { i ->
            val t = array.getJSONObject(i)
            AskTrack(
                uri = t.getString("uri"), trackId = t.optString("id"), title = t.optString("t"),
                artists = strings(t.optJSONArray("a")), album = t.optString("al"), albumId = t.optString("aid"),
                durationMs = t.optLong("d"), year = t.optInt("y"), addedAt = t.optString("at2"),
                coverUri = t.optString("c"), explicit = t.optBoolean("x"), playable = t.optBoolean("p", true),
                lyrics = strings(t.optJSONArray("l")),
            )
        }
        Cached(tracks, fp, at)
    }.onFailure { android.util.Log.w("AskLibrary", "unreadable index: ${it.javaClass.simpleName}") }.getOrNull()

    private fun writeCache(target: File, fp: String, tracks: List<AskTrack>, at: Long) {
        runCatching {
            val rows = JSONArray()
            for (t in tracks) {
                rows.put(JSONObject().apply {
                    put("uri", t.uri).put("id", t.trackId).put("t", t.title)
                    put("a", JSONArray(t.artists)).put("al", t.album).put("aid", t.albumId)
                    put("d", t.durationMs).put("y", t.year).put("at2", t.addedAt)
                    put("c", t.coverUri).put("x", t.explicit).put("p", t.playable)
                    if (t.lyrics.isNotEmpty()) put("l", JSONArray(t.lyrics))
                })
            }
            val root = JSONObject().put("v", VERSION).put("at", at).put("fp", fp).put("tracks", rows)
            writeTextSafely(target, root.toString())
        }.onFailure { android.util.Log.w("AskLibrary", "index not saved: ${it.message}") }
    }

    private fun strings(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).mapNotNull { runCatching { a.getString(it) }.getOrNull() }

    /** Where [LyricsApi] keeps the lyrics it resolved (see its LyricsDisk). */
    private const val LYRICS_DIR = "lyrics_cache2"
}
