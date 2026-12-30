package com.music.spotui.data.offline

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.LocalTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes

/** The download writer records verified FLAC with its .flac suffix; episodes are exempt. */
internal fun allowsDownloadedTrackInFlacOnly(file: String, episode: Boolean): Boolean =
    episode || file.endsWith(".flac", ignoreCase = true)

/** A song kept for offline listening, in the app's private storage. */
data class OfflineTrack(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String,
    val durationMs: Long,
    val coverUrl: String,
    /** Audio file name in [OfflineStore]'s audio folder. */
    val file: String,
    /** Cover file name in the covers folder, empty when it could not be fetched. */
    val cover: String,
    /** Where the audio came from (the download-source extension's provider, or "podcast"). */
    val source: String,
    /** The extension found the file by the song's ISRC (older downloads: checked against a preview). */
    val verified: Boolean,
    val bytes: Long,
    val addedAt: Long,
    /**
     * Music or podcast episode. Entries written before this field existed are music, so an
     * older index stays valid (and its files are not swept as strays).
     */
    val kind: String = KIND_MUSIC,
    /**
     * The id of the download-source extension that supplied the file. Null when unknown: a
     * podcast episode, or a download made before this field existed.
     */
    val providerId: String? = null,
    /**
     * The download-source extension's own quality setting when the file was fetched
     * ("Quality: FLAC", manifest `role: quality`), for Stats for nerds; null without one.
     */
    val extensionQuality: String? = null,
    /**
     * The file's SHA-256 as it was written, so a repair can tell a song from a file cut short or
     * written over; null in an index written before it was kept (the length is checked then).
     */
    val sha256: String? = null,
) {
    val isEpisode: Boolean get() = kind == KIND_PODCAST

    fun toJson(): JSONObject = JSONObject()
        .put("id", trackId).put("title", title).put("artist", artist).put("album", album)
        .put("albumId", albumId).put("duration", durationMs).put("coverUrl", coverUrl)
        .put("file", file).put("cover", cover).put("source", source).put("verified", verified)
        .put("bytes", bytes).put("added", addedAt).put("kind", kind)
        .apply { providerId?.let { put("providerId", it) } }
        .apply { extensionQuality?.let { put("extQuality", it) } }
        .apply { sha256?.let { put("sha256", it) } }

    companion object {
        const val KIND_MUSIC = "MUSIC"
        const val KIND_PODCAST = "PODCAST"

        fun fromJson(o: JSONObject) = OfflineTrack(
            trackId = o.getString("id"), title = o.optString("title"), artist = o.optString("artist"),
            album = o.optString("album"), albumId = o.optString("albumId"), durationMs = o.optLong("duration"),
            coverUrl = o.optString("coverUrl"), file = o.getString("file"), cover = o.optString("cover"),
            source = o.optString("source"), verified = o.optBoolean("verified"), bytes = o.optLong("bytes"),
            addedAt = o.optLong("added"),
            // Absent in an index written before podcasts: those entries are all music.
            kind = o.optString("kind").ifBlank { KIND_MUSIC },
            // Absent in an index written before it was kept: unknown.
            providerId = o.optString("providerId").ifBlank { null },
            extensionQuality = o.optString("extQuality").ifBlank { null },
            sha256 = o.optString("sha256").ifBlank { null },
        )
    }
}

/** Where a download stands, for the badges and buttons. */
sealed interface OfflineStatus {
    data object Queued : OfflineStatus
    /** [progress] 0..1, or -1 while the source is looked up / checked. */
    data class Downloading(val progress: Float) : OfflineStatus
    data object Done : OfflineStatus
    /** No recording that matches the Spotify track was found. */
    data object Unavailable : OfflineStatus
    /** Network or storage error: can be tried again. */
    data object Failed : OfflineStatus
}

/**
 * Downloaded songs. Files live in the app's private storage (filesDir/offline), so
 * only Myspoti plays them: they are not in the phone's Music folder or MediaStore.
 */
object OfflineStore {
    private lateinit var root: File
    /** Known metadata is not the same as currently playable files. Keep the former on disk. */
    private val indexed = LinkedHashMap<String, OfflineTrack>()
    private var loadedFolderGeneration = -1
    private var indexWritable = false
    private var activeDownloadWriters = 0
    @Volatile private var ownerUnconfirmed = false

    enum class ScanStatus { Unchecked, Ready, StorageUnavailable, IndexIncomplete }
    private val scanStatusState = androidx.compose.runtime.mutableStateOf(ScanStatus.Unchecked)
    val scanStatus: ScanStatus get() = scanStatusState.value

