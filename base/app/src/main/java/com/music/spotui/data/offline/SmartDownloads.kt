package com.music.spotui.data.offline

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.music.spotui.data.DataSaver
import com.music.spotui.data.api.Api
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.IndexKind
import com.music.spotui.data.index.IndexedItem
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.local.releaseTime
import com.music.spotui.data.preferences.SmartDownloadPref
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The smart download rules at work: a tick every few minutes reads the rules
 * ([SmartDownloadPref]), asks [SmartDownloadRules] what to keep, and hands the answer to
 * [OfflineDownloader.enqueueRules] — the same queue, encryption, length check and notice a song
 * tapped by hand goes through. A tick also sweeps the downloads under the ceiling, dropping the
 * least recently played first.
 *
 * The rules never see the manual path: a tap downloads whatever the network, the charger or the
 * window, because the user asked for it then.
 */
object SmartDownloads {
    private const val TAG = "SmartDownload"
    private const val FIRST_TICK_MS = 30_000L
    private const val TICK_MS = 5 * 60_000L

    /** Songs picked in one tick: the queue stays readable, and the next tick takes the rest. */
    private const val BATCH = 200

    /** How long a run waits for Liked Songs before leaving the rule for the next tick. */
    private const val LIKED_WAIT_MS = 90_000L

    /** Evictions the card keeps, newest first. */
    const val EVICTIONS_KEPT = 20

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var started = false

    /** The first gate holding the rules back right now ([RuleBlock.None] when downloads may run). */
    var block by mutableStateOf(RuleBlock.None)
        private set

    /** The library index has not been read yet: the rules have nothing to decide on. */
    var waitingForLibrary by mutableStateOf(false)
        private set

    /** When the rules last ran (0: never since the app started). */
    var lastRunAt by mutableStateOf(0L)
        private set

    /** The songs the last run queued. */
    var lastQueued by mutableStateOf(0)
        private set

    /** The last songs the ceiling dropped, newest first (this app run only). */
    val evicted: SnapshotStateList<Evicted> = mutableStateListOf()

    data class Evicted(val trackId: String, val title: String, val bytes: Long, val at: Long)

    /** A previous account's downloads and titles must leave the screen immediately. */
    internal fun clearSession() {
        evicted.clear()
        lastRunAt = 0
        lastQueued = 0
        waitingForLibrary = true
        block = RuleBlock.None
    }

