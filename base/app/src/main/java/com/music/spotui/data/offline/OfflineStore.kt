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
    private val lock = Any()

    /** Downloaded songs by Spotify track id; every screen reads this. */
    val tracks: SnapshotStateMap<String, OfflineTrack> = mutableStateMapOf()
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
            val plain = ensureLoaded()
            // The media cache is brought within its budget behind the launch, off the main thread.
            runCatching { MediaCachePrune.sweepLater(context.applicationContext) }
            // Songs downloaded before encryption existed: encrypted once, in the background. One file at a
            // time under [folderLock], and not after the folder was moved (another account's in its place,
            // where a file of the same name would be read as this one's): what is left goes at the next launch.
            val start = moves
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

    /** Held while the index is read, so [reopen]'s and the launch's reads never run into each other. */
    private val loadLock = Any()

    /**
     * Reads the index if that has not happened yet, and returns the audio files of the songs found
     * (the oldest of them are encrypted). Blocks its caller, which is never the main thread: what
     * is about to change the downloads must not do so on top of an index not read yet.
     */
    private fun ensureLoaded(): List<File> = synchronized(loadLock) {
        if (loaded) return emptyList()
        load(root)
    }

    /** Held while a downloaded file is encrypted in place, and while the downloads folder is moved. */
    private val folderLock = Any()
    /** How many times the downloads folder was moved (see [moving]). */
    @Volatile private var moves = 0

    /** Runs [block], which moves the downloads folder (OfflineAccounts), never during a file's encryption. */
    internal fun <T> moving(block: () -> T): T = synchronized(folderLock) {
        synchronized(loadLock) { moves++; block() }
    }

    /** Keep asynchronous removal scoped to the downloads folder where the tap happened. */
    internal val folderGeneration: Int get() = moves
    internal fun inFolder(generation: Int, block: () -> Unit) {
        synchronized(folderLock) { if (moves == generation) block() }
    }

    /** Reads the downloads folder again on IO: another account's downloads were put in its place. */
    fun reopen(context: Context) {
        status.clear()
        needsSpace.clear()
        // Waits for a launch read still in flight, then reads the folder now in place.
        synchronized(loadLock) { load(File(context.filesDir, "offline")) }
    }

    /**
     * Reads the downloads in [dir] into [tracks]; returns the audio files of the songs found.
     *
     * The files are the source of truth: an index entry whose file is gone, or is not the file that
     * was written, is not downloaded any more, so a restore that brought the index back without the
     * audio never claims songs it cannot play. Only an index read in full, from the index itself,
     * is trusted to say a file is a leftover; anything it does not list is kept aside, never swept.
     */
    internal fun load(dir: File): List<File> {
        root = dir
        tracks.clear()
        reverseIndex.clear()
        namesAt = 0L
        names = emptySet()
        audioDir.mkdirs(); coverDir.mkdirs()
        val read = readIndex(indexFile) ?: run {
            if (indexFile.exists()) {
                indexFile.copyTo(File(root, "index.corrupt-${System.currentTimeMillis()}.json"), overwrite = true)
                runCatching { android.util.Log.w("Offline", "download index unreadable; using the backup, no file deleted") }
            }
            readIndex(backupFile)
        }
        // Only an index file that is there, read in full, may say a file is a leftover. An index
        // that is gone (a restore that brought the files back alone) lists nothing: the files are
        // kept aside rather than swept.
        val trusted = read != null && read.complete && read.file == indexFile && indexFile.isFile
        // The index on storage is the one just read whole (or none is): what [writeIndex] may copy as a backup.
        indexWhole = trusted
        val files = audioDir.listFiles()?.filter { it.isFile }?.associate { it.name to it.length() } ?: emptyMap()
        val result = OfflineRestore.reconcile(read?.tracks.orEmpty(), files)
        tracks.putAll(result.tracks.associateBy { it.trackId })
        // The index is read in full from here on: a change ([ensureLoaded]) never reads it again.
        loaded = true
        val names = result.tracks.map { it.file }.toSet()
        val covers = result.tracks.map { it.cover }.toSet()
        if (trusted) {
            // An entry whose file is gone (or is not the file written) is no longer a download.
            if (result.dropped.isNotEmpty()) writeIndex()
            result.strays.forEach { File(audioDir, it).delete() }
            coverDir.listFiles()?.forEach { if (it.name !in covers) it.delete() }
            val lyrics = result.tracks.map { lyricsName(it.trackId) }.toSet()
            lyricsDir.listFiles()?.forEach { if (it.name !in lyrics) it.delete() }
        } else {
            val aside = keepAside(audioDir, names, File(recoveredDir, "audio")) +
                keepAside(coverDir, covers, File(recoveredDir, "covers"))
            if (aside > 0) runCatching {
                app.myspoti.host.android.Logbook.log("offline: download index not read in full; $aside files the index does not list kept in ${recoveredDir.name}/")
            }
            if (read != null && read.complete) writeIndex()
        }
        return result.tracks.map { File(audioDir, it.file) }
    }

    /**
     * Moves the files of [from] not in [listed] to [to], under another name when one is in the way;
     * returns how many. A file that cannot be moved stays where it is.
     */
    private fun keepAside(from: File, listed: Set<String>, to: File): Int =
        from.listFiles()?.filter { it.name !in listed }?.count { f ->
            to.mkdirs()
            val target = File(to, f.name).takeUnless { it.exists() } ?: File(to, "${System.currentTimeMillis()}-${f.name}")
            f.renameTo(target)
        } ?: 0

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
        if (trackId.isBlank()) return false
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

    fun add(t: OfflineTrack) {
        ensureLoaded()
        synchronized(lock) {
            tracks[t.trackId] = t
            status.remove(t.trackId)
            needsSpace.remove(t.trackId)
            writeIndex()
        }
    }

    fun remove(trackId: String) = removeBatch(listOf(trackId))

    /** A single ordered index replacement and one local queue reconciliation per collection. */
    internal fun removeBatch(trackIds: Collection<String>) {
        if (trackIds.isEmpty()) return
        ensureLoaded()
        synchronized(lock) {
            val gone = trackIds.mapNotNull { tracks.remove(it) }
            if (gone.isEmpty()) return
            for (t in gone) {
                File(audioDir, t.file).delete()
                if (t.cover.isNotBlank()) File(coverDir, t.cover).delete()
                lyricsFile(t.trackId)?.delete()
            }
            writeIndex()
            deleted(gone)
        }
    }

    fun removeAll() {
        ensureLoaded()
        synchronized(lock) {
            val all = tracks.values.toList()
            tracks.clear()
            status.clear()
            needsSpace.clear()
            audioDir.listFiles()?.forEach { it.delete() }
            coverDir.listFiles()?.forEach { it.delete() }
            lyricsDir.listFiles()?.forEach { it.delete() }
            writeIndex()
            deleted(all)
        }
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
    )

    /**
     * Checks every download against its file and puts the library right: an entry whose file is
     * gone leaves the index, a file that fails its length or digest check is deleted. Both are
     * downloaded again unless [redownload] is false. Blocking (it reads every file): off the main
     * thread.
     */
    fun repair(redownload: Boolean = true): RepairReport {
        ensureLoaded()
        val broken = mutableListOf<OfflineTrack>()
        var intact = 0
        var missing = 0
        var damaged = 0
        synchronized(lock) {
            tracks.values.toList().forEach { t ->
                when (val v = OfflineIntegrity.verdict(t, audioFile(t))) {
                    FileVerdict.Intact -> intact++
                    FileVerdict.Missing -> { missing++; broken += t }
                    is FileVerdict.Damaged -> {
                        damaged++
                        // A file that is not the song would only be found here again: it goes.
                        audioFile(t).delete()
                        broken += t
                    }
                }
            }
            if (broken.isNotEmpty()) {
                broken.forEach { tracks.remove(it.trackId) }
                writeIndex()
            }
        }
        // The local player keeps playing the song it has open: a repair never cuts it (see [deleted]).
        deleted(broken)
        val again = broken.filter { redownload }
        if (again.isNotEmpty()) {
            OfflineDownloader.enqueue(again.filterNot { it.isEpisode }.map(::toSong))
            again.filter { it.isEpisode }.forEach { PodcastDownloader.enqueue(toSong(it)) }
        }
        return RepairReport(tracks.size + broken.size, intact, missing, damaged, again.size)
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
        return reverseIndex.find(tracks.toMap(), id)
    }

    /** An index read from [file]; [complete] is false when some entries could not be read. */
    internal class IndexRead(val file: File, val tracks: List<OfflineTrack>, val complete: Boolean)

    /** [file] read, an empty index when it does not exist, null when it cannot be parsed. */
    internal fun readIndex(file: File): IndexRead? {
        if (!file.exists()) return if (file == indexFile && !backupFile.exists()) IndexRead(file, emptyList(), true) else null
        return runCatching {
            val a = JSONArray(file.readText())
            val all = (0 until a.length()).map { runCatching { OfflineTrack.fromJson(a.getJSONObject(it)) }.getOrNull() }
            IndexRead(file, all.filterNotNull(), all.none { it == null })
        }.getOrNull()
    }

    /**
     * The copy of the index on storage is one this session wrote, or read whole: it is known
     * complete, so [writeIndex] copies it to the backup instead of reading and parsing it again
     * (that parse was a whole index read per downloaded song added or removed).
     */
    @Volatile private var indexWhole = false

    private fun writeIndex() {
        val a = JSONArray()
        tracks.values.forEach { a.put(it.toJson()) }
        // Only an index known whole is worth keeping as the backup: a damaged one must not replace it.
        val whole = indexWhole || (indexFile.exists() && readIndex(indexFile)?.complete == true)
        if (whole) indexFile.copyTo(backupFile, overwrite = true)
        indexWhole = false
        // A failed write keeps the last good index (and its backup) rather than a half-moved one.
        runCatching { com.music.spotui.data.writeTextSafely(indexFile, a.toString()) }
            .onSuccess { indexWhole = true }
            .onFailure { app.myspoti.host.android.Logbook.log("offline: index not saved: ${it.message}") }
    }
}
