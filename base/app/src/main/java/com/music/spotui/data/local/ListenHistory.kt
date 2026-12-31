package com.music.spotui.data.local

import android.content.Context
import com.music.spotui.data.history.HistoryCovers
import com.music.spotui.data.history.HistoryFold
import com.music.spotui.data.history.ImportedPlays
import org.json.JSONObject
import java.io.File

/**
 * Every listen on this phone, whatever the source (Spotify, downloads, local files), for the
 * in-app recap and the year in review. Stays on the phone; nothing is reported to Spotify or
 * anyone else. A listen counts after 30 s, like most services.
 *
 * A record says what the listen was: its length, how much of it played, whether it was skipped,
 * whether the phone was online when it started, whether it was an episode, and the collection it
 * came from (version 2, [RECORD_VERSION]). A line from before that has none of it, and reads as
 * unknown — never as zero, never as a skip.
 */
object ListenHistory {
    enum class Source { SPOTIFY, DOWNLOAD, LOCAL }

    data class Listen(
        val atMs: Long,
        val key: String,
        val title: String,
        val artist: String,
        val album: String,
        val cover: String,
        val playedMs: Long,
        val source: Source,
        /** Each credited artist on its own, for the top artists; just the line's first one for older listens. */
        val artists: List<String> = listOf(artist.substringBefore(",").trim()),
        /**
         * The track's full length; null for a line of a record that did not keep it (version 1).
         * What the year in review asks of a listen is unknown then rather than guessed.
         */
        val durationMs: Long? = null,
        /** The uri of the collection it was played from (album, playlist, liked); blank when unknown. */
        val context: String = "",
        /** A podcast episode rather than a song; null when the record does not say. */
        val episode: Boolean? = null,
        /** The phone had a working network when the listen started; null when the record does not say. */
        val online: Boolean? = null,
        /** Read from Spotify's own streaming history rather than heard by this app (see data/history). */
        val imported: Boolean = false,
    ) {
        /** When the play started: [atMs] is when it closed, less what was heard. */
        val startedAtMs: Long
            get() = (atMs - playedMs).coerceAtLeast(0L)

        /** When the play was written down. */
        val endedAtMs: Long get() = atMs

        /**
         * It counted: at least 30 s heard and at least half the track. A skip is kept in the history
         * and says so here; the scrobblers and the Time Machine only take these.
         */
        val counted: Boolean
            get() = playedMs >= MIN_PLAYED_MS && (durationMs == null || durationMs <= 0L || playedMs * 2 >= durationMs)

        /** The share of the track that played, 0..1; null when its length is unknown. */
        val completion: Double?
            get() = durationMs?.takeIf { it > 0 }?.let { (playedMs.toDouble() / it).coerceIn(0.0, 1.0) }

        /** It ended well before the track's end; null when its length is unknown. */
        val skipped: Boolean?
            get() = durationMs?.takeIf { it > 0 }?.let { playedMs < it - SKIP_MARGIN_MS }
    }

    /** What a line without a version is: the fields added in version 2 are absent from it. */
    private const val RECORD_VERSION = 2

    /** Played this close to the track's end counts as the whole of it, so it is not a skip. */
    private const val SKIP_MARGIN_MS = 5_000L

    /**
     * The artists of a song credited as [line] ("A, B") with [ids] artist ids: split only when the
     * names and the ids agree in number, so a name with a comma in it ("Tyler, The Creator", one id)
     * stays whole.
     */
    fun artistsOf(line: String, ids: List<String>): List<String> {
        val names = line.split(", ").map { it.trim() }.filter { it.isNotEmpty() }
        return if (ids.size > 1 && names.size == ids.size) names else listOf(line.trim()).filter { it.isNotEmpty() }
    }

    const val MIN_PLAYED_MS = 30_000L

