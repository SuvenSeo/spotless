package com.music.spotui.extensions

import android.net.Uri
import android.os.SystemClock
import app.myspoti.extensions.AudioStream
import app.myspoti.extensions.TrackInfo
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.di.LocalPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * The `audio-source` hook: a list's songs play in Myspoti's own player, like downloads, from
 * where an extension says their audio is (docs/extensions/API.md §3). Each song is a
 * `myspoti-ext://track/<id>?…` item; the player's data source ([resolve]) asks the extensions
 * when it opens it, on its loading thread. A song no extension has audio for is played by Spotify.
 */
object ExtensionAudio {
    const val SCHEME = "myspoti-ext"

    internal class FlacLookupBlocked(val reason: SourceFailure) : Exception(reason.label)

    private fun preferFlac(): Boolean = com.music.spotui.data.preferences.StrictLosslessPref.on &&
        (com.music.spotui.data.preferences.StrictLosslessPref.onlyOn || Extensions.sessionSource.value != SPOTIFY_SOURCE)

    private fun mayRetryLookup(): Boolean = preferFlac() && !com.music.spotui.data.DataSaver.active
    /**
     * An answer is reused for seeks and replays a while, then asked again (addresses expire): at
     * most this long, less when the extension says when it expires ([AudioStream.expiresInMs]).
     */
    private const val KEEP_MS = 10 * 60_000L

    private class Known(
        val stream: AudioStream,
        val at: Long = SystemClock.elapsedRealtime(),
        val representation: String = java.util.UUID.randomUUID().toString(),
    ) {
        val fresh get() = SystemClock.elapsedRealtime() - at in 0 until stream.keepMs(KEEP_MS)
    }
    private val known = AudioAnswerMemory<Known>(128) { it.fresh }

    /** Existing provider requests cannot repopulate answers after sign-out, disable or replacement. */
    fun forgetAll() {
        known.invalidate()
        answers.intValue++
    }

    /**
     * Drops the answers kept for every song but [playing] (the audio sources changed: the songs
     * after it are asked again, in the new order; the one playing keeps its stream for seeks).
     */
    fun forgetAllBut(playing: String?) {
        known.invalidate(playing)
        answers.intValue++
    }

    fun uri(s: SongsModel): Uri = Uri.Builder().scheme(SCHEME).authority("track").appendPath(s.spotifyTrackId)
        .appendQueryParameter("title", s.title).appendQueryParameter("artist", s.singer)
        .appendQueryParameter("album", s.album).appendQueryParameter("duration", s.durationMs.toString())
        .appendQueryParameter("cover", s.coverUri).build()

    private fun track(u: Uri): TrackInfo = Extensions.trackInfo(
        u.lastPathSegment.orEmpty(), u.getQueryParameter("title").orEmpty(), u.getQueryParameter("artist").orEmpty(),
        u.getQueryParameter("album").orEmpty(), u.getQueryParameter("duration")?.toLongOrNull() ?: 0, u.getQueryParameter("cover"),
    )

    /**
     * Where the sound of [t] comes from, for the player: "<extension> · FLAC · 24-bit · 96 kHz" for
     * a stream (the name in its manifest, then the quality it announced, nothing it did not say),
     * "Downloaded · <FLAC, MP3…> · <source> · <extension>" for a download; "" for the phone's own files and while
     * the stream's answer is not known yet.
     */
    fun sourceLabel(t: LocalTrack, downloaded: String): String {
        OfflineStore.byLocalId(t.id)?.takeIf { t.uri.scheme == "file" }?.let { o ->
            return listOfNotNull(downloaded, o.file.substringAfterLast('.', "").uppercase().ifBlank { null }, o.source.ifBlank { null }, extensionName(o.providerId)).distinct().joinToString(" · ")
        }
        if (t.uri.scheme != SCHEME) return ""
        val s = known[t.uri.lastPathSegment.orEmpty()]?.stream ?: return ""
        return listOfNotNull(extensionName(s.providerId), s.qualityLabel()).joinToString(" · ")
    }

