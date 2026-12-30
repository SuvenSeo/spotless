package com.music.spotui.data.local

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

/** One occurrence of a phone file in a list (its own [key]: the same file can be there twice). */
data class LocalItem(
    val key: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artUri: String,
) {
    fun toTrack() = LocalTrack(
        id = key.hashCode().toLong() and 0x7fffffffL,
        uri = Uri.parse(uri), title = title, artist = artist, album = album,
        durationMs = durationMs, artUri = Uri.parse(artUri),
    )

    companion object {
        fun of(t: LocalTrack) = LocalItem(
            key = UUID.randomUUID().toString(), uri = t.uri.toString(), title = t.title,
            artist = t.artist, album = t.album, durationMs = t.durationMs, artUri = t.artUri.toString(),
        )
    }
}

/** A playlist kept on this phone only (Spotify cannot hold phone files). */
data class LocalPlaylist(val id: String, val name: String, val items: List<LocalItem>, val createdAt: Long)

/** The public snapshot changes only after the file was safely written. */
internal data class LocalPlaylistSnapshot(
    val playlists: Map<String, LocalPlaylist> = emptyMap(),
    val additions: Map<String, List<LocalItem>> = emptyMap(),
)

/** Used only by the local playlists FIFO, and separately by its offline regression tests. */
internal class LocalPlaylistFile(
    private val file: File,
    private val save: (File, String) -> Unit = ::saveAtomically,
) {
    private var current: LocalPlaylistSnapshot? = null

    fun load(): LocalPlaylistSnapshot {
        current?.let { return it }
        // .old may be the only committed copy after power loss during a replacement.
        val old = File(file.parentFile, file.name + ".old")
        val names = file.parentFile?.list()?.toSet() ?: throw java.io.IOException("playlist storage unavailable")
        val readFrom = when {
            file.name in names -> file
            old.name in names -> old
            else -> null
        }
        // Unsupported, damaged and unreadable files never become an empty successful load.
        val result = if (readFrom == null) LocalPlaylistSnapshot() else decode(readFrom.readText())
        current = result
        return result
    }

    fun update(edit: (LocalPlaylistSnapshot) -> LocalPlaylistSnapshot): LocalPlaylistSnapshot {
        val before = load()
        val after = edit(before)
        if (after != before) {
            save(file, encode(after))
            current = after
        }
        return after
    }

    private companion object {
        const val VERSION = 1

        fun saveAtomically(file: File, text: String) {
            val next = File.createTempFile("local-playlists-", ".tmp", file.parentFile)
            try {
                java.io.FileOutputStream(next).use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                java.nio.file.Files.move(
                    next.toPath(), file.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            } finally {
                next.delete()
            }
        }

        fun itemJson(i: LocalItem) = JSONObject().put("key", i.key).put("uri", i.uri).put("title", i.title)
            .put("artist", i.artist).put("album", i.album).put("duration", i.durationMs).put("art", i.artUri)

        fun items(a: JSONArray): List<LocalItem> = (0 until a.length()).map { index ->
            val o = a.getJSONObject(index)
            LocalItem(o.getString("key"), o.getString("uri"), o.optString("title"), o.optString("artist"),
                o.optString("album"), o.optLong("duration"), o.optString("art")).also {
                require(it.key.isNotBlank() && it.uri.isNotBlank())
            }
        }.also { require(it.map(LocalItem::key).toSet().size == it.size) }

        fun encode(snapshot: LocalPlaylistSnapshot): String {
            val lists = JSONArray()
            snapshot.playlists.values.forEach { p ->
                lists.put(JSONObject().put("id", p.id).put("name", p.name).put("created", p.createdAt)
                    .put("items", JSONArray().apply { p.items.forEach { put(itemJson(it)) } }))
            }
            val adds = JSONObject()
            snapshot.additions.forEach { (id, list) -> adds.put(id, JSONArray().apply { list.forEach { put(itemJson(it)) } }) }
            return JSONObject().put("version", VERSION).put("playlists", lists).put("additions", adds).toString()
        }

        fun decode(text: String): LocalPlaylistSnapshot {
            val o = JSONObject(text)
            require(o.optInt("version") == VERSION) { "unsupported local playlist version" }
            val lists = o.getJSONArray("playlists")
            val playlists = LinkedHashMap<String, LocalPlaylist>()
            for (i in 0 until lists.length()) {
                val p = lists.getJSONObject(i)
                val id = p.getString("id")
                require(id.isNotBlank() && id !in playlists)
                playlists[id] = LocalPlaylist(id, p.optString("name"), items(p.getJSONArray("items")), p.optLong("created"))
            }
            val additions = LinkedHashMap<String, List<LocalItem>>()
            val adds = if (o.has("additions")) o.getJSONObject("additions") else JSONObject()
            for (id in adds.keys()) additions[id] = items(adds.getJSONArray(id))
            return LocalPlaylistSnapshot(playlists, additions)
        }
    }
}

/**
 * Phone playlists and additions to remote lists. The same background FIFO loads, validates,
 * serializes and saves. The UI never rewrites a damaged file or announces a not-yet-saved edit.
 */
object LocalPlaylists {
    private val writes = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "local-playlists").apply { isDaemon = true }
    }
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private var snapshot by mutableStateOf(LocalPlaylistSnapshot())
    val playlists: Map<String, LocalPlaylist> get() = snapshot.playlists
    val additions: Map<String, List<LocalItem>> get() = snapshot.additions

    @Volatile private var store: LocalPlaylistFile? = null
    @Volatile private var application: Context? = null

    @Synchronized fun init(context: Context) {
        if (store != null) return
        application = context.applicationContext
        val file = LocalPlaylistFile(File(context.filesDir, "local_playlists.json"))
        store = file
        writes.execute {
            runCatching { file.load() }.onSuccess { loaded -> main.post { snapshot = loaded } }
                .onFailure { app.myspoti.host.android.Logbook.log("local playlists: preserved unreadable file") }
        }
    }

    fun list(): List<LocalPlaylist> = playlists.values.sortedByDescending { it.createdAt }

    fun create(name: String, track: LocalTrack? = null, done: (LocalPlaylist?) -> Unit) {
        val p = LocalPlaylist(
            UUID.randomUUID().toString(), name.trim(), listOfNotNull(track?.let(LocalItem::of)), System.currentTimeMillis(),
        )
        update({ it.copy(playlists = it.playlists + (p.id to p)) }, done = { ok -> done(p.takeIf { ok }) })
    }

    fun rename(id: String, name: String) = editList(id) { it.copy(name = name.trim()) }

    fun delete(id: String, done: (Boolean) -> Unit = {}) = update({ it.copy(playlists = it.playlists - id) }, done)

    fun add(id: String, track: LocalTrack, done: (Boolean) -> Unit = {}) = editList(id, done) {
        it.copy(items = it.items + LocalItem.of(track))
    }

    fun remove(id: String, key: String) = editList(id) {
        it.copy(items = it.items.filterNot { row -> row.key == key })
    }

    suspend fun removeAll(id: String, keys: Set<String>): Boolean = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        editList(id, done = { if (cont.isActive) cont.resume(it) }) { list ->
            list.copy(items = list.items.filterNot { row -> row.key in keys })
        }
    }

    fun addToSpotify(playlistId: String, track: LocalTrack, done: (Boolean) -> Unit = {}) = update({ state ->
        state.copy(additions = state.additions + (playlistId to (state.additions[playlistId].orEmpty() + LocalItem.of(track))))
    }, done)

    fun removeFromSpotify(playlistId: String, key: String) = update({ state ->
        val left = state.additions[playlistId].orEmpty().filterNot { it.key == key }
        state.copy(additions = if (left.isEmpty()) state.additions - playlistId else state.additions + (playlistId to left))
    })

    private fun editList(id: String, done: (Boolean) -> Unit = {}, edit: (LocalPlaylist) -> LocalPlaylist) = update({ state ->
        val item = state.playlists[id] ?: throw IllegalStateException("playlist no longer available")
        state.copy(playlists = state.playlists + (id to edit(item)))
    }, done)

    private fun update(edit: (LocalPlaylistSnapshot) -> LocalPlaylistSnapshot, done: (Boolean) -> Unit = {}) {
        writes.execute {
            val outcome = runCatching { checkNotNull(store).update(edit) }
            main.post {
                outcome.fold(onSuccess = { snapshot = it; done(true) }, onFailure = {
                    app.myspoti.host.android.Logbook.log("local playlists: edit was not saved")
                    application?.let { context ->
                        android.widget.Toast.makeText(context, app.myspoti.engine.R.string.local_playlist_not_saved, android.widget.Toast.LENGTH_SHORT).show()
                    }
                    done(false)
                })
            }
        }
    }
}
