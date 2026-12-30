package com.music.spotui.data.offline

import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.data.index.LibraryIndex
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A playlist, album or Liked Songs the user downloaded as a whole. */
data class OfflineCollection(
    val uri: String,
    val type: String,
    val name: String,
    val trackIds: Set<String>,
    val syncedAt: Long,
    /** The quality chosen when the list was first downloaded; its new songs follow it. */
    val quality: String = "",
)

/**
 * Lists downloaded as a whole stay in step with Spotify, like the official app: songs
 * added to them are downloaded, songs that left them (a Blend renewed, a song removed)
 * are deleted. A file stays on the phone as long as a downloaded list holds it or it was
 * downloaded on its own (from a song's menu).
 */
object OfflineCollections {
    private const val TAG = "OfflineLists"
    private const val SYNC_EVERY_MS = 6 * 3_600_000L
    private lateinit var file: File
    private val lock = Any()
    // A refresh that fails (no network, a page that cannot be read) is logged, never a crash of the app.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.w(TAG, "refresh failed: ${e.javaClass.simpleName}: ${e.message}") })

    val collections: SnapshotStateMap<String, OfflineCollection> = mutableStateMapOf()
    /** Songs downloaded on their own, kept whatever the lists do. */
    private val singles = HashSet<String>()

    fun init(context: Context) {
        if (::file.isInitialized) return
        file = File(context.filesDir, "offline/collections.json")
        // Songs downloaded before lists existed belong to nothing: they stay until a list
        // that held them is downloaded again and drops them (e.g. a renewed Blend).
        // The file is read off the main thread: the lists land a moment later, and a change made
        // before then waits for the read ([ensureLoaded]) so none is written over a file not read yet.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { ensureLoaded() }
    }

    /** The lists file was read ([init]'s background read, or [reopen]). */
    @Volatile private var loaded = false

    /** Held while the file is read, so [reopen]'s and the launch's reads never run into each other. */
    private val loadLock = Any()

    /** The writes, one at a time and in the order they were asked for (see [save]). */
    private val writes = OfflineWrites("offline-lists")

    /** Every write asked of [writes] so far has been made. */
    private fun drain() = writes.drain()

    /** A write still on its way is made before the downloads folder goes to another account (see OfflineAccounts). */
    internal fun flushWrites() = drain()

    /** Reads the lists if that has not happened yet. Blocks its caller, which is never the main thread. */
    private fun ensureLoaded() {
        synchronized(loadLock) {
            if (loaded) return
            // A write still on its way is newer than the file: it is made before the file is read.
            drain()
            loaded = true
            runCatching { read(file.readText()) }
        }
    }

    /** Reads the downloaded lists again on IO: another account's downloads were put in place. */
    fun reopen() {
        // A write still on its way is the account that left: it is made before the file is read again,
        // or this account's lists would be read over by it.
        drain()
        // Waits for a launch read still in flight before clearing the old account's data.
        synchronized(loadLock) {
            synchronized(lock) { collections.clear(); singles.clear() }
            loaded = true
            runCatching { read(file.readText()) }
        }
    }

    /** Hide the previous profile shelf without saving or deleting its collection file. */
    internal fun hideUnconfirmedShelf() = synchronized(loadLock) {
        synchronized(lock) { collections.clear(); singles.clear() }
        loaded = true
    }

    fun isDownloaded(uri: String) = !OfflineStore.awaitingOwner && collections.containsKey(uri)

    /** A song still has a reason to stay on the phone. */
    fun isKept(trackId: String): Boolean = synchronized(lock) { trackId in singles } ||
        collections.values.any { trackId in it.trackIds }

    /** What the toast says when [trackId] stays on the phone: the downloaded lists (albums, playlists, Liked Songs) that hold it. */
    fun keptMessage(context: Context, trackId: String): String {
        val names = collections.values.filter { trackId in it.trackIds }.mapNotNull { it.name.takeIf(String::isNotBlank) }
        if (names.isEmpty()) return context.getString(app.myspoti.engine.R.string.download_kept_by_list)
        return context.getString(app.myspoti.engine.R.string.download_kept_by_named, names.take(3).joinToString(", ") + if (names.size > 3) "…" else "")
    }

    @Volatile private var wifiPending = false

    /** Automatic downloads were held back for Wi-Fi: the next Wi-Fi brings every list up to date. */
    fun waitForWifi() { wifiPending = true }

    /** The phone is on Wi-Fi (or another unmetered network) again. */
    fun onUnmetered(context: Context) {
        if (!wifiPending) return
        wifiPending = false
        refreshAll(context, force = true)
    }