    /** The name (from its manifest) of the extension streaming [t], or null (a file, not answered yet). */
    fun streamedBy(t: LocalTrack): String? =
        t.uri.takeIf { it.scheme == SCHEME }?.let { known[it.lastPathSegment.orEmpty()]?.stream?.providerId }?.let(::extensionName)

    private fun extensionName(id: String?): String? = id?.let {
        Extensions.registry.value.find(it)?.name
            ?: if (it.startsWith("addon:") || it.startsWith("module:")) {
                val cfgId = it.substringAfter(':').substringBefore(':')
                com.music.spotui.extensions.opensources.OpenSourceStore.configs.value.firstOrNull { c -> c.id == cfgId }?.displayName
            } else null
    }

    /** Bumped with each answer kept: the player's source line reads it to show an answer that came after the song changed. */
    val answers = androidx.compose.runtime.mutableIntStateOf(0)

    private fun keep(request: AudioAnswerMemory.Request, stream: AudioStream): Boolean {
        if (!known.put(request, Known(stream))) return false
        answers.intValue++
        return true
    }

    /** One-way migration: v15 stored short-lived URLs, manifests and headers. Never read them back. */
    internal fun discardLegacyAnswers(context: android.content.Context) {
        runCatching { context.deleteSharedPreferences("extension_answers") }
    }

    /** [stream], from the source picked for it in the player (SongPlayer.switchSource), is the song [trackId]'s audio from now on. */
    fun use(trackId: String, stream: AudioStream) {
        val request = known.request(trackId)
        asking.remove(request)
        keep(request, stream)
    }

    private val warming = ConcurrentHashMap.newKeySet<AudioAnswerMemory.Request>()

    /** How long a song asked right after launch waits for the extensions to finish starting. */
    private const val START_WAIT_MS = 20_000L

    /** Taps being answered ([playList]): asking ahead waits, the extension's one thread is theirs. */
    private val picking = java.util.concurrent.atomic.AtomicInteger()

    /**
     * A page just opened: the first of its [songs] are asked ahead, and a DASH answer's index and
     * first segment fetched, so a tap starts at once. 3 songs on Wi-Fi, 1 on mobile data; none
     * offline or with the data saver on. A song asked a moment ago is not asked again.
     */
    suspend fun warm(songs: List<SongsModel>) {
        // Opening a page must not start a batch of short requests ahead of a manual FLAC tap.
        if (com.music.spotui.data.preferences.StrictLosslessPref.on) return
        if (!Extensions.hasAudioSource() || com.music.spotui.data.DataSaver.active || !OfflineStore.networkAllowed(com.music.spotui.di.Graph.app)) return
        if (com.music.spotui.di.SongPlayer.activeDevice.value != null) return
        val hasCanonical = Extensions.registry.value.find("audio.lossless.flac")?.enabled == true
        val count = if (com.music.spotui.data.DataSaver.metered) (if (hasCanonical) 0 else 1) else (if (hasCanonical) 1 else 3)
        if (count == 0) return
        songs.asSequence()
            .filter { it.spotifyTrackId.isNotBlank() && it.playable && !playableDownload(it.spotifyTrackId) }
            .filter { known[it.spotifyTrackId]?.fresh != true }
            .take(count).toList()
            .forEach { s ->
                // A tap came meanwhile: its song is asked, not these (a slow source held the tap
                // behind three asks ahead of up to 15 s each, seen with a large Liked Songs).
                if (picking.get() > 0) return
                val request = known.request(s.spotifyTrackId)
                if (!warming.add(request)) return@forEach
                try {
                    val a = withContext(Dispatchers.IO) {
                        Extensions.audio(Extensions.trackInfo(s.spotifyTrackId, s.title, s.singer, s.album, s.durationMs.toLong(), s.coverUri), timeoutMs = Extensions.PICK_AUDIO_MS, ahead = true)
                    } ?: return@forEach
                    if (!keep(request, a)) return@forEach
                    a.manifest?.let { m ->
                        withContext(Dispatchers.IO) {
                            runCatching { com.music.spotui.data.offline.DashLive.open(m, a.headers, com.music.spotui.data.offline.OfflineDownloader.DownloadUa).warm() }
                        }
                    }
                } finally {
                    warming.remove(request)
                }
            }
    }