    /** Starts the ticks (once per app run); called as the downloads are resumed. */
    fun start() {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            scope.launch {
                delay(FIRST_TICK_MS)
                while (isActive) {
                    runCatching { tick() }.onFailure { Log.w(TAG, "tick failed: ${it.javaClass.simpleName}: ${it.message}") }
                    delay(TICK_MS)
                }
            }
        }
    }

    /** The screen's "run them now": the time and power gates are ignored (the user asked), the Wi-Fi rule is not. */
    fun runNow() {
        val session = LibraryIndex.session ?: return
        scope.launch { runCatching { tick(manual = true, session = session) }.onFailure { Log.w(TAG, "run failed: ${it.message}") } }
    }

    /** Applies the ceiling at once (the screen's ceiling changed): the least recently played go first. */
    fun sweepNow() {
        val session = LibraryIndex.session ?: return
        scope.launch { runCatching { enforceCeiling(SmartDownloadPref.rules(), session) }.onFailure { Log.w(TAG, "sweep failed: ${it.message}") } }
    }

    /**
     * One pass: the gate, then what the rules pick, then the ceiling. [manual] runs from the
     * screen's button, where only the network's cost still holds a download back.
     */
    private fun ownsDownloads(session: Long): Boolean {
        val key = LibraryIndex.ownerKey ?: return false
        return session == LibraryIndex.ready.value && OfflineAccounts.ownedBy(Graph.app, key) &&
            session == LibraryIndex.session
    }

    suspend fun tick(manual: Boolean = false, session: Long? = LibraryIndex.session) {
        if (session == null || !ownsDownloads(session)) {
            withContext(Dispatchers.Main) { if (session == LibraryIndex.session) waitingForLibrary = true }
            return
        }
        val rules = SmartDownloadPref.rules()
        val context = Graph.app
        val now = System.currentTimeMillis()
        val gate = if (manual) {
            if (rules.wifiOnly && DataSaver.metered) RuleBlock.Wifi else RuleBlock.None
        } else {
            SmartDownloadRules.blocked(rules, SmartDownloadRules.minutesOfDay(now), DataSaver.metered, charging(context))
        }
        withContext(Dispatchers.Main) { if (session == LibraryIndex.session) block = gate }
        var queued = 0
        if (rules.anyRule && gate == RuleBlock.None) {
            val songs = picked(rules, now)
            if (songs == null || !ownsDownloads(session)) return
            if (songs.isNotEmpty()) {
                if (OfflineDownloader.enqueueRules(songs)) queued = songs.size
            }
        }
        enforceCeiling(rules, session)
        withContext(Dispatchers.Main) {
            if (session != LibraryIndex.session) return@withContext
            lastRunAt = System.currentTimeMillis()
            lastQueued = queued
        }
    }

    /**
     * The songs the rules ask for now, as the downloads queue takes them; null while the index is
     * still being read. The download source, the quality and the room are the downloader's.
     */
    private suspend fun picked(rules: SmartRules, now: Long): List<SongsModel>? {
        if (!LibraryIndex.loaded) {
            withContext(Dispatchers.Main) { waitingForLibrary = true }
            return null
        }
        withContext(Dispatchers.Main) { waitingForLibrary = false }
        val rows = LibraryIndex.items.value.values.filter { it.kind == IndexKind.TRACK && IndexedItem.trackId(it.uri).isNotBlank() }
        if (rows.isEmpty()) return emptyList()
        val liked = if (rules.liked) likedIds(rows) else emptySet()
        val here = OfflineStore.present(rows.mapNotNull { IndexedItem.trackId(it.uri) })
        // A download in the queue, or one that already failed or had no recording, is not picked
        // again: it would fetch nothing, and a song the ceiling just dropped would bounce back.
        val settled = OfflineStore.status.keys + OfflineDownloader.requests.keys + evicted.map { it.trackId }
        val tracks = rows.map { row ->
            val id = IndexedItem.trackId(row.uri)
            RuleTrack(
                trackId = id,
                liked = id in liked,
                addedAtMs = releaseTime(row.addedAt) ?: 0L,
                playCount = row.playCount,
                lastPlayedMs = row.lastPlayed,
                downloaded = id in here || id in settled,
            )
        }
        val byId = rows.associateBy { IndexedItem.trackId(it.uri) }
        return SmartDownloadRules.picks(tracks, rules, now).take(BATCH).mapNotNull { pick ->
            byId[pick.trackId]?.let(::songOf)
        }
    }

    /**
     * The liked ids: the list Liked Songs read (when it has been read), else the rows it wrote to
     * the index, else a read of the list itself. A list that cannot be read leaves the rule for the
     * next tick rather than guessing.
     */
    private suspend fun likedIds(rows: List<IndexedItem>): Set<String> {
        runCatching { Api.LikedCache.tracks }.getOrNull()?.let { liked ->
            return liked.mapNotNullTo(HashSet()) { it.spotifyTrackId.takeIf(String::isNotBlank) }
        }
        val fromIndex = rows.filter { "liked" in it.sources }.mapNotNullTo(HashSet()) { IndexedItem.trackId(it.uri) }
        if (fromIndex.isNotEmpty()) return fromIndex
        val read = withTimeoutOrNull(LIKED_WAIT_MS) { Api.LikedCache.loadOnce().await() } ?: return emptySet()
        return read.mapNotNullTo(HashSet()) { it.spotifyTrackId.takeIf(String::isNotBlank) }
    }

    /** An index row as the queue's song: the downloader fills what the index does not keep (cover, album id) from Spotify. */
    private fun songOf(row: IndexedItem): SongsModel {
        val id = IndexedItem.trackId(row.uri)
        return SongsModel(
            id = OfflineStore.localIdOf(id).toInt(),
            title = row.name,
            album = row.album,
            singer = row.artists.joinToString(", "),
            coverUri = "",
            url = "spotify:track:$id",
            spotifyTrackId = id,
            explicit = row.explicit,
            durationMs = row.durationMs.toInt(),
            addedAt = row.addedAt,
        )
    }

    /**
     * Drops the least recently played downloads when the library is over the ceiling. Songs a
     * downloaded list keeps, and the one playing, stay; the card says what went.
     */
    private suspend fun enforceCeiling(rules: SmartRules, session: Long) {
        if (!ownsDownloads(session)) return
        val ceiling = rules.ceilingBytes
        if (ceiling <= 0) return
        val copies = OfflineStore.tracks.values.map { track ->
            OfflineCopy(
                trackId = track.trackId, bytes = track.bytes,
                lastPlayedMs = LibraryIndex.track(track.trackId)?.lastPlayed ?: 0L,
                addedAtMs = track.addedAt,
            )
        }
        if (copies.isEmpty()) return
        val protected = copies.filter { OfflineCollections.isKept(it.trackId) }.mapNotNullTo(HashSet()) { it.trackId }
        playingTrackId()?.let { protected += it }
        val plan = SmartDownloadRules.eviction(copies, ceiling, protected)
        if (plan.evict.isEmpty()) return
        val known = copies.associateBy { it.trackId }
        val titles = plan.evict.associateWith { OfflineStore.tracks[it]?.title.orEmpty() }
        if (!ownsDownloads(session)) return
        plan.evict.forEach {
            if (session != LibraryIndex.session) return
            OfflineDownloader.remove(it)
        }
        runCatching { LibraryIndex.refreshDownloaded(session) }
        val at = System.currentTimeMillis()
        withContext(Dispatchers.Main) {
            if (session != LibraryIndex.session) return@withContext
            plan.evict.forEach { id ->
                evicted.add(0, Evicted(id, titles[id].orEmpty(), known[id]?.bytes ?: 0L, at))
            }
            while (evicted.size > EVICTIONS_KEPT) evicted.removeAt(evicted.lastIndex)
        }
        Log.i(TAG, "ceiling: dropped ${plan.evict.size} downloads, ${plan.freedBytes} bytes, ${plan.overBy} over")
    }

    /** The track playing right now, when it is a Spotify track. */
    private fun playingTrackId(): String? {
        val uri = SongPlayer.nowPlaying.value.uri
        return IndexedItem.trackId(uri).takeIf { it.isNotBlank() }
    }

    /** The phone is charging (false when the battery cannot be asked). */
    private fun charging(context: Context): Boolean =
        runCatching { context.getSystemService(android.os.BatteryManager::class.java).isCharging }.getOrDefault(false)
}
