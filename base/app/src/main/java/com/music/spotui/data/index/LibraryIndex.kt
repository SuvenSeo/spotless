package com.music.spotui.data.index

import android.content.Context
import app.myspoti.host.android.MyspotiRuntime
import app.myspoti.host.android.Logbook
import com.music.spotui.data.ask.AskLibrary
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.offline.OfflineAccounts
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.offline.SmartDownloads
import com.music.spotui.data.writeTextSafely
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private typealias IndexRows = Map<String, IndexedItem>

/**
 * Library rows, play counts, tags and corrections for the active account only.
 * Pre-isolation files have no reliable owner. Leave them untouched, never assign them to
 * whoever signs in next. New indexes rebuild from verified, account-scoped inputs.
 */
object LibraryIndex {
    private const val VERSION = 1
    private const val FILE = "library_index.json"
    private const val RECEIPT = "confirmed_library_profile"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val plays = ProfilePlayCounts()
    private val store = ProfileIndexStore<IndexRows>(
        scope, emptyMap(),
        read = { dir -> File(dir, FILE).let { if (it.exists()) read(it.readText()) else emptyMap() } },
        write = { dir, rows -> writeTextSafely(File(dir, FILE), write(rows)) },
        failure = { Logbook.log("library index unavailable: ${it.javaClass.simpleName}") },
    )

    val items: StateFlow<IndexRows> = store.items
    val generation: Long get() = store.generation
    val session: Long? get() = store.session
    val ownerKey: String? get() = store.ownerKey
    val ready: StateFlow<Long?> = store.loaded
    val loaded: Boolean get() = ready.value != null
    internal fun directory(token: Long): File? = store.directory(token)
    internal fun ownsDownloads(token: Long): Boolean {
        val key = directory(token)?.name ?: return false
        return OfflineAccounts.ownedBy(app ?: return false, key)
    }

    private var app: Context? = null
    private fun prefs(context: Context) = context.getSharedPreferences("myspoti_prefs", Context.MODE_PRIVATE)