    /** Downloaded songs by Spotify track id; every screen reads this. */
    val tracks: SnapshotStateMap<String, OfflineTrack> = mutableStateMapOf()
    @Volatile private var tracksSnapshot: Map<String, OfflineTrack> = emptyMap()
    /** Songs in the download queue, or whose last attempt did not succeed. */
    val status: SnapshotStateMap<String, OfflineStatus> = mutableStateMapOf()
    /** The download sources a [OfflineStatus.Failed] song waits for (not answering, inactive, still starting), by track id. */
    val notAnswering: SnapshotStateMap<String, String> = mutableStateMapOf()
    /** Songs a download was refused for want of room on the phone, with the room they need, by track id. */
    val needsSpace: SnapshotStateMap<String, Long> = mutableStateMapOf()

    fun init(context: Context) {
        if (::root.isInitialized) return
        mainThread = Thread.currentThread()
        // A network change (Wi-Fi to mobile data, a VPN up or down) is checked again at once.
        runCatching {
            context.getSystemService(android.net.ConnectivityManager::class.java)
                ?.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) { networkChanged() }
                    override fun onLost(network: android.net.Network) { networkChanged() }
                })
        }
        // Asked once here, so the first song tapped after a launch is not sent to a network that
        // is only nominally there (see [isOnline]).
        if (!com.music.spotui.data.DataSaver.active) probe(context)
        root = File(context.filesDir, "offline")
        // The index (a file check per song, three folder sweeps) and the files of the oldest
        // downloads are read off the main thread: the downloads appear as they land, and a change
        // made before then waits for the read ([ensureLoaded]), so none is written over an index
        // that was not read yet.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val (start, plain) = synchronized(folderLock) { moves to ensureLoaded() }
            // The media cache is brought within its budget behind the launch, off the main thread.
            runCatching { MediaCachePrune.sweepLater(context.applicationContext) }
            // Songs downloaded before encryption existed: encrypted once, in the background. One file at a
            // time under [folderLock], and not after the folder was moved (another account's in its place,
            // where a file of the same name would be read as this one's): what is left goes at the next launch.
            if (plain.isNotEmpty()) Thread {
                for (f in plain) {
                    val done = synchronized(folderLock) {
                        if (moves != start) return@synchronized false
                        runCatching { OfflineCrypto.encryptInPlace(context.applicationContext, f) }
                            .onFailure { android.util.Log.w("Offline", "could not encrypt ${f.name}: ${it.message}") }
                        true
                    }
                    if (!done) break
                }
            }.apply { name = "offline-encrypt"; priority = Thread.MIN_PRIORITY }.start()
        }
    }

    /** The index was read ([init]'s background read, or [reopen]). */
    @Volatile private var loaded = false

    /** The thread [init] ran on: the one reads answer as they are, never waiting (see [awaitIndexOffMain]). */
    private var mainThread: Thread? = null

    /** Serializes folder moves, enumeration, index writes and encryption on background threads. */
    private val folderLock = Any()
    @Volatile private var moves = 0

    private fun ensureLoaded(): List<File> = synchronized(folderLock) {
        if (ownerUnconfirmed || loaded && loadedFolderGeneration == moves) emptyList() else load(root)
    }

    /** A timed-out writer must not be left writing into a newly swapped-in account folder. */
    internal fun moving(block: () -> Boolean): Boolean = synchronized(folderLock) {
        if (activeDownloadWriters != 0) return@synchronized false
        moves++
        block()
    }

    internal fun <T> swapFolder(blocked: T, block: () -> T): T = synchronized(folderLock) {
        if (activeDownloadWriters != 0) return@synchronized blocked
        moves++
        block()
    }

    internal val folderGeneration: Int get() = moves
    internal fun inFolder(generation: Int, block: () -> Unit) {
        synchronized(folderLock) { if (moves == generation) block() }
    }

    /**
     * Quarantine never inspects a half-published download. This lease is acquired before either
     * downloader creates files and released only after its non-cancellable final work has ended.
     */
    internal fun beginDownloadWrite(): Int = synchronized(folderLock) {
        if (ownerUnconfirmed) throw IOException("download owner is not yet confirmed")
        activeDownloadWriters++
        moves
    }

    internal fun endDownloadWrite(generation: Int) = synchronized(folderLock) {
        check(generation == moves && activeDownloadWriters > 0)
        activeDownloadWriters--
    }

    /**
     * A folder move or unreadable account stamp must not leave a previous profile's shelf visible
     * or writable. The files themselves stay in place until that account is confirmed again.
     */
    internal fun hideUnconfirmedDownloads() = synchronized(folderLock) {
        ownerUnconfirmed = true
        loaded = true
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            tracks.clear()
            tracksSnapshot = emptyMap()
            status.clear()
            needsSpace.clear()
            notAnswering.clear()
            scanStatusState.value = ScanStatus.StorageUnavailable
        }
        reverseIndex.clear()
    }

    internal val awaitingOwner: Boolean get() = ownerUnconfirmed

    /** Reads the downloads folder again on IO: another account's downloads were put in its place. */
    fun reopen(context: Context): Unit = synchronized(folderLock) {
        status.clear()
        needsSpace.clear()
        notAnswering.clear()
        ownerUnconfirmed = false
        load(File(context.filesDir, "offline"))
        Unit
    }

    /** Retest storage explicitly without writing an empty index or dropping a partial view. */
    fun retryScan(): ScanStatus = synchronized(folderLock) {
        if (ownerUnconfirmed) return@synchronized ScanStatus.StorageUnavailable
        if (!::root.isInitialized) return@synchronized ScanStatus.Unchecked
        load(root, recover = true)
        scanStatus
    }

    /**
     * Reconcile UI availability against a complete inventory. Missing or mismatched entries remain
     * in [indexed]; a misleading scan must never erase the last good metadata. Unknown files are
     * quarantined, never deleted or moved during a failed or partial folder scan.
     */
    internal fun load(
        dir: File,
        recover: Boolean = false,
        scan: (File) -> OfflineFolderScan? = OfflineFolderScan::capture,
    ): List<File> = synchronized(folderLock) {
        val sameFolder = ::root.isInitialized && root == dir && loadedFolderGeneration == moves
        root = dir
        loadedFolderGeneration = moves
        if (!sameFolder) {
            tracks.clear()
            tracksSnapshot = emptyMap()
            reverseIndex.clear()
            indexed.clear()
            indexWritable = false
        }
        namesAt = 0L
        names = emptySet()
        if (!sameFolder) loaded = false
        indexFile.parentFile?.mkdirs()
        audioDir.mkdirs()
        coverDir.mkdirs()

        val primaryState = indexSnapshot(indexFile)
        val primary = (primaryState as? IndexSnapshot.Read)?.index
        val backupState by lazy(LazyThreadSafetyMode.NONE) { indexSnapshot(backupFile) }
        val backup by lazy(LazyThreadSafetyMode.NONE) { (backupState as? IndexSnapshot.Read)?.index }
        val interruptedState by lazy(LazyThreadSafetyMode.NONE) { indexSnapshot(File(root, "index.json.old")) }
        val interrupted by lazy(LazyThreadSafetyMode.NONE) { (interruptedState as? IndexSnapshot.Read)?.index }
        val read = primary?.takeIf { it.complete }
            ?: backup?.takeIf { it.complete } ?: interrupted?.takeIf { it.complete } ?: primary ?: backup ?: interrupted
        val sourceUnavailable = primaryState is IndexSnapshot.Unreadable || (primary?.complete != true &&
            (backupState is IndexSnapshot.Unreadable || interruptedState is IndexSnapshot.Unreadable))
        val virgin = primaryState == IndexSnapshot.Absent && backupState == IndexSnapshot.Absent &&
            interruptedState == IndexSnapshot.Absent
        val inventory = scan(root)
        val omittedKnownFile = inventory != null && (read?.tracks.orEmpty() + indexed.values)
            .any { it.file !in inventory.audio && !definitelyAbsent(File(audioDir, it.file)) }
        if (inventory == null || omittedKnownFile || sourceUnavailable) {
            // No orphan quarantine, primary repair, backup rotation or visible removal on failure.
            loaded = true
            scanStatusState.value = ScanStatus.StorageUnavailable
            runCatching { app.myspoti.host.android.Logbook.log("offline: inventory unavailable; saved downloads left unchanged") }
            return@synchronized emptyList()
        }

        // Read only what can be trusted. A complete older backup must not be used to delete anything.
        indexWhole = primary?.complete == true
        indexWritable = read?.complete == true || virgin
        if (read != null && read.complete) {
            indexed.clear()
            // Prefer complete primary records, but salvage additional readable entries from a partial
            // primary instead of dropping newer downloads that were not in the older backup.
            read.tracks.forEach { indexed[it.trackId] = it }
            if (read.file != indexFile) primary?.tracks?.forEach { indexed.putIfAbsent(it.trackId, it) }
        } else if (virgin) {
            // Before creating the first index, do not invent metadata for files restored alone.
            indexed.clear()
        } else read?.tracks?.forEach { indexed[it.trackId] = it }

        val observed = if (recover && indexWritable && activeDownloadWriters == 0)
            recoverVerifiedAudio(inventory) else inventory.audio
        val result = OfflineRestore.reconcile(indexed.values.toList(), observed)
        val completeIndex = (read?.complete == true || virgin)
        val trackMap = result.tracks.associateBy { it.trackId }
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            tracks.clear()
            tracks.putAll(trackMap)
            tracksSnapshot = trackMap
            scanStatusState.value = if (completeIndex) ScanStatus.Ready else ScanStatus.IndexIncomplete
        }
        loaded = true
        reverseIndex.clear()
        val originalProtected = indexWhole || virgin ||
            (primaryState as? IndexSnapshot.Read)?.let { preserveBadIndex(it.raw) } == true ||
            primaryState == IndexSnapshot.Absent

        val missing = result.dropped.isNotEmpty()
        if (activeDownloadWriters == 0 && !missing && originalProtected) {
            // A partial primary with no usable backup knows only some identities. Keep its files in
            // place rather than treating readable rows as exhaustive. A complete backup (or truly
            // absent index) can tuck extras away without deleting them.
            if (completeIndex) {
                val protected = indexed.values + if (indexWhole) backup?.tracks.orEmpty() else emptyList()
                quarantine(inventory, protected)
            }
        }
        // Recover a complete backup on disk after a healthy scan, without ever persisting a reduced view.
        if (!indexWhole && read?.complete == true && (!originalProtected || !writeIndex(indexed))) {
            indexWritable = false
            scanStatusState.value = ScanStatus.IndexIncomplete
        }
        result.tracks.map { File(audioDir, it.file) }
    }

    // Recover only a named, verified file for a still-indexed track. An arbitrary orphan stays aside.
    private fun recoverVerifiedAudio(scan: OfflineFolderScan): Map<String, Long> {
        val available = LinkedHashMap(scan.audio)
        for (entry in indexed.values) {
            if (entry.file in available || entry.sha256.isNullOrBlank()) continue
            val old = File(recoveredDir, "audio").resolve(entry.file)
            if (OfflineIntegrity.verdict(entry, old) != FileVerdict.Intact) continue
            val newFile = audioFile(entry)
            val size = old.length()
            if (runCatching { Files.move(old.toPath(), newFile.toPath()) }.isFailure) continue
            available[entry.file] = size
            if (entry.cover.isNotBlank() && entry.cover !in scan.covers)
                runCatching { Files.move(File(recoveredDir, "covers").resolve(entry.cover).toPath(),
                    coverDir.resolve(entry.cover).toPath()) }
            val lyric = lyricsFile(entry.trackId)
            if (lyric != null && lyric.name !in scan.lyrics) runCatching {
                lyric.parentFile?.mkdirs()
                Files.move(File(recoveredDir, "lyrics").resolve(lyric.name).toPath(), lyric.toPath())
            }
        }
        return available
    }

    private fun preserveBadIndex(bytes: ByteArray): Boolean = runCatching {
        val fingerprint = java.security.MessageDigest.getInstance("SHA-256")
            .digest(bytes).take(12).joinToString("") { "%02x".format(it) }
        val copy = File(root, "index.corrupt-$fingerprint.json")
        if (!copy.isFile) com.music.spotui.data.writeBytesSafely(copy, bytes)
        copy.readBytes().contentEquals(bytes)
    }.getOrDefault(false)

    private fun quarantine(scan: OfflineFolderScan, protected: Collection<OfflineTrack>) {
        val audio = protected.mapTo(HashSet()) { it.file }
        val covers = protected.mapTo(HashSet()) { it.cover }
        val lyrics = protected.mapTo(HashSet()) { lyricsName(it.trackId) }
        val kept = keepAside(audioDir, scan.audio.keys - audio, File(recoveredDir, "audio")) +
            keepAside(coverDir, scan.covers.keys - covers, File(recoveredDir, "covers")) +
            keepAside(lyricsDir, scan.lyrics.keys - lyrics, File(recoveredDir, "lyrics"))
        if (kept > 0) runCatching {
            app.myspoti.host.android.Logbook.log("offline: $kept unindexed files kept in recoverable storage")
        }
    }

    private fun keepAside(from: File, names: Set<String>, to: File): Int = names.count { name ->
        val file = File(from, name)
        val target = File(to, name).takeUnless { it.exists() }
            ?: File(to, java.util.UUID.randomUUID().toString() + "-" + name)
        runCatching {
            to.mkdirs()
            if (!file.isFile) false else {
                Files.move(file.toPath(), target.toPath())
                true
            }
        }.getOrDefault(false)
    }

    val audioDir: File get() = File(root, "audio")
    val coverDir: File get() = File(root, "covers")
    /** The lyrics kept with the downloaded songs (see LyricsApi.keepForOffline), one file each. */
    internal val lyricsDir: File get() = File(root, "lyrics")
    private fun lyricsName(trackId: String) = "$trackId.json"

    /** Where [trackId]'s lyrics are kept with its download; null for no id, one unfit for a file name, or before [init]. */
    fun lyricsFile(trackId: String): File? =
        if (!::root.isInitialized || !trackId.matches(SAFE_ID)) null else File(lyricsDir, lyricsName(trackId))

    private val SAFE_ID = Regex("[A-Za-z0-9]{1,64}")
    private val indexFile: File get() = File(root, "index.json")
    /** The index before the last write, the fallback when [indexFile] is damaged. */
    private val backupFile: File get() = File(root, "index.json.bak")
    /** Files an index read only in part (or its older copy) did not list: kept, never swept. */
    internal val recoveredDir: File get() = File(root, "recovered")
    internal val pendingFile: File get() = File(root, "pending.json")
    /** The podcast queue: kept apart so a restart resumes episodes without touching music. */
    internal val podcastPendingFile: File get() = File(root, "podcasts-pending.json")
    val tmpDir: File get() = File(root, "tmp").apply { mkdirs() }

    /**
     * Off the main thread (the download queue, the car's library, a resumed download) a read that
     * lands before the index has been read waits for it: read as empty, a song already on the phone
     * would be downloaded again, or listed as not downloaded. The screens read the map as it is, and
     * redraw when the index lands.
     */
    private fun awaitIndexOffMain() {
        if (!loaded && mainThread != null && Thread.currentThread() !== mainThread) ensureLoaded()
    }

    fun isDownloaded(trackId: String): Boolean {
        if (trackId.isBlank() || ownerUnconfirmed) return false
        awaitIndexOffMain()
        // One lookup, no list or set made for it: rows of a list ask this one by one.
        if (loaded) return tracks.containsKey(trackId)
        return trackId in audioIds()
    }

    /** A lossy saved song must not intercept a FLAC-only lookup. Media3 still verifies the codec. */
    fun isPlayableDownload(trackId: String, flacOnly: Boolean): Boolean =
        isDownloaded(trackId) && (!flacOnly || tracks[trackId]?.let {
            allowsDownloadedTrackInFlacOnly(it.file, it.isEpisode)
        } == true)

    /** How long the folder's listing stands, before the index has been read. */
    private const val NAMES_TTL_MS = 1_000L
    @Volatile private var namesAt = 0L
    @Volatile private var names: Set<String> = emptySet()

    /**
     * The audio files in the downloads folder, read at most once a second: a screen asks for its
     * rows one by one, and a folder listing each time would be a disk read per row.
     */
    private fun audioIds(): Set<String> {
        val now = System.currentTimeMillis()
        if (now - namesAt < NAMES_TTL_MS) return names
        val fresh = downloadedFileIds(audioDir.list()?.asList().orEmpty())
        names = fresh
        namesAt = now
        return fresh
    }

    /**
     * The ids of [ids] that are downloaded: what the index lists, and, before the index has been
     * read (a tap in the first moment after launch), what the downloads folder holds. The folder is
     * the last word either way, so a song already on the phone is never fetched a second time.
     */
    fun present(ids: Collection<String>): Set<String> {
        if (ownerUnconfirmed) return emptySet()
        awaitIndexOffMain()
        if (loaded) return ids.filterTo(HashSet()) { tracks.containsKey(it) }
        val available = audioIds()
        return ids.filterTo(HashSet()) { it in available }
    }

    /** The ids among [ids] with a file of their own among the downloads' [names] (`<id>.<ext>`). */
    internal fun presentIn(ids: Collection<String>, names: Set<String>): Set<String> {
        if (names.isEmpty()) return emptySet()
        val available = downloadedFileIds(names)
        return ids.filterTo(HashSet()) { it in available }
    }

    /** What the UI shows for a track: downloaded, in the queue, failed… or nothing. */
    fun statusOf(trackId: String): OfflineStatus? =
        if (isDownloaded(trackId)) OfflineStatus.Done else status[trackId]

    fun add(t: OfflineTrack): Unit = synchronized(folderLock) {
        ensureLoaded()
        if (scanStatus == ScanStatus.StorageUnavailable) retryScan()
        if (ownerUnconfirmed || scanStatus == ScanStatus.StorageUnavailable || !indexWritable)
            throw IOException("download storage is not ready; retry the storage scan")
        val next = LinkedHashMap(indexed).apply { put(t.trackId, t) }
        if (!writeIndex(next)) throw IOException("could not save the download index")
        indexed[t.trackId] = t
        tracks[t.trackId] = t
        tracksSnapshot = LinkedHashMap(tracks)
        status.remove(t.trackId)
        needsSpace.remove(t.trackId)
    }

    fun remove(trackId: String): Boolean = removeBatch(listOf(trackId))

    /** A failed index write or an unknown directory never authorizes deletion. */
    internal fun removeBatch(trackIds: Collection<String>): Boolean = synchronized(folderLock) {
        if (trackIds.isEmpty()) return@synchronized true
        ensureLoaded()
        if (ownerUnconfirmed || scanStatus == ScanStatus.StorageUnavailable || !indexWritable) return@synchronized false
        val gone = trackIds.distinct().mapNotNull(indexed::get)
        if (gone.isEmpty()) return@synchronized true
        val kept = LinkedHashMap(indexed).apply { gone.forEach { remove(it.trackId) } }
        if (!writeIndex(kept)) return@synchronized false
        indexed.clear(); indexed.putAll(kept)
        val protectedAudio = kept.values.mapTo(HashSet()) { it.file }
        val protectedCovers = kept.values.mapTo(HashSet()) { it.cover }
        for (t in gone) {
            tracks.remove(t.trackId)
            if (t.file !in protectedAudio) File(audioDir, t.file).delete()
            if (t.cover.isNotBlank() && t.cover !in protectedCovers) File(coverDir, t.cover).delete()
            lyricsFile(t.trackId)?.delete()
        }
        tracksSnapshot = LinkedHashMap(tracks)
        deleted(gone)
        true
    }

    fun removeAll(): Boolean = synchronized(folderLock) {
        ensureLoaded()
        // Only metadata owned by a known index is deliberately deleted. Unidentified recoverable
        // files are never affected by this command, even when their IDs look like a valid track.
        if (!removeBatch(indexed.keys.toList())) return@synchronized false
        status.clear()
        needsSpace.clear()
        true
    }

    /**
     * Downloads [gone] were deleted: the local player's queue stops pointing at their files (see
     * LocalPlayer.downloadsDeleted), on the main thread. Their file, and the song each one is.
     */
    private fun deleted(gone: List<OfflineTrack>) {
        if (gone.isEmpty()) return
        // A player that cannot be reached (no main thread yet) never makes a delete fail.
        runCatching {
            val songs = gone.associate { Uri.fromFile(audioFile(it)).toString() to toSong(it) }
            android.os.Handler(android.os.Looper.getMainLooper()).post { com.music.spotui.di.LocalPlayer.downloadsDeleted(songs) }
        }
    }

    fun totalBytes(): Long = tracks.values.sumOf { it.bytes }

    /** What a repair of the downloads found and did. */
    data class RepairReport(
        /** Downloads checked, before any of them was dropped. */
        val checked: Int,
        /** Files that are the ones downloaded. */
        val intact: Int,
        /** Entries whose file was gone: dropped from the index (and downloaded again when asked). */
        val missing: Int,
        /** Files that were not what was downloaded: deleted, then downloaded again when asked. */
        val damaged: Int,
        /** Songs put back in the download queue. */
        val queued: Int,
        val needsRetry: Boolean = false,
    )

    /**
     * Checks every download against its file and puts the library right: an entry whose file is
     * gone leaves the index, a file that fails its length or digest check is deleted. Both are
     * downloaded again unless [redownload] is false. Blocking (it reads every file): off the main
     * thread.
     */
    fun repair(redownload: Boolean = true): RepairReport {
        val result = synchronized(folderLock) {
            if (activeDownloadWriters > 0 || retryScan() != ScanStatus.Ready)
                return RepairReport(0, 0, 0, 0, 0, needsRetry = true)
            val snapshot = indexed.values.toList()
            var missing = 0
            var damaged = 0
            var intact = 0
            val broken = mutableListOf<OfflineTrack>()
            for (track in snapshot) {
                when (OfflineIntegrity.verdict(track, audioFile(track))) {
                    FileVerdict.Intact -> intact++
                    FileVerdict.Unreadable -> return RepairReport(0, 0, 0, 0, 0, needsRetry = true)
                    FileVerdict.Missing -> { missing++; broken += track }
                    is FileVerdict.Damaged -> { damaged++; broken += track }
                }
            }
            // Keep the index + covers + lyrics while repair requests a new recording. A bad file
            // may reflect a changing mount or interrupted write; never irreversibly delete it here.
            val unreadable = broken.filter { file -> !quarantineDamaged(file) }
            if (unreadable.isNotEmpty()) return RepairReport(0, 0, 0, 0, 0, needsRetry = true)
            broken.forEach { tracks.remove(it.trackId) }
            tracksSnapshot = LinkedHashMap(tracks)
            Triple(RepairReport(snapshot.size, intact, missing, damaged, if (redownload) broken.size else 0), broken, moves)
        }
        val (report, broken, owner) = result
        inFolder(owner) {
            deleted(broken)
            if (redownload) {
                OfflineDownloader.enqueue(broken.filterNot { it.isEpisode }.map(::toSong))
                broken.filter { it.isEpisode }.forEach { PodcastDownloader.enqueue(toSong(it)) }
            }
        }
        return report
    }

    private fun quarantineDamaged(track: OfflineTrack): Boolean {
        val file = audioFile(track)
        if (definitelyAbsent(file)) return true
        return keepAside(audioDir, setOf(file.name), File(recoveredDir, "audio")) == 1
    }

    /**
     * A working internet connection (else downloaded songs play from the phone).
     *
     * The capability flag alone is not an answer: a VPN keeps NET_CAPABILITY_INTERNET with
     * nothing behind it (airplane mode on, the tunnel up), and trusting it sent a downloaded
     * song to a stream that could not play (issue #205). The stream host is probed as well.
     */
    fun isOnline(context: Context): Boolean = networkAllowed(context) && reachable(context)

    /** Non-Spotify providers do not depend on the Spotify host answering. */
    fun networkAllowed(context: Context): Boolean {
        // Offline mode, or the data saver on mobile data: the app behaves as offline.
        if (com.music.spotui.data.DataSaver.active) return false
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return false
        // Not "validated" is not offline: some VPNs, private DNS and Wi-Fi networks never pass
        // Android's check, and treating them as offline played only the downloaded songs of a
        // list, skipping all the others (issue #10).
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Where a stream would come from: the host the check below asks, since a flag proves nothing. */
    private const val STREAM_HOST = "spclient.wg.spotify.com"
    private const val PROBE_TIMEOUT_MS = 4_000
    /** How long a probe's answer stands before the next check asks again. */
    private const val REACH_TTL_MS = 15_000L
    private const val REACH_TTL_OFF_MS = 5_000L

    /** The last probe's answer; trusted until the first one comes back, as before. */
    @Volatile private var reachable = true

    /** When the last probe answered, 0 after a network change (probed again at once). */
    @Volatile private var probedAt = 0L
    private val probeLock = Any()
    private var networkGeneration = 0L
    private var probing: Long? = null
    private var pendingSocket: java.net.Socket? = null

    /** A late DNS or socket answer from an old VPN route must not invalidate the new one. */
    internal fun networkChanged() = synchronized(probeLock) {
        networkGeneration++
        probedAt = 0L
        probing = null
        reachable = true
        runCatching { pendingSocket?.close() }
        pendingSocket = null
    }

    private fun reachable(context: Context): Boolean {
        val ttl = if (reachable) REACH_TTL_MS else REACH_TTL_OFF_MS
        if (probedAt == 0L || android.os.SystemClock.elapsedRealtime() - probedAt >= ttl) probe(context)
        return reachable
    }

    private fun probe(context: Context) {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val network = cm.activeNetwork ?: return
        val generation = synchronized(probeLock) {
            if (probing != null || com.music.spotui.data.DataSaver.active) return
            networkGeneration.also { probing = it }
        }
        Thread {
            var ok = false
            try {
                if (com.music.spotui.data.DataSaver.active || cm.activeNetwork != network) return@Thread
                val all = network.getAllByName(STREAM_HOST).distinct()
                // Try both address families before retrying the first one, within a single socket budget.
                val addresses = (all.distinctBy { it.javaClass } + all).distinct().take(4)
                val end = android.os.SystemClock.elapsedRealtime() + PROBE_TIMEOUT_MS
                for ((i, address) in addresses.withIndex()) {
                    val left = (end - android.os.SystemClock.elapsedRealtime()).toInt()
                    if (left <= 0) break
                    val socket = network.socketFactory.createSocket()
                    socket.use {
                        synchronized(probeLock) {
                            if (generation != networkGeneration || com.music.spotui.data.DataSaver.active) return@Thread
                            pendingSocket = socket
                        }
                        ok = runCatching {
                            socket.connect(java.net.InetSocketAddress(address, 443), (left / (addresses.size - i)).coerceAtLeast(1))
                            true
                        }.getOrDefault(false)
                    }
                    if (ok) break
                }
            } catch (_: Exception) {
                ok = false
            } finally {
                synchronized(probeLock) {
                    if (generation == networkGeneration) {
                        if (!com.music.spotui.data.DataSaver.active && runCatching { cm.activeNetwork == network }.getOrDefault(false)) {
                            reachable = ok
                            probedAt = android.os.SystemClock.elapsedRealtime()
                        }
                        pendingSocket = null
                        probing = null
                    }
                }
            }
        }.apply { name = "offline-reach"; isDaemon = true }.start()
    }

    /** Downloaded songs, newest first. */
    fun list(): List<OfflineTrack> {
        awaitIndexOffMain()
        return tracks.values.sortedByDescending { it.addedAt }
    }

    fun audioFile(t: OfflineTrack) = File(audioDir, t.file)
    fun coverFile(t: OfflineTrack): File? = t.cover.takeIf { it.isNotBlank() }?.let { File(coverDir, it) }?.takeIf { it.isFile }

    /** For the local player (player, mini player, notification…). */
    fun toLocalTrack(t: OfflineTrack) = LocalTrack(
        id = localIdOf(t.trackId),
        uri = Uri.fromFile(audioFile(t)),
        title = t.title,
        artist = t.artist,
        album = t.album,
        durationMs = t.durationMs,
        artUri = coverFile(t)?.let { Uri.fromFile(it) } ?: Uri.parse(app.myspoti.host.android.Covers.large(t.coverUrl)),
        speech = t.isEpisode,
    )

    fun toSong(t: OfflineTrack) = SongsModel(
        id = "track:${t.trackId}".hashCode() and 0x7fffffff,
        title = t.title, album = t.album, singer = t.artist,
        coverUri = coverFile(t)?.let { Uri.fromFile(it).toString() } ?: t.coverUrl,
        // An episode is keyed "episode:<id>" and must keep that url (playback, download state);
        // it has no Spotify track id, and giving it one would send it down the track paths.
        url = if (t.isEpisode) t.trackId else "spotify:track:${t.trackId}",
        spotifyTrackId = if (t.isEpisode) "" else t.trackId,
        durationMs = t.durationMs.toInt(), albumId = t.albumId,
    )

    /** Negative, so it never collides with a MediaStore id (Local Files). */
    fun localIdOf(trackId: String): Long = -1L - (trackId.hashCode().toLong() and 0x7fffffffL)

    private val reverseIndex = LocalDownloadIndex<OfflineTrack>(::localIdOf)

    /** The downloaded track a local id plays, or null for files outside the downloads. */
    fun byLocalId(id: Long): OfflineTrack? {
        awaitIndexOffMain()
        if (id >= 0) return null
        return reverseIndex.find(tracksSnapshot, id)
    }

    /** An index read from [file]; [complete] is false when some entries could not be read. */
    internal class IndexRead(val file: File, val tracks: List<OfflineTrack>, val complete: Boolean)

    private sealed interface IndexSnapshot {
        data object Absent : IndexSnapshot
        data object Unreadable : IndexSnapshot
        data class Read(val index: IndexRead?, val raw: ByteArray) : IndexSnapshot
    }

    private fun indexSnapshot(file: File): IndexSnapshot {
        val raw = try {
            val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            if (!attrs.isRegularFile) return IndexSnapshot.Unreadable
            // A nonempty read error is not the same as valid JSON with some bad rows.
            val bytes = file.readBytes()
            if (bytes.size.toLong() != attrs.size()) return IndexSnapshot.Unreadable
            bytes
        } catch (_: NoSuchFileException) {
            return IndexSnapshot.Absent
        } catch (_: IOException) {
            return IndexSnapshot.Unreadable
        } catch (_: SecurityException) {
            return IndexSnapshot.Unreadable
        }
        val index = runCatching {
            val a = JSONArray(raw.toString(Charsets.UTF_8))
            val entries = (0 until a.length()).map { row ->
                runCatching { OfflineTrack.fromJson(a.getJSONObject(row)) }.getOrNull()?.takeIf {
                    safeFileName(it.file) && (it.cover.isBlank() || safeFileName(it.cover)) && it.trackId.isNotBlank()
                }
            }
            val complete = entries.none { it == null } && entries.filterNotNull().distinctBy { it.trackId }.size == entries.size
            IndexRead(file, entries.filterNotNull(), complete)
        }.getOrNull()
        return IndexSnapshot.Read(index, raw)
    }

    private fun safeFileName(name: String) = name.isNotBlank() && name != "." && name != ".." &&
        '/' !in name && '\\' !in name && '\u0000' !in name

    private fun definitelyAbsent(file: File): Boolean = try {
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        false
    } catch (_: NoSuchFileException) {
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private var indexWhole = false

    private fun writeIndex(entries: Map<String, OfflineTrack>): Boolean = runCatching {
        val a = JSONArray()
        entries.values.forEach { a.put(it.toJson()) }
        // Keep the last whole primary as a backup by atomic replacement, not in-place truncate.
        // Recovery from a backup must never replace that backup with the damaged primary.
        if (indexWhole) com.music.spotui.data.writeBytesSafely(backupFile, indexFile.readBytes())
        com.music.spotui.data.writeTextSafely(indexFile, a.toString())
        indexWhole = true
        true
    }.onFailure {
        runCatching { app.myspoti.host.android.Logbook.log("offline: index replacement failed; previous files retained") }
    }.getOrDefault(false)
}