    /** Download a song on its own. */
    fun downloadSong(song: SongsModel, quality: com.music.spotui.data.preferences.DownloadQuality? = null) {
        if (OfflineStore.awaitingOwner) return
        ensureLoaded()
        // Episodes have no track id and their own downloader (PodcastDownloader): sending one
        // here would only be dropped, or worse, hit the track download path.
        if (song.spotifyTrackId.isBlank() || episodeKeyOf(song) != null) return
        // Kept only when the download can start: otherwise it would show as downloaded with no file.
        if (!OfflineDownloader.ready()) return
        synchronized(lock) { singles += song.spotifyTrackId }
        save()
        OfflineDownloader.enqueue(listOf(song), quality)
    }

    /**
     * Remove a song downloaded on its own. Returns false when a downloaded list still
     * holds it (the file stays).
     */
    fun removeSong(trackId: String): Boolean {
        if (OfflineStore.awaitingOwner) return false
        ensureLoaded()
        synchronized(lock) { singles -= trackId }
        save()
        if (isKept(trackId)) return false
        OfflineDownloader.remove(trackId)
        return true
    }

    /** Download a list as a whole, and keep it in step from now on. */
    fun download(page: ContextPageModel, quality: com.music.spotui.data.preferences.DownloadQuality? = null) {
        if (OfflineStore.awaitingOwner) return
        ensureLoaded()
        // An episode in a list is not a track: it stays out of the collection, and the
        // list download never enqueues it (its own menu row is the way to download an episode).
        val ids = page.tracks.map { it.spotifyTrackId }.filter { it.isNotBlank() && !isEpisodeKey(it) }.toSet()
        // Marked downloaded only when the download can start (downloads on, a download extension).
        if (!OfflineDownloader.ready()) return
        collections[page.uri] = OfflineCollection(page.uri, page.type, page.name, ids, System.currentTimeMillis(), quality?.name.orEmpty())
        save()
        keepPage(page)
        OfflineDownloader.enqueue(page.tracks, quality)
    }

    /** Stop keeping a list: its songs go, unless another reason keeps them. */
    fun remove(uri: String) {
        if (OfflineStore.awaitingOwner) return
        ensureLoaded()
        val c = collections.remove(uri) ?: return
        save()
        com.music.spotui.data.api.ScreenCache.dropOfflinePage(uri.substringAfterLast(':'))
        OfflineDownloader.removeBatch(c.trackIds.filterNot { isKept(it) }, ifUnkept = true)
    }

    fun removeAll() {
        if (OfflineStore.awaitingOwner) return
        ensureLoaded()
        collections.clear()
        synchronized(lock) { singles.clear() }
        save()
    }

    /**
     * The list's current songs (from a complete page): new ones are downloaded, those
     * that left it are deleted unless something else keeps them.
     */
    fun sync(page: ContextPageModel) {
        if (OfflineStore.awaitingOwner) return
        ensureLoaded()
        val c = collections[page.uri] ?: return
        if (!page.complete || !page.freshForSync || page.syncSession == null || page.syncSession != LibraryIndex.session) return
        // Episodes are never part of a downloaded list: they have their own queue and their
        // downloaded copies are kept by their own key, not by the list that shows them.
        val songs = page.tracks.filter { it.spotifyTrackId.isNotBlank() && !isEpisodeKey(it.spotifyTrackId) }
        val ids = songs.map { it.spotifyTrackId }.toSet()
        val gone = CollectionIntegrity.removals(c.trackIds, ids, page.complete, page.freshForSync) ?: return
        collections[page.uri] = c.copy(name = page.name, trackIds = ids, syncedAt = System.currentTimeMillis())
        save()
        keepPage(page)
        val missing = songs.filter { !OfflineStore.isDownloaded(it.spotifyTrackId) && OfflineStore.status[it.spotifyTrackId] == null }
        if (missing.isNotEmpty()) OfflineDownloader.enqueue(missing, com.music.spotui.data.preferences.DownloadQuality.saved(c.quality), auto = true)
        OfflineDownloader.removeBatch(gone.filterNot { isKept(it) || isEpisodeKey(it) }, ifUnkept = true)
        if (missing.isNotEmpty() || gone.isNotEmpty()) Log.i(TAG, "${page.name}: +${missing.size} -${gone.size}")
    }

    /** The list's page as it is now, for opening it offline ([offlinePage]). */
    private fun keepPage(page: ContextPageModel) {
        if (page.complete) com.music.spotui.data.api.ScreenCache.offlinePage(page.uri.substringAfterLast(':')).write(page)
    }