    /** The extension that gave the audio of the song with Spotify id [trackId] last, or null. */
    fun providerOf(trackId: String): String? = known[trackId]?.stream?.providerId

    /** The answer kept for the song [trackId] (what the extension announced about its audio), or null. */
    fun streamOf(trackId: String): AudioStream? = known[trackId]?.stream

    /** The quality the extension announced for the song [trackId] ("FLAC · 24-bit · 96 kHz"), or null. */
    fun qualityOf(trackId: String): String? = known[trackId]?.stream?.qualityLabel()

    /** The length the extension announced for the song [trackId]'s audio, ms, or null (none said, not answered). */
    fun announcedLengthOf(trackId: String): Long? = known[trackId]?.stream?.durationMs

    /** How the audio of the song [trackId] comes, for the diagnostic ("dash", "url audio/flac"), or null. */
    fun deliveryOf(trackId: String): String? =
        known[trackId]?.stream?.let { if (it.manifest != null) "dash" else "url ${it.mimeType ?: "untyped"}" }

    /**
     * For the player's data source: the audio of a `myspoti-ext:` item, or null. Blocks.
     * [again]: the answer kept is dropped and the extensions are asked anew (its address was refused).
     * [ahead]: asked before the song plays (the extension is told so).
     */
    fun resolve(
        u: Uri, again: Boolean = false, ahead: Boolean = false, excludedProviders: Set<String> = emptySet(),
        refreshRefusedUrl: Boolean = again,
    ): AudioStream? =
        (resolveResult(u, again, ahead, excludedProviders, refreshRefusedUrl) as? LosslessLookupRecovery.Result.Offered)?.value

    /** Media3 receives this occurrence's reason with its load error. Speculation and a later
     * occurrence of the same recording cannot grant or consume that evidence. */
    internal fun resolveForPlayback(u: Uri): AudioStream =
        when (val answer = resolveResult(u, retryLookup = true)) {
            is LosslessLookupRecovery.Result.Offered -> answer.value
            is LosslessLookupRecovery.Result.Unavailable -> throw NoAudioException(answer.reason.label, reason = answer.reason)
        }