    /** Shorter than this is not a play at all (a second of the next song while a finger moves). */
    private const val RECORD_MIN_MS = 5_000L
    private var file: File? = null
    private val lock = Any()
    @Volatile private var revision = 0L
    /** The writes, one at a time and in the order they were asked for (see [record]). */
    private val writes = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "listen-history").apply { isDaemon = true }
    }

    /** Every write asked of [writes] so far has been made. */
    private fun drain() { runCatching { writes.submit {}.get() } }

    fun init(context: Context) {
        file = File(context.filesDir, "listen_history.jsonl")
    }

    fun record(listen: Listen) {
        // A skip is written too, and says [Listen.counted] false: it is the user's history.
        if (listen.playedMs < RECORD_MIN_MS || listen.title.isBlank()) return
        if (file == null) return
        val library = com.music.spotui.data.index.LibraryIndex
        val profile = library.session
        val revisionAtStart = revision
        // Written off the thread that changes the song (it was a JSON line and a file append in
        // the middle of a track change), and one write at a time in the order they were asked:
        // [park], [claim] and [clear] wait for what is already queued, so an append still in
        // flight at a sign-out cannot land in the next account's file.
        writes.execute {
            val f = file ?: return@execute
            val line = JSONObject()
                .put("v", RECORD_VERSION)
                .put("at", listen.atMs).put("key", listen.key).put("title", listen.title).put("artist", listen.artist)
                .put("album", listen.album).put("cover", listen.cover).put("ms", listen.playedMs).put("src", listen.source.name)
                .put("artists", org.json.JSONArray(listen.artists))
                .put("ctx", listen.context)
            // Written from the record's own numbers, and left out when they are unknown.
            listen.durationMs?.let { line.put("dur", it) }
            listen.completion?.let { line.put("completion", it) }
            listen.skipped?.let { line.put("skip", it) }
            listen.episode?.let { line.put("ep", it) }
            listen.online?.let { line.put("online", it) }
            synchronized(lock) {
                if (revision != revisionAtStart || library.session != profile) return@synchronized
                runCatching { f.appendText(line.toString() + "\n") }.onSuccess {
                    loaded?.let { loaded = it + listen }
                    if (listen.playedMs >= MIN_PLAYED_MS && listen.episode != true && listen.key.startsWith("spotify:track:")) {
                        library.recordPlay(listen.key, listen.atMs, profile)
                    }
                }
            }
        }
    }

    /**
     * Whether the phone had a working network when a listen started: the capability the app
     * already reads before it streams (OfflineStore), without that check's data saver — a listen
     * played from a download on a working network is still an online one.
     */
    fun online(context: Context): Boolean {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
        return cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    /** The history as last read, kept while the file only grows by [record]: not read again for every screen. */
    private var loaded: List<Listen>? = null

    /** The plays that counted, as the recap and the year in review have always read them. */
    fun all(): List<Listen> = everything().filter { it.playedMs >= MIN_PLAYED_MS }

    /** Every play kept on the phone, skips included (export, and the Time Machine's sessions). */
    fun everything(): List<Listen> = synchronized(lock) {
        loaded?.let { return it }
        val f = file ?: return emptyList()
        // The plays imported from Spotify's own history sit in a file of their own and join the
        // record here, each play once (see HistoryFold).
        val imported = ImportedPlays.read(importedOf(f))
        if (!f.exists() && imported.isEmpty()) return emptyList()
        val own = ownPlays(f)
        val list = if (imported.isEmpty()) own else HistoryFold.merge(own, imported, HistoryCovers::of)
        loaded = list
        list
    }

    /** The plays this app heard itself, as its own file keeps them. */
    private fun ownPlays(f: File): List<Listen> {
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { line ->
            runCatching {
                val o = JSONObject(line)
                val artist = o.optString("artist")
                val artists = o.optJSONArray("artists")?.let { a -> List(a.length()) { a.getString(it) } }?.filter { it.isNotBlank() }
                // Absent means unknown (a version 1 line, or one written without it): never false.
                fun flag(name: String): Boolean? = if (o.has(name)) o.optBoolean(name) else null
                Listen(o.getLong("at"), o.getString("key"), o.getString("title"), artist, o.optString("album"),
                    o.optString("cover"), o.getLong("ms"), Source.valueOf(o.optString("src", "SPOTIFY")),
                    artists?.ifEmpty { null } ?: listOf(artist.substringBefore(",").trim()),
                    durationMs = o.optLong("dur", 0L).takeIf { it > 0L }, context = o.optString("ctx"),
                    episode = flag("ep"), online = flag("online"))
            }.getOrNull()
        }
    }

    // ── Plays imported from Spotify's "Extended streaming history" ──

    private fun importedOf(record: File) = File(record.parentFile, record.name.removeSuffix(".jsonl") + ".imported.tsv")

    /** What an import did: [added] plays are new, [alreadyHere] were in the record before it. */
    internal class Imported(val added: Int, val alreadyHere: Int)

    /** The account the record belongs to now, for an import to name (see [addImported]). */
    internal fun account(): String? = synchronized(lock) { ownerKey() }

    /** How many plays of the record came from an import. */
    fun importedCount(): Int = everything().count { it.imported }

    /**
     * Joins [plays] to the record of [account]; null, and nothing changed, when another account
     * took over since or the file could not be written. This app's own file is never touched, so
     * [removeImported] puts the record back exactly as it was.
     */
    internal fun addImported(account: String?, plays: List<Listen>): Imported? {
        drain()
        return synchronized(lock) {
            val f = file ?: return@synchronized null
            if (ownerKey() != account) return@synchronized null
            val before = everything().count { it.imported }
            val target = importedOf(f)
            val all = HistoryFold.distinct(ImportedPlays.read(target) + plays)
            if (runCatching { ImportedPlays.write(target, all) }.isFailure) return@synchronized null
            loaded = null
            val added = (everything().count { it.imported } - before).coerceAtLeast(0)
            Imported(added, (HistoryFold.distinct(plays).size - added).coerceAtLeast(0))
        }
    }

    /** Takes every imported play out of the record of [account] again. False when it could not. */
    internal fun removeImported(account: String?): Boolean {
        drain()
        return synchronized(lock) {
            val f = file ?: return@synchronized false
            if (ownerKey() != account || !erase(importedOf(f))) return@synchronized false
            loaded = null
            true
        }
    }

    /** The covers found since are read into the record the next time it is asked for. */
    internal fun coversChanged() = synchronized(lock) { loaded = null }

    /** The callback must only queue work. Holding the lock orders this snapshot with appends. */
    internal fun readOwnedHistory(account: String, accept: (Long, List<Listen>) -> Unit) {
        synchronized(lock) { if (ownerKey() == account) accept(revision, all()) }
    }
    internal fun isRevision(value: Long): Boolean = revision == value

    fun clear(
        keepOwner: Boolean = false,
        expectedOwner: String? = null,
        verified: () -> Unit = {},
    ): Boolean {
        drain()
        return synchronized(lock) {
            val priorOwner = ownerKey()
            // Account switches cannot turn a delayed clear into a delete of the new owner's data.
            if (priorOwner != expectedOwner && (keepOwner || priorOwner != null)) {
                return@synchronized false
            }
            if (!erase(file) || !erase(file?.let(::importedOf))) return@synchronized false
            loaded = null
            revision++
            verified()
            keepOwner || erase(owner())
        }
    }

    private fun erase(target: File?): Boolean {
        if (target == null) return true
        return runCatching {
            if (!target.isDirectory && target.delete()) return@runCatching true
            val parent = target.parentFile ?: return@runCatching false
            parent.list()?.none { it == target.name }
                ?: (parent.parentFile?.list()?.none { it == parent.name } == true)
        }.getOrDefault(false)
    }

    /*
     * The history belongs to the account it was heard on, as the downloads do (OfflineAccounts): on an
     * account switch it is put aside under that account's key (`listen-history/<key>.jsonl`) and the
     * next account's comes back. A history from before has no owner and goes to the first account read.
     */
    private fun owner(): File? = file?.let { File(it.parentFile, "listen_history.owner") }
    private fun parked(key: String): File? = file?.let { File(it.parentFile, "listen-history/$key.jsonl") }
    private fun ownerKey(): String? = owner()?.takeIf { it.isFile }?.let { runCatching { it.readText().trim() }.getOrNull() }?.ifBlank { null }

    internal fun ownedBy(key: String): Boolean = synchronized(lock) { ownerKey() == key }

    /** [from] is put after what [to] already holds (a copy left by an earlier move that went wrong), then removed. */
    private fun moveInto(from: File, to: File) {
        to.parentFile?.mkdirs()
        if (!to.exists() && from.renameTo(to)) return
        to.appendText(from.readText())
        from.delete()
    }

    /** The record at [from] and the plays imported beside it, both to [to]. */
    private fun moveRecord(from: File, to: File) {
        if (from.exists()) moveInto(from, to)
        importedOf(from).takeIf { it.exists() }?.let { moveInto(it, importedOf(to)) }
    }

    /** Leaving the account [key] (its stamp wins): its history goes aside, the next account starts with none. */
    fun park(key: String?) {
        drain()
        synchronized(lock) {
            val f = file ?: return@synchronized
            val owner = ownerKey() ?: key ?: "unclaimed-${System.currentTimeMillis()}"
            // Never orphan existing history if moving it failed.
            runCatching { moveRecord(f, parked(owner)!!) }.onSuccess { owner()?.delete() }
            loaded = null
            revision++
        }
    }

    /** The account [key] is signed in: its own history is the one shown; one with no owner yet becomes its own. */
    fun claim(key: String) {
        drain()
        synchronized(lock) {
            val f = file ?: return@synchronized
            val owner = ownerKey()
            if (owner == key) return@synchronized
            runCatching {
                if (owner != null) moveRecord(f, parked(owner)!!)
                parked(key)?.let { moveRecord(it, f) }
                owner()?.writeText(key)
            }
            loaded = null
            revision++
        }
    }

    /** The account [key] is removed from the phone: its history put aside goes with it. */
    fun forget(key: String): Boolean {
        if (!com.music.spotui.data.index.ProfileIndexStore.validKey(key)) return false
        drain()
        return synchronized(lock) {
            val imported = erase(parked(key)?.let(::importedOf))
            erase(parked(key)) && imported
        }
    }

    data class Ranked(val name: String, val subtitle: String, val cover: String, val count: Int, val minutes: Long)

    data class Recap(
        val listens: Int,
        val minutes: Long,
        val bySource: Map<Source, Long>,
        val topTracks: List<Ranked>,
        val topArtists: List<Ranked>,
        val topAlbums: List<Ranked>,
    )

    /** One calendar week of listening: its first day (local midnight, epoch ms) and the minutes played in it. */
    data class Week(val startMs: Long, val minutes: Long)

    /** Minutes per week over the last [weeks] calendar weeks, oldest first, the current week last. */
    fun weekly(weeks: Int = 8, nowMs: Long = System.currentTimeMillis()): List<Week> = weekly(all(), weeks, nowMs)

    /**
     * Groups [listens] by calendar week (weeks start on the locale's first day, in [zone]); the
     * current, unfinished week is last. Weeks without listens count 0.
     */
    fun weekly(
        listens: List<Listen>,
        weeks: Int,
        nowMs: Long,
        zone: java.util.TimeZone = java.util.TimeZone.getDefault(),
        firstDayOfWeek: Int = java.util.Calendar.getInstance().firstDayOfWeek,
    ): List<Week> {
        val cal = java.util.Calendar.getInstance(zone).apply {
            this.firstDayOfWeek = firstDayOfWeek
            timeInMillis = nowMs
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            while (get(java.util.Calendar.DAY_OF_WEEK) != firstDayOfWeek) add(java.util.Calendar.DAY_OF_MONTH, -1)
        }
        // Week starts, newest first; calendar arithmetic keeps daylight-saving weeks right.
        val starts = (0 until weeks).map { i ->
            if (i > 0) cal.add(java.util.Calendar.WEEK_OF_YEAR, -1)
            cal.timeInMillis
        }.reversed()
        val ends = starts.drop(1) + Long.MAX_VALUE
        return starts.indices.map { i ->
            val ms = listens.filter { it.atMs >= starts[i] && it.atMs < ends[i] && it.atMs <= nowMs }.sumOf { it.playedMs }
            Week(starts[i], ms / 60_000)
        }
    }

    /** Every credited artist of a listen counts it, not only the first one on the line. */
    internal fun rankArtists(list: List<Listen>): List<Ranked> = list
        .flatMap { l -> l.artists.filter { it.isNotBlank() }.map { it to l } }
        .groupBy({ it.first }, { it.second })
        .map { (name, l) -> Ranked(name, "", l.first().cover, l.size, l.sumOf { it.playedMs } / 60_000) }
        .sortedWith(compareByDescending<Ranked> { it.count }.thenByDescending { it.minutes })
        .take(10)

    /** Totals and top lists for listens since [sinceMs]. */
    fun recap(sinceMs: Long): Recap {
        val list = all().filter { it.atMs >= sinceMs }
        fun rank(group: (Listen) -> String, subtitle: (Listen) -> String) = list.groupBy(group)
            .filterKeys { it.isNotBlank() }
            .map { (name, l) -> Ranked(name, subtitle(l.first()), l.first().cover, l.size, l.sumOf { it.playedMs } / 60_000) }
            .sortedWith(compareByDescending<Ranked> { it.count }.thenByDescending { it.minutes })
            .take(10)
        return Recap(
            listens = list.size,
            minutes = list.sumOf { it.playedMs } / 60_000,
            bySource = list.groupBy { it.source }.mapValues { (_, l) -> l.sumOf { it.playedMs } / 60_000 },
            topTracks = rank({ it.title + "\u0000" + it.artist }, { it.artist }).map { it.copy(name = it.name.substringBefore('\u0000')) },
            topArtists = rankArtists(list),
            topAlbums = rank({ it.album }, { it.artist }),
        )
    }
}