    /**
     * The downloaded list at [uri] as a page, for offline: the one kept when it was downloaded or
     * last synced, else (a list downloaded before pages were kept) its downloaded songs. Blocks.
     */
    fun offlinePage(uri: String): ContextPageModel? {
        if (OfflineStore.awaitingOwner) return null
        if (!::file.isInitialized) return null
        val generation = LibraryIndex.generation
        ensureLoaded()
        val c = collections[uri] ?: return null
        com.music.spotui.data.api.ScreenCache.offlinePage(uri.substringAfterLast(':')).read()?.let {
            return it.takeIf { generation == LibraryIndex.generation }
        }
        // First offline launch after upgrading: the owner-scoped screen cache can be empty.
        // Await the downloaded index *before* reading its map, preserving the collection order.
        val present = OfflineStore.present(c.trackIds)
        val songs = c.trackIds.mapNotNull { id -> if (id in present) OfflineStore.tracks[id]?.let(OfflineStore::toSong) else null }
        if (generation != LibraryIndex.generation) return null
        if (songs.isEmpty()) return null
        return ContextPageModel(uri = uri, type = c.type, name = c.name, coverUri = songs.first().coverUri, tracks = songs)
    }

    /** Brings every downloaded list up to date (at start, at most every 6 hours, online only). */
    fun refreshAll(context: Context, force: Boolean = false) {
        scope.launch {
            delay(15_000)
            if (!OfflineStore.isOnline(context)) return@launch
            // On mobile data the lists are not even read: the sync waits for Wi-Fi.
            if (com.music.spotui.data.DataSaver.metered) { waitForWifi(); return@launch }
            val due = collections.values.filter { force || System.currentTimeMillis() - it.syncedAt > SYNC_EVERY_MS }
            for (c in due) {
                // One list that fails does not stop the others.
                try {
                    val page = withTimeoutOrNull(60_000) { loadComplete(c) } ?: continue
                    withContext(Dispatchers.Main) { sync(page) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.w(TAG, "${c.name} not refreshed: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }
    }

    /**
     * One downloaded list changed from the app (a song added to it): read again and synced at
     * once, so the new song is on the phone without opening the list (Wi-Fi rule as above).
     */
    fun refreshOne(context: Context, uri: String) {
        val c = collections[uri] ?: return
        scope.launch {
            delay(1_500) // Spotify's own copy of the list catches up first.
            if (!OfflineStore.isOnline(context)) return@launch
            if (com.music.spotui.data.DataSaver.metered) { waitForWifi(); return@launch }
            val page = withTimeoutOrNull(60_000) { loadComplete(c) } ?: return@launch
            withContext(Dispatchers.Main) { sync(page) }
        }
    }

    private suspend fun loadComplete(c: OfflineCollection): ContextPageModel? {
        val api = Graph.api
        val id = c.uri.substringAfterLast(":")
        val flow = when (c.type) {
            "album" -> api.getAlbumPage(id, stored = false)
            "liked" -> api.getLikedPage(full = true)
            else -> api.getPlaylistPage(id, force = true)
        }
        // A flow that ends without a complete page (the player never ready) is no page, not an error.
        return (flow.firstOrNull { it is Response.Error || (it is Response.Success && it.data.complete && it.data.freshForSync) } as? Response.Success)?.data
    }

    private fun save() {
        if (!::file.isInitialized || OfflineStore.awaitingOwner) return
        synchronized(lock) {
            if (OfflineStore.awaitingOwner) return
            // SnapshotStateMap.toMap() is an immutable O(1) snapshot; its track sets never mutate.
            val snapshot = collections.toMap()
            val own = singles.toList()
            val target = file
            writes.save {
                runCatching {
                    val lists = JSONArray()
                    snapshot.values.forEach { c ->
                        lists.put(JSONObject().put("uri", c.uri).put("type", c.type).put("name", c.name)
                            .put("synced", c.syncedAt).put("tracks", JSONArray(c.trackIds.toList())).put("quality", c.quality))
                    }
                    val text = JSONObject().put("version", 1).put("lists", lists).put("singles", JSONArray(own)).toString()
                    com.music.spotui.data.writeTextSafely(target, text)
                }.onFailure { app.myspoti.host.android.Logbook.log("offline: downloaded lists not saved: ${it.message}") }
            }
        }
    }

    private fun read(text: String) {
        val o = JSONObject(text)
        val lists = o.optJSONArray("lists") ?: JSONArray()
        for (i in 0 until lists.length()) {
            val c = lists.getJSONObject(i)
            val tracks = c.optJSONArray("tracks") ?: JSONArray()
            collections[c.getString("uri")] = OfflineCollection(
                c.getString("uri"), c.optString("type"), c.optString("name"),
                (0 until tracks.length()).map { tracks.getString(it) }.toSet(), c.optLong("synced"), c.optString("quality"),
            )
        }
        val s = o.optJSONArray("singles") ?: JSONArray()
        synchronized(lock) { (0 until s.length()).forEach { singles += s.getString(it) } }
    }
}