    /** Offline restart is allowed only for a matching prior confirmation, not a saved profile alone. */
    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        val host = MyspotiRuntime.host
        val accounts = host.accounts.list.value
        if (accounts.active != host.profile) return
        val p = prefs(context)
        val key = ProfileIndexStore.restorableKey(
            p.getBoolean("LoggedIn", false), accounts.active, accounts.current?.key, p.getString(RECEIPT, null),
        ) ?: return
        open(context, key)
    }

    /** Called on the main thread only after the current WebView's account has been checked. */
    fun confirm(context: Context, profile: String, key: String) {
        if (!ProfileIndexStore.validKey(key)) return
        if (ownerKey != null && ownerKey != key) clearSession()
        prefs(context).edit().putString(RECEIPT, "$profile:$key").apply()
        open(context, key)
    }

    private fun open(context: Context, key: String) {
        store.bind(context.filesDir, key)
        val token = session ?: return
        scope.launch {
            // A failed history or download move must not import another owner's rows.
            try {
                if (session == token && ListenHistory.ownedBy(key)) refreshPlays(token, key)
                if (session == token && OfflineAccounts.ownedBy(context, key)) refreshDownloaded(token, key)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Logbook.log("library refresh unavailable: ${e.javaClass.simpleName}")
            }
        }
    }

    fun clearSession() {
        store.detach()
        AskLibrary.clearSession()
        SmartDownloads.clearSession()
        app?.let { prefs(it).edit().remove(RECEIPT).apply() }
    }

    fun item(uri: String): IndexedItem? = items.value[uri]
    fun track(trackId: String): IndexedItem? = if (trackId.isBlank()) null else item("spotify:track:$trackId")

    fun reconcile(source: String, items: List<IndexedItem>, token: Long? = session) {
        if (token == null) return
        store.edit(token) { rows -> IndexRules.merge(rows, items.map { plays.row(token, it) }, source) }
    }

    fun upsert(items: List<IndexedItem>, token: Long? = session) {
        if (token == null) return
        store.edit(token) { rows -> IndexRules.merge(rows, items.map { plays.row(token, it) }) }
    }

    fun addTag(uri: String, tag: String, name: String = "") {
        store.edit(session) { rows ->
            val current = rows[uri]
            val kind = current?.kind ?: when {
                uri.startsWith("spotify:track:") -> IndexKind.TRACK
                uri.startsWith("spotify:album:") -> IndexKind.ALBUM
                uri.startsWith("spotify:artist:") -> IndexKind.ARTIST
                uri.startsWith("spotify:show:") -> IndexKind.SHOW
                uri.startsWith("spotify:playlist:") -> IndexKind.PLAYLIST
                else -> return@edit rows
            }
            val row = current ?: IndexedItem(uri = uri, kind = kind, name = name)
            rows + (uri to row.copy(tags = IndexRules.cleanTags(row.tags + tag)))
        }
    }

    fun removeTag(uri: String, tag: String) =
        update(uri) { it.copy(tags = it.tags.filterNot { t -> IndexRules.tagMatches(t, tag) }) }

    fun setTags(uri: String, tags: List<String>) = update(uri) { it.copy(tags = IndexRules.cleanTags(tags)) }
    fun clearAiGuess(uri: String) = update(uri) { it.copy(aiCleared = true) }
    fun restoreAiGuess(uri: String) = update(uri) { it.copy(aiCleared = false) }

    fun recordPlay(uri: String, atMs: Long, token: Long? = session) {
        if (token == null) return
        store.edit(token, persist = false) { rows ->
            plays.record(token, uri, atMs)
            val row = rows[uri] ?: return@edit rows
            rows + (uri to plays.row(token, row))
        }
    }

    /** Clear the journal before its projection; the account owner remains attached. */
    suspend fun clearListeningOnDevice(): Boolean {
        val token = session
        val key = ownerKey
        var publication: kotlinx.coroutines.Deferred<Boolean>? = null
        val erased = withContext(Dispatchers.IO) {
            if (token != session || key != ownerKey) return@withContext false
            ListenHistory.clear(keepOwner = true, expectedOwner = key) {
                if (token != null) publication = store.editAndAcknowledge(token) { rows ->
                    plays.clear(token)
                    rows.mapValues { plays.row(token, it.value) }
                }
            }
        }
        if (!erased) return false
        return token == null || publication?.await() == true
    }

    private fun update(uri: String, change: (IndexedItem) -> IndexedItem) {
        if (uri.isBlank()) return
        store.edit(session) { rows ->
            val current = rows[uri] ?: return@edit rows
            val changed = change(current)
            if (current == changed) rows else rows + (uri to changed)
        }
    }

    /** The listening record changed other than by a play (an import joined it or left): its counts are read again. */
    fun refreshListening() {
        val token = session ?: return
        val key = ownerKey ?: return
        scope.launch { if (session == token && ListenHistory.ownedBy(key)) refreshPlays(token, key) }
    }

    private fun refreshPlays(token: Long, key: String) = ListenHistory.readOwnedHistory(key) { revision, history ->
        // Queue the snapshot under the same history lock as recordPlay. Every append before
        // this snapshot is included and every later one follows it in the index FIFO.
        store.edit(token, persist = false) { current ->
            if (!ListenHistory.isRevision(revision)) return@edit current
            val stats = HashMap<String, Pair<Int, Long>>()
            for (listen in history) {
                if (listen.episode == true || !listen.key.startsWith("spotify:track:")) continue
                val (count, last) = stats[listen.key] ?: (0 to 0L)
                stats[listen.key] = (count + 1) to maxOf(last, listen.atMs)
            }
            if (!ListenHistory.isRevision(revision)) return@edit current
            plays.hydrate(token, stats)
            current.mapValues { plays.row(token, it.value) }
        }
    }

    fun refreshDownloaded(token: Long? = session, key: String? = ownerKey) {
        val context = app ?: return
        if (key == null) return
        store.edit(token) { current ->
            if (session != token || !OfflineAccounts.ownedBy(context, key)) return@edit current
            var changed: MutableMap<String, IndexedItem>? = null
            for ((uri, item) in current) {
                if (item.kind != IndexKind.TRACK) continue
                val id = IndexedItem.trackId(uri)
                val onPhone = id.isNotBlank() && OfflineStore.isDownloaded(id)
                if (onPhone != item.downloaded) {
                    val copy = changed ?: LinkedHashMap(current).also { changed = it }
                    copy[uri] = item.copy(downloaded = onPhone)
                }
            }
            if (session == token) changed ?: current else current
        }
    }

    internal fun write(items: IndexRows): String {
        val rows = JSONArray()
        items.values.sortedBy { it.uri }.forEach { rows.put(JSONObject().apply {
            put("uri", it.uri).put("kind", it.kind.name).put("name", it.name)
            put("artists", JSONArray(it.artists)).put("album", it.album).put("duration", it.durationMs)
            put("explicit", it.explicit).put("addedAt", it.addedAt).put("downloaded", it.downloaded)
            put("genres", JSONArray(it.genres)).put("year", it.year).put("tags", JSONArray(it.tags))
            put("aiSuspect", it.aiSuspect).put("aiCleared", it.aiCleared).put("src", JSONArray(it.sources))
        }) }
        return JSONObject().put("version", VERSION).put("items", rows).toString()
    }

    internal fun read(text: String): IndexRows {
        val root = JSONObject(text)
        require(root.optInt("version") == VERSION)
        val rows = root.getJSONArray("items")
        val map = LinkedHashMap<String, IndexedItem>()
        for (i in 0 until rows.length()) {
            val o = rows.optJSONObject(i) ?: continue
            val uri = o.optString("uri")
            val kind = IndexKind.entries.firstOrNull { it.name == o.optString("kind") } ?: continue
            if (uri.isBlank()) continue
            map[uri] = IndexedItem(
                uri = uri, kind = kind, name = o.optString("name"),
                artists = strings(o.optJSONArray("artists")), album = o.optString("album"),
                durationMs = o.optLong("duration"), explicit = o.optBoolean("explicit"),
                // Legacy cached play counts are deliberately ignored. Only owned history is authoritative.
                addedAt = o.optString("addedAt"), downloaded = o.optBoolean("downloaded"),
                genres = strings(o.optJSONArray("genres")), year = o.optInt("year"),
                tags = IndexRules.cleanTags(strings(o.optJSONArray("tags"))),
                aiSuspect = o.optBoolean("aiSuspect"), aiCleared = o.optBoolean("aiCleared"),
                sources = strings(o.optJSONArray("src")),
            )
        }
        return map
    }

    private fun strings(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).mapNotNull { runCatching { a.getString(it) }.getOrNull() }
}