    private fun resolveResult(
        u: Uri,
        again: Boolean = false,
        ahead: Boolean = false,
        excludedProviders: Set<String> = emptySet(),
        refreshRefusedUrl: Boolean = again,
        retryLookup: Boolean = false,
    ): LosslessLookupRecovery.Result<AudioStream> {
        val key = u.lastPathSegment.orEmpty()
        val request = known.request(key)
        if (again) {
            known.remove(request)
            // An expired address and a dropped connection are not the same failure.
            Extensions.noteAttempt(key) { it.copy(fallback = if (refreshRefusedUrl) {
                "asked the extensions again: its address was refused (expired or gone)"
            } else {
                "asked the extensions again after playback failed"
            }) }
        }
        known[key]?.takeIf { it.fresh && admits(it.stream) }?.let { return LosslessLookupRecovery.Result.Offered(it.stream) }
        // A speculative answer may help this play, but a speculative failure never counts.
        if (!again) asking[request]?.let { pending ->
            val playable = try {
                pending.get(Extensions.AUDIO_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: java.util.concurrent.TimeoutException) {
                null
            } catch (_: java.util.concurrent.ExecutionException) {
                null
            }
            // An interrupted loader must not turn cancellation into a new provider request.
            if (known.current(request))
                playable?.takeIf(::admits)?.let { return LosslessLookupRecovery.Result.Offered(it) }
        }
        val mine = java.util.concurrent.CompletableFuture<AudioStream?>()
        val existing = if (!again) asking.putIfAbsent(request, mine) else { asking[request] = mine; null }
        if (existing != null) {
            val playable = try {
                existing.get(Extensions.AUDIO_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            } catch (_: java.util.concurrent.TimeoutException) {
                null
            } catch (_: java.util.concurrent.ExecutionException) {
                null
            }
            if (known.current(request)) {
                playable?.takeIf(::admits)?.let { return LosslessLookupRecovery.Result.Offered(it) }
            }
            // Existing lookup finished without an admissible stream; claim a fresh slot once.
            asking[request] = mine
        }
        return executeLookup(u, request, retryLookup, ahead, again, excludedProviders, refreshRefusedUrl, mine)
    }

    private fun executeLookup(
        u: Uri,
        request: AudioAnswerMemory.Request,
        retryLookup: Boolean,
        ahead: Boolean,
        again: Boolean,
        excludedProviders: Set<String>,
        refreshRefusedUrl: Boolean,
        mine: java.util.concurrent.CompletableFuture<AudioStream?>,
    ): LosslessLookupRecovery.Result<AudioStream> {
        return try {
            val answer = runBlocking(Dispatchers.IO) {
                askForAudio(track(u), retryLookup && !ahead && !again && mayRetryLookup(), ahead, excludedProviders,
                    refreshRefusedUrl, isCurrent = { asking[request] === mine && known.current(request) && mayRetryLookup() })
            }
            val offered = (answer as? LosslessLookupRecovery.Result.Offered)?.value
            val current = known.current(request)
            if (offered != null && current && asking[request] === mine) keep(request, offered)
            mine.complete(offered.takeIf { current })
            if (current) answer else throw java.io.InterruptedIOException("Audio source changed")
        } catch (t: Throwable) {
            mine.complete(null); throw t
        } finally {
            asking.remove(request, mine)
        }
    }

    /** Cache reads pin this exact answer. A refresh, even from the same provider, takes a new key. */
    internal data class CacheRepresentation(val trackId: String, val token: String, val stream: AudioStream)

    internal fun cacheRepresentation(trackId: String): CacheRepresentation? = known[trackId]
        ?.takeIf { it.fresh && admits(it.stream) }
        ?.let { CacheRepresentation(trackId, it.representation, it.stream) }

    /** Lookups through the same existing providers, using the old first window and a
     * bounded second window only if a selected lossless lookup failed quickly. */
    private suspend fun askForAudio(
        info: TrackInfo,
        recover: Boolean,
        ahead: Boolean = false,
        excludedProviders: Set<String> = emptySet(),
        refreshRefusedUrl: Boolean = false,
        isCurrent: () -> Boolean = { true },
    ): LosslessLookupRecovery.Result<AudioStream> = LosslessLookupRecovery.lookUp(
        recover, SystemClock::elapsedRealtime, isCurrent,
        onRetry = { app.myspoti.host.android.Logbook.log("audio: one short lookup retry after " + it.label) },
    ) { retryBudget ->
        var reason = SourceFailure.UNVERIFIED
        val stream = Extensions.audio(info, timeoutMs = retryBudget ?: Extensions.AUDIO_MS, ahead = ahead,
            excludedProviders = excludedProviders, refreshRefusedUrl = refreshRefusedUrl, onFailure = { reason = it })
        if (stream != null && admits(stream)) LosslessLookupRecovery.Result.Offered(stream)
        else LosslessLookupRecovery.Result.Unavailable(reason)
    }

    private const val STRICT_PICK_MS = 38_000L

    private fun admits(stream: AudioStream) = LosslessRoutePolicy.accept(
        LosslessRoutePolicy.requiresFlac(com.music.spotui.data.preferences.StrictLosslessPref.on, stream.providerId), stream,
    )

    private fun playableDownload(trackId: String): Boolean =
        OfflineStore.isPlayableDownload(trackId, com.music.spotui.data.preferences.StrictLosslessPref.onlyOn)

    private val asking = ConcurrentHashMap<AudioAnswerMemory.Request, java.util.concurrent.CompletableFuture<AudioStream?>>()

    /**
     * Plays [songs] from [picked] in the local player when an extension has the picked song's
     * audio (asked first, so a miss falls back to Spotify at once); the rest of [songs] is the
     * queue (see [AudioRoute.queue]). Downloaded songs play from their file, the picked one without
     * the extensions being asked. False: no extension
     * had it, the caller plays through Spotify. [isLatest] false once the answer came: a newer
     * song was asked for meanwhile, nothing plays (see SongPlayer.playThroughExtensions).
     * [startMs]: where in the picked song it starts (a resume).
     */
    suspend fun playList(
        songs: List<SongsModel>, picked: SongsModel, context: String, shuffle: Boolean, contextUri: String = "",
        isLatest: () -> Boolean = { true }, startMs: Long = 0L,
    ): Boolean {
        if (picked.spotifyTrackId.isBlank()) return false
        // A chosen remote route or explicitly selected Spotify is not an automatic fallback.
        if (!com.music.spotui.data.preferences.StrictLosslessPref.onlyOn && com.music.spotui.di.SongPlayer.activeDevice.value != null) return false
        if (!playableDownload(picked.spotifyTrackId)) {
            if (!com.music.spotui.data.preferences.StrictLosslessPref.onlyOn && Extensions.sessionSource.value == SPOTIFY_SOURCE) return false
            if (!Extensions.hasAudioSource()) {
                if (preferFlac() && !Extensions.starting()) throw FlacLookupBlocked(SourceFailure.INACTIVE)
                if (!preferFlac()) return false
            }
        }
        // A song asked ahead (the next one of the queue) is not asked again: the extension would
        // take a second ask for a refused address and resolve it anew.
        // A downloaded song plays from its file whatever the extensions have: asked first, a miss (after
        // up to 13 s) sent a song marked downloaded to Spotify's stream.
        val request = known.request(picked.spotifyTrackId)
        if (!playableDownload(picked.spotifyTrackId)) {
            // A tap waits [Extensions.PICK_AUDIO_MS] for the extensions, then Spotify plays the song.
            // The outer bound also covers a wait in the extension's queue or for extensions still loading.
            // Both lookups belong to this pick. Never let an answer outlive the deadline and
            // silently replace playback that has already been dispatched to another source.
            picking.incrementAndGet()
            val strict = preferFlac()
            val cached = known[picked.spotifyTrackId]?.takeIf { it.fresh && admits(it.stream) }?.stream
            // Right after a launch the extension may still be starting: its "none" then only means it
            // was not asked. It is asked again once started (reported: a resume after a relaunch went to
            // Spotify, and the song was then held there for the whole session).
            val wasStarting = Extensions.starting()
            val info = Extensions.trackInfo(picked.spotifyTrackId, picked.title, picked.singer, picked.album, picked.durationMs.toLong(), picked.coverUri)
            var reason = SourceFailure.TIMEOUT
            val lookup: suspend () -> AudioStream? = {
                var answer = askForAudio(info, recover = strict, isCurrent = { isLatest() && known.current(request) && mayRetryLookup() })
                if (answer is LosslessLookupRecovery.Result.Unavailable && !strict && wasStarting &&
                    Extensions.awaitStarted(START_WAIT_MS)) answer = askForAudio(info, recover = false)
                when (answer) {
                    is LosslessLookupRecovery.Result.Offered -> answer.value
                    is LosslessLookupRecovery.Result.Unavailable -> { reason = answer.reason; null }
                }
            }
            val bound = if (strict) STRICT_PICK_MS else Extensions.PICK_FLAC_MS
            val first = try {
                (cached ?: withTimeoutOrNull(bound) { lookup() })?.takeIf(::admits)
            } finally { picking.decrementAndGet() } ?: run {
                if (!isLatest() || !known.current(request)) return true
                if (strict || preferFlac()) {
                    if (reason.confirmsFlacUnavailable && !com.music.spotui.data.preferences.StrictLosslessPref.onlyOn) return false
                    throw FlacLookupBlocked(reason)
                }
                app.myspoti.host.android.Logbook.log("audio: no extension answered in time for ${picked.title}; keeping Spotify for this play")
                return false
            }
            if (!isLatest() || !keep(request, first)) return true
        }
        // A newer tap answered meanwhile: nothing to build. The queue of a list of thousands (Liked
        // Songs) is built off the main thread: built on it, it held the screen until an ANR (#.money0).
        if (!withContext(Dispatchers.Main) { isLatest() }) {
            app.myspoti.host.android.Logbook.log("audio: ${picked.title} answered after a newer pick, not played")
            return true
        }
        val (list, at) = withContext(Dispatchers.Default) { AudioRoute.queue(songs, picked) }
        val tracks = withContext(Dispatchers.Default) { list.map(::localTrack) }
        return withContext(Dispatchers.Main) {
            (isLatest() && known.current(request)).also {
                if (it) LocalPlayer.play(tracks, at, shuffle = shuffle, context = context, contextUri = contextUri, startMs = startMs, continues = true)
                else app.myspoti.host.android.Logbook.log("audio: ${picked.title} answered after a newer pick, not played")
            }
        }
    }

    /** The local player's item for [s]: its file when downloaded, else asked to the extensions when it plays. */
    fun localTrack(s: SongsModel): LocalTrack =
        OfflineStore.tracks[s.spotifyTrackId]?.takeIf { playableDownload(s.spotifyTrackId) }?.let(OfflineStore::toLocalTrack) ?: LocalTrack(
            id = OfflineStore.localIdOf(s.spotifyTrackId), uri = uri(s), title = s.title, artist = s.singer,
            album = s.album, durationMs = s.durationMs.toLong(), artUri = Uri.parse(s.coverUri),
            speech = com.music.spotui.data.offline.episodeKeyOf(s) != null || s.url.startsWith("spotify:episode:"),
        )

    /**
     * Any play of the song [trackId] (SongPlayer.playSong): [songs] when the caller has the list
     * or the song, else the song as Spotify describes it ([shown] once known), then [playList].
     * False: Spotify plays.
     */
    suspend fun route(
        trackId: String, songs: List<SongsModel>?, context: String, shuffle: Boolean, contextUri: String,
        isLatest: () -> Boolean = { true }, shown: (SongsModel) -> Unit = {}, startMs: Long = 0L,
    ): Boolean {
        val list = AudioRoute.songsFor(trackId, songs) { lookup(trackId) }
            ?: run {
                app.myspoti.host.android.Logbook.log("audio: no metadata for $trackId; the extensions were not asked")
                if (preferFlac() && com.music.spotui.di.SongPlayer.activeDevice.value == null) throw FlacLookupBlocked(SourceFailure.TEMPORARY)
                return false
            }
        val picked = list.first { it.spotifyTrackId == trackId }
        if (songs?.any { it.spotifyTrackId == trackId } != true) shown(picked)
        return playList(list, picked, context, shuffle, contextUri, isLatest, startMs)
    }

    /**
     * "Play next" / "Add to queue" while the local player plays: the song joins its queue (its
     * download, else the extension's stream). False: neither has it, Spotify's queue takes it.
     */
    suspend fun enqueue(
        trackId: String, next: Boolean, isLatest: () -> Boolean = { true }, onAccepted: ((() -> Unit) -> Unit)? = null,
    ): Boolean {
        val downloaded = OfflineStore.tracks[trackId]?.takeIf { playableDownload(trackId) }?.let(OfflineStore::toLocalTrack)
        val track = downloaded ?: if (Extensions.hasAudioSource()) lookup(trackId)?.let(::localTrack) else null
        track ?: return false
        return withContext(Dispatchers.Main) {
            (isLatest() && LocalPlayer.enqueue(track, next)).also { accepted ->
                if (accepted) onAccepted?.invoke(LocalPlayer.undoEnqueue(track))
            }
        }
    }

    /**
     * [enqueue] for a song the caller already has (a list being queued): no look-up. Its download,
     * else the extension's stream; null when neither has it, Spotify's queue takes it then.
     */
    fun queueTrack(s: SongsModel): LocalTrack? =
        OfflineStore.tracks[s.spotifyTrackId]?.takeIf { playableDownload(s.spotifyTrackId) }?.let(OfflineStore::toLocalTrack)
            ?: if (Extensions.hasAudioSource()) localTrack(s) else null

    /** The song's title, artists, album and length from Spotify, for a play that knows only its uri. */
    private suspend fun lookup(trackId: String): SongsModel? = try {
        kotlinx.coroutines.withTimeout(LOOKUP_MS) {
            val api = app.myspoti.host.android.MyspotiRuntime.api
            api.ready.first { it }
            com.music.spotui.di.Graph.api.songOf(api.catalog.track("spotify:track:$trackId"))
        }
    } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
        null
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private const val LOOKUP_MS = 10_000L
}
