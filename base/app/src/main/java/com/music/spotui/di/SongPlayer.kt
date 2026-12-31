package com.music.spotui.di

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import app.myspoti.api.ItemKind
import app.myspoti.api.MyspotiApi
import app.myspoti.api.PlayerState
import app.myspoti.api.Repeat
import app.myspoti.host.android.MyspotiRuntime
import app.myspoti.host.android.NowPlayingInfo
import app.myspoti.host.android.PlaybackService
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.extensions.SourceFailure
import com.music.spotui.data.preferences.LastSession
import com.music.spotui.data.local.LocalFileMatch.isDeviceFile
import com.music.spotui.data.local.LocalFileMatch.isUnmatchedLocal
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * The UI's player facade over [MyspotiApi.player].
 *
 * Screens call playSong / play / pause / seekTo / getCurrentPosition… as before; every
 * command goes to the Web Player through the API, and the state comes back from its
 * flows. Spotify owns the queue, so next/previous/shuffle/repeat are Spotify's.
 * Local Files play in [LocalPlayer]; the controls route there while it is active.
 */
object SongPlayer {
    private const val SPOTIFY_TRACK_PREFIX = "spotify:track:"
    private const val PENDING_MS = 6000L
    /** The longest a song is shown loading while the extensions are asked (they answer sooner). */
    private const val ROUTE_HOLD_MS = 40_000L
    /** The end-of-track timer pauses this close to the end (before the next item starts). */
    private const val END_OF_TRACK_MARGIN_MS = 600L
    /** How often the state is read again while another device plays. */
    private const val REMOTE_REFRESH_MS = 3_000L
    /** How often the state is read again while this phone plays (the page pushes its changes). */
    private const val LOCAL_REFRESH_MS = 15_000L
    /** Nothing to read (this phone is idle): the refresh loop sleeps this long, or until a state or a Connect device wakes it. */
    private const val IDLE_WAKE_MS = 60_000L
    /** A song this far past its end with no new state from the page: the state is read at once. */
    private const val SONG_END_GRACE_MS = 1_500L
    /** A transport command that has not answered by then is given up (the next one runs). */
    private const val TRANSPORT_TIMEOUT_MS = 15_000L
    /**
     * A transport command still running this long when a newer one comes is stuck (a dead
     * connection, a page that does not answer): it is given up at once rather than holding the
     * newer one for the rest of [TRANSPORT_TIMEOUT_MS]. A skip normally answers well within it.
     */
    private const val TRANSPORT_STUCK_MS = 3_000L
    /**
     * The longest a skip is shown ahead of the page: its burst gap, its turn behind a stuck command
     * and its own timeout. Once it is answered, the page has [SKIP_ANSWERED_MS] (see [skipDone]).
     */
    private const val SKIP_PENDING_MAX_MS = TRANSPORT_TIMEOUT_MS + 5_000L
    /**
     * An answered skip whose song has not come by then: the old song is heard again (the engine
     * brings its sound back 2.5 s after the skip, SpotifyPlayer.FADE_BACK_MAX_MS), so the screen
     * shows it again too. Reported: the next song's cover on screen, the old song playing on.
     */
    private const val SKIP_ANSWERED_MS = 3_000L
    /** How long a play has to show up in the page's state before it is sent again. */
    private const val PLAY_CHECK_MS = 4_000L
    /** A resume of an episode that the page did not take is asked for again after that. */
    private const val EPISODE_RESUME_CHECK_MS = 2_500L
    /** A timed sleep timer lowers the volume over its last seconds. */
    private const val SLEEP_FADE_MS = 15_000L
    /** "Next" taps closer than this are sent as one jump. */
    private const val SKIP_BURST_MS = 350L
    /** Skip commands are at least this far apart; taps in between add up (see [next]). */
    private const val MIN_SKIP_GAP_MS = 2_000L
    /** An ad break shorter than this is never shown (see the adPlaying collector). */
    private const val AD_SHOW_AFTER_MS = 2_000L
    /** After a local file starts, engine states this recent still predate the pause. */
    private const val LOCAL_GRACE_MS = 2500L
    /** An answered command's state reaches the app within this (see [reconcile]). */
    private const val COMMAND_SETTLE_MS = 1_500L
    /** A hold's end is checked this long after it, so the hold is over by then (see [reconcile]). */
    private const val RECONCILE_MARGIN_MS = 100L
    /** The page's state is read again that long at most before the screen is put right. */
    private const val RECONCILE_READ_MS = 3_000L
    /** A seek is sent within this, or given up for this try (see [seekTo]). */
    private const val SEEK_SEND_MS = 5_000L
    /** How long a seek has to show up in the page's state before it is sent again. */
    private const val SEEK_CHECK_MS = 3_000L
    /** The longest a seek holds the clock against the page (both tries and their sends). */
    private const val SEEK_HOLD_MS = 2 * (SEEK_SEND_MS + SEEK_CHECK_MS)
    /** A page position this close to a seek's target (or past it by the time played) is the seek. */
    private const val SEEK_NEAR_MS = 2_000L
    private const val TAG = "MspPlayer"
    private const val LIKED_CONTEXT = "spotify:collection:tracks"
    /** A picked song from this row on is also sent by its place in the list (see [rowIndex]). */
    private const val INDEXED_ROW_FROM = 100
    /** The car's queue shows the current song and at most this many after it (see [publishCarQueue]). */
    private const val CAR_QUEUE_MAX = 50
    /** A burst of queue changes (a skip, a list loading) reaches the car once, this long after its last one. */
    private const val CAR_QUEUE_SETTLE_MS = 300L

    private val api: MyspotiApi get() = MyspotiRuntime.api
    private val scope get() = MyspotiRuntime.scope

    // ── Player state ──
    @Volatile private var playing = false
    private val bufferingState = mutableStateOf(false)
    /** Observable startup state: visual lookups wait for the audio transport. */
    val isBuffering: Boolean get() = bufferingState.value
    /** The transport's play intent, including an accepted request which is still resolving. */
    val playbackRequested: Boolean
        get() = routing ||
            if (LocalPlayer.active.value) LocalPlayer.playWhenReady() || (isBuffering && LocalPlayer.awaitingExtensionRecovery())
            else SystemClock.elapsedRealtime() >= wantPausedUntil && (isBuffering || isPlaying())

    /**
     * An ad break is on (T4). The page publishes no track while one plays — the song before it
     * stays in the state, buffering — so the screens show this instead of that stale song.
     */
    private val adState = mutableStateOf(false)
    val adPlaying: Boolean get() = adState.value
    @Volatile private var durationMs = 0L
    @Volatile private var positionMs = 0L
    @Volatile private var positionAt = 0L
    @Volatile private var lyricsSample: com.music.spotui.data.entity.LyricsPlaybackSample? = null
    /** The page says it plays, but nothing is heard (see [onSoundStalled]): the clock waits. */
    @Volatile private var soundStalled = false
    @Volatile var currentTrackId: String = ""
        private set
    @Volatile var currentContextUri: String = ""
        private set
    @Volatile private var stateSeen = false

    // A track the user just picked: the player reports the previous one for a moment,
    // which must not overwrite the optimistic now-playing state.
    @Volatile private var pendingTrackId: String? = null
    @Volatile private var pendingItemUri: String? = null
    @Volatile private var pendingUntil = 0L

    // After play / pause the player reports the old state for a moment; keep the requested one.
    @Volatile private var wantPlayingUntil = 0L
    @Volatile private var wantPausedUntil = 0L

    private fun intendPlaying() { wantPlayingUntil = SystemClock.elapsedRealtime() + 4000; wantPausedUntil = 0; reconcileAfter(intentEnded, 4000) }
    private fun intendPaused() { wantPausedUntil = SystemClock.elapsedRealtime() + 1500; wantPlayingUntil = 0; reconcileAfter(intentEnded, 1500) }

    /**
     * Puts the screen back on what the page last said once a hold is over (a play or pause
     * wanted, a song shown before it plays). The page pushes changes only, and a state read again
     * that did not change is no news either: a play the page never took left the clock counting
     * over silence, and a skip that never landed left the next song on screen while the old one
     * played on (reported).
     */
    private fun reconcile() {
        // A command still on its way: its own end puts the screen right (see [transport]).
        fun leftAlone() = !acceptsSessionUpdates() || LocalPlayer.active.value || transportsInFlight.get() > 0
        if (leftAlone()) return
        scope.launch {
            // Read again first: the page's last push can be lost on the way (its events buffer
            // drops the oldest when its main thread stalls), and the screen must not go back to
            // "paused" over a song that plays.
            kotlinx.coroutines.withTimeoutOrNull(RECONCILE_READ_MS) { runCatching { MyspotiRuntime.spotify.player.refresh() } }
            if (leftAlone()) return@launch
            val s = api.player.state.value
            if (s != null) { applyState(s); return@launch }
            // The page never reported anything (it did not load): nothing plays, whatever was tapped.
            if (playing) {
                playing = false
                bufferingState.value = false
                boundState?.updatePlayingState(false)
                pushNotification(null, boundState?.likeState?.value ?: false)
            }
        }
    }
    private val intentEnded = Runnable { reconcile() }
    private val pendingEnded = Runnable { reconcile() }
    private val commandSettled = Runnable { reconcile() }
    private fun reconcileAfter(check: Runnable, ms: Long) {
        main.removeCallbacks(check)
        main.postDelayed(check, ms.coerceAtLeast(0L) + RECONCILE_MARGIN_MS)
    }

    /**
     * Not heard yet: the page buffers, its sound stands still, or a play is wanted that the page
     * has not started. The clock waits and the screens show the song loading.
     */
    private fun waiting(s: PlayerState) = s.isBuffering || soundStalled || (playing && s.isPaused)

    /** Myspoti itself asked the engine to play lately (a pick, a play, a skip): not another device's doing. */
    fun engineIntended(): Boolean =
        SystemClock.elapsedRealtime() < wantPlayingUntil || pendingTrackId != null || resumeWhenReady

    private fun resolvePlaying(paused: Boolean): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now < wantPlayingUntil) {
            if (!paused) wantPlayingUntil = 0
            return true
        }
        if (now < wantPausedUntil) {
            if (paused) wantPausedUntil = 0
            return false
        }
        return !paused
    }

    // Context (album/playlist/artist/liked) a track was listed in, so playing it keeps
    // Spotify's own queue and autoplay for that context.
    private val contextRegistry = ConcurrentHashMap<String, String>()

    /** Queue items of the local player (downloads, Local Files). */
    const val LOCAL = "local"

    /** Spotify's real queue. */
    data class QueueItem(val song: SongsModel, val uri: String, val uid: String, val provider: String)
    data class EngineQueue(
        val current: SongsModel? = null,
        val queued: List<QueueItem> = emptyList(),
        val nextUp: List<QueueItem> = emptyList(),
        val currentUid: String = "",
    )
    private val _queue = mutableStateOf(EngineQueue())
    private var apiQueue: app.myspoti.api.Queue? = null

    /** What the now-playing screen needs beyond the track itself. */
    data class NowPlaying(
        val contextUri: String = "",
        val contextName: String = "",
        val provider: String = "",
        val uri: String = "",
        val explicit: Boolean = false,
        val albumUri: String = "",
        val prev: SongsModel? = null,
        val next: SongsModel? = null,
    )
    private val _nowPlaying = mutableStateOf(NowPlaying())
    val nowPlaying: State<NowPlaying> get() = _nowPlaying
    val engineQueue: State<EngineQueue> get() = _queue
    /** The rows the car's queue was last given, after the current song: the row with id n is carQueue[n - 1]. */
    private var carQueue: List<QueueItem> = emptyList()

    /** The model of the song now playing, for the DJ's facts (its album and artist): set by both state paths. */
    @Volatile var djSong: SongsModel? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private var boundState: CurrentSongState? = null

    /** Wires the API's flows into the UI's now-playing state. Call once, on the main thread. */
    fun attachEngine(state: CurrentSongState) {
        boundState = state
        app.myspoti.host.android.PhoneCall.listener = { busy -> main.post { phoneCall(busy) } }
        com.music.spotui.data.api.LyricsApi.extraSources =
            com.music.spotui.data.preferences.isLyricsExtraSources(Graph.app)
        com.music.spotui.data.api.LyricsApi.extraSourcesOff =
            com.music.spotui.data.preferences.isLyricsExtraSourcesOff(Graph.app)
        com.music.spotui.data.api.LyricsApi.wordSync =
            com.music.spotui.data.preferences.isLyricsWordSync(Graph.app)
        restoreLastTrack(state)
        restoreRepeat(state)
        scope.launch { api.player.state.collect { s -> if (acceptsSessionUpdates()) applyState(s) } }
        // Never wake the notification for a speculative next track or transient early merge.
        scope.launch {
            com.music.spotui.data.api.LyricsApi.changed.collect { key ->
                if (!com.music.spotui.data.preferences.LiveLyricsPref.on || adState.value) return@collect
                val track = currentLyricsTrack() ?: return@collect
                if (key.isNotEmpty() && key != track.key) return@collect
                clearNotificationCues()
                pushNotification(null, boundState?.likeState?.value ?: false)
            }
        }
        ConnectMirror.attach()
        // Another device plays (the phone as a remote): the state is read again every few seconds
        // so the notification, the mini player and the slider keep up. Reported: the notification
        // stopped refreshing in the background — this loop waited for _activeDevice, which only a
        // pull-back sets, so an app started in the background never ran it.
        // This phone plays: the page pushes every change itself (it is never throttled, see
        // AwakeWebView), so reading the whole state and queue every 3 s only kept both processes
        // awake, screen off. It is read every LOCAL_REFRESH_MS as a safety net, and at once when
        // the song should have ended without the page saying what came next.
        // With nothing playing and no Connect device, the loop below only found it had nothing to do,
        // every 3 s, waking the main thread: it sleeps then, and a pushed state or a Connect device
        // wakes it (the long timeout is only a net against a missed wake).
        scope.launch { androidx.compose.runtime.snapshotFlow { _activeDevice.value }.collect { refreshWake.trySend(Unit) } }
        scope.launch {
            var lastRead = 0L
            while (true) {
                if (_activeDevice.value == null && !PlaybackService.isRunning && !playing && !isBuffering) {
                    kotlinx.coroutines.withTimeoutOrNull(IDLE_WAKE_MS) { refreshWake.receive() }
                    continue
                }
                kotlinx.coroutines.delay(REMOTE_REFRESH_MS)
                val remote = _activeDevice.value != null
                if (!remote && !PlaybackService.isRunning) continue
                val now = SystemClock.elapsedRealtime()
                val overdue = playing && !isBuffering && durationMs > 0 &&
                    positionMs + (now - positionAt) > durationMs + SONG_END_GRACE_MS
                if (!remote && !overdue && now - lastRead < LOCAL_REFRESH_MS) continue
                lastRead = now
                runCatching { MyspotiRuntime.spotify.player.refresh() }
            }
        }
        scope.launch { api.player.queue.collect { q -> if (acceptsSessionUpdates()) applyQueue(q) } }
        // Android Auto's queue follows the one on screen (Spotify's or the local player's), sent
        // only when it changes: the position reports never reach it.
        scope.launch {
            androidx.compose.runtime.snapshotFlow { _queue.value to _nowPlaying.value.contextName }.collectLatest { (q, name) ->
                kotlinx.coroutines.delay(CAR_QUEUE_SETTLE_MS)
                publishCarQueue(q, name)
            }
        }
        scope.launch { MyspotiRuntime.spotify.player.stalled.collect { on -> onSoundStalled(on) } }
        // Ads on a Connect device the music was sent to are muted there (#153).
        com.music.spotui.connect.RemoteAdMute.start()
        // Smart shuffle plays a mixed order as the list and leaves Spotify's own shuffle off, so
        // turning it off sends no shuffle command at all (the button finds shuffle already off):
        // the list's own order comes back here.
        scope.launch {
            var was = com.music.spotui.ui.screens.SmartShuffle.on.value
            androidx.compose.runtime.snapshotFlow { com.music.spotui.ui.screens.SmartShuffle.on.value }.collect { now ->
                val ended = was.takeIf { now == null }
                was = now
                if (ended != null) endSmartShuffle(ended)
            }
        }
        scope.launch { api.library.changes.collect { refreshCurrentLiked() } }
        // T4: the player keeps the ad out of [api.player.state] on purpose (the last song stays
        // there, buffering); its own flag is collected here so the UI can say an ad is on. Only an
        // ad that is still on after AD_SHOW_AFTER_MS is shown: a blocked ad is gone within a second
        // (its audio is refused, the page moves on), and showing it only made the screens blink.
        scope.launch {
            // The local player plays (an extension's or a downloaded song): the ad is on the unheard page
            // that mirrors it, not what is heard. Shown, the song on screen became the ad and left the
            // notification until a restart (reported), also when that song began after the ad was shown.
            kotlinx.coroutines.flow.combine(
                MyspotiRuntime.spotify.player.adPlaying,
                androidx.compose.runtime.snapshotFlow { LocalPlayer.active.value },
            ) { ad, local -> ad && !local }.distinctUntilChanged().collectLatest { on ->
                if (on) {
                    kotlinx.coroutines.delay(AD_SHOW_AFTER_MS)
                    // Spotify limiting playback holds every repair, the ad's too: the limit is what
                    // the user is told (its toast), not an ad for as long as it lasts (50 s seen).
                    // The same when it refuses the account its licences (#134): the ad it is stuck on
                    // stays out of the screens, the toast said why nothing plays.
                    while (MyspotiRuntime.host.licenseLimited() || MyspotiRuntime.spotify.player.licencesHeld) kotlinx.coroutines.delay(1_000)
                }
                onAdPlaying(on)
            }
        }
        scope.launch {
            MyspotiRuntime.spotify.player.refused.collect {
                // No Widevine in this WebView: the refusal is the WebView's, not the account's.
                val message = if (MyspotiRuntime.spotify.player.drmMissing.value) app.myspoti.engine.R.string.drm_missing else app.myspoti.engine.R.string.play_refused
                com.music.spotui.ui.feedback.Feedback.show(Graph.app, message, long = true)
            }
        }
        scope.launch {
            MyspotiRuntime.spotify.player.refusedAll.collect {
                com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.play_refused_all, long = true)
            }
        }
        scope.launch {
            MyspotiRuntime.spotify.player.skipChained.collect {
                com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.songs_skipped_by_spotify, long = true)
            }
        }
        scope.launch {
            MyspotiRuntime.spotify.player.licencesRefused.collect {
                // A Widevine older than Spotify still accepts is the phone, not the account: waiting
                // or another account changes nothing, an extension's source does.
                val drm = app.myspoti.host.android.Widevine.version
                val text = if (app.myspoti.host.android.Widevine.tooOld(drm))
                    Graph.app.getString(app.myspoti.engine.R.string.licences_refused_old_widevine, drm?.substringBefore('@'))
                else Graph.app.getString(app.myspoti.engine.R.string.licences_refused_by_spotify)
                com.music.spotui.ui.feedback.Feedback.show(Graph.app, text, long = true)
            }
        }
        // Said once the page has asked its WebView: a device that cannot decrypt Spotify's streams
        // plays nothing (no sound, 0:00), and nothing else in the app says why.
        scope.launch {
            MyspotiRuntime.spotify.player.drmMissing.first { it }
            com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.drm_missing, long = true)
        }
        scope.launch {
            MyspotiRuntime.host.licenseLimitedUntil.collect { until ->
                if (until > SystemClock.elapsedRealtime()) main.post {
                    playing = false
                    boundState?.updatePlayingState(false)
                    com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.spotify_limited, long = true)
                }
            }
        }
        PlaybackService.controls = Controls
    }

    /** System controls (notification, headset, car) land here. */
    private object Controls : app.myspoti.host.android.PlaybackControls {
        // The session says the new state at once, not when the page answers: a Bluetooth headset or
        // stereo reads it (AVRCP play status) to choose between play and pause, and kept sending
        // "pause" to a paused player while the session still said playing (#108).
        override fun play() { SongPlayer.play(by = "media session"); pushNotification(null, boundState?.likeState?.value ?: false) }
        override fun pause() { SongPlayer.pause(by = "media session"); pushNotification(null, boundState?.likeState?.value ?: false) }
        override fun next() = SongPlayer.next(by = "media session")
        override fun previous() = SongPlayer.previous(by = "media session")
        override fun seekTo(ms: Long) = SongPlayer.seekTo(ms)
        override fun setLiked(liked: Boolean) = SongPlayer.setLiked(liked, fromUser = false)
        override fun playFromMediaId(mediaId: String) = AutoBrowser.play(mediaId)
        override fun playFromSearch(query: String) { scope.launch { AutoBrowser.playFromSearch(query) } }
        override fun setRemoteVolume(volume: Int) = SongPlayer.setRemoteVolume(volume)
        override fun setShuffle(on: Boolean) = SongPlayer.setShuffle(on)
        override val isEpisode: Boolean get() = SongPlayer.isEpisode
        override fun onStopped() = SongPlayer.flushListen()
        override fun skipBy(deltaMs: Long) {
            // Past the end of the episode a +15 s is the normal end: on to the next item.
            val duration = getDuration()
            if (deltaMs > 0 && duration > 0 && getCurrentPosition() + deltaMs >= duration) SongPlayer.next(by = "media session")
            else SongPlayer.skipBy(deltaMs, by = "media session")
        }
        // Row 0 is the song playing: a tap on it changes nothing.
        override fun skipToQueueItem(id: Long) { carQueue.getOrNull(id.toInt() - 1)?.let(SongPlayer::skipTo) }
    }

    // ── Last track: shown at launch (mini player) before the Web Player reports ──

    private fun lastTrackPrefs() = Graph.app.getSharedPreferences("myspoti_last_track", Context.MODE_PRIVATE)
    private var savedLast = ""
    private const val LOCAL_QUEUE_SNAPSHOT = "localQueueV2"
    private var lastLocalQueue: LastSession.QueueSnapshot? = null
    private val queueSaves = LastSession.SaveGeneration()
    private var queueSaveJob: kotlinx.coroutines.Job? = null

    private fun invalidateQueueSave() {
        queueSaves.next()
        queueSaveJob?.cancel()
        queueSaveJob = null
    }
    private var restoredQueue: LastSession.QueueSnapshot? = null
    private var fallbackLocalQueue: LastSession.QueueSnapshot? = null
    private val queueIds = java.util.IdentityHashMap<LocalTrack, String>()
    private var queueIdNext = 0L
    // Uniqueness across launches for persisted occurrences, without a SecureRandom call per row.
    private val queueProcessId by lazy { java.util.UUID.randomUUID().toString() }
    private fun queueOccurrence(t: LocalTrack) = queueIds.getOrPut(t) { "local-${++queueIdNext}-$queueProcessId" }
    // Who played the saved session and when it was saved: Spotify's state at launch is older than a
    // local-player (extension / download) session saved after it, and must not replace it.
    private var savedSource = com.music.spotui.data.preferences.LastSession.SOURCE_SPOTIFY
    private var savedAtMs = 0L
    /** A local-player session was put back paused at launch: play restarts it there, not through Spotify. */
    private var restoredLocal = false
    @Volatile private var resumeWhenReady = false

    private fun restoreLastTrack(state: CurrentSongState) {
        if (state.title.value.isNotBlank() || !acceptsSessionUpdates()) return
        val p = lastTrackPrefs()
        val uri = p.getString("uri", "").orEmpty()
        val title = p.getString("title", "").orEmpty()
        if (uri.isBlank() || title.isBlank()) return
        val id = trackIdOf(uri)
        currentTrackId = id
        savedSource = p.getString("source", null) ?: com.music.spotui.data.preferences.LastSession.SOURCE_SPOTIFY
        savedAtMs = p.getLong("savedAt", 0L)
        restoredLocal = savedSource == com.music.spotui.data.preferences.LastSession.SOURCE_LOCAL
        durationMs = p.getLong("duration", 0L)
        positionMs = p.getLong("position", 0L)
        positionAt = SystemClock.elapsedRealtime()
        playing = false
        // The list it was played in, with its name and queue: a resume through the extensions plays
        // the song in it (alone, the list was lost at every launch).
        val contextUri = p.getString("contextUri", "").orEmpty()
        val contextName = p.getString("contextName", "").orEmpty()
        registerContextName(contextUri, contextName)
        currentContextUri = contextUri
        _nowPlaying.value = NowPlaying(uri = uri, contextUri = contextUri, contextName = contextName)
        state.updateSongState(
            coverUri = p.getString("cover", "").orEmpty(),
            title = title,
            singer = p.getString("singer", "").orEmpty(),
            playingState = false,
            songId = songIdFor(id, uri),
            songIndex = 0,
            album = p.getString("album", "").orEmpty(),
        )
        state.likeState.value = p.getBoolean("liked", false)
        // The media session has the last song, paused, before anything plays: a car or a Bluetooth
        // stereo that binds first (after the app was killed too) shows it and can resume it (#142).
        PlaybackService.update(Graph.app, NowPlayingInfo(
            id = uri, title = title, artist = p.getString("singer", "").orEmpty(), album = p.getString("album", "").orEmpty(),
            coverUrl = p.getString("cover", "").orEmpty().ifBlank { null }, durationMs = durationMs, positionMs = positionMs,
            playing = false, liked = state.likeState.value, shuffle = state.shuffle.value == true,
            episode = uri.startsWith("spotify:episode:"),
        ))
        // Spotify's own queue too: the page's replaces it once it reports.
        restoredQueue = if (restoredLocal) LastSession.decodeSnapshot(
            p.getString(LOCAL_QUEUE_SNAPSHOT, null) ?: p.getString("queue", null), savedSource,
        ) else null
        val snapshot = restoredQueue ?: LastSession.decodeSnapshot(p.getString("queue", null), savedSource)
        if (snapshot != null) {
            fun row(entry: LastSession.QueueEntry): QueueItem {
                val id = entry.song.spotifyTrackId
                return QueueItem(entry.song, if (id.isNotBlank()) SPOTIFY_TRACK_PREFIX + id else entry.song.url,
                    entry.occurrenceId, "")
            }
            _queue.value = EngineQueue(current = snapshot.current.song,
                queued = snapshot.upcoming.filter { it.manual }.map(::row),
                nextUp = snapshot.upcoming.filterNot { it.manual }.map(::row), currentUid = snapshot.current.occurrenceId)
        }
    }

    /** Saved on track change and on play/pause (not on every state). */
    private fun saveLastTrack(
        song: SongsModel, uri: String, liked: Boolean, contextUri: String, contextName: String,
        source: String = com.music.spotui.data.preferences.LastSession.SOURCE_SPOTIFY, queue: List<SongsModel>? = null,
    ) {
        val key = "$uri|$playing|$liked|$source|$contextUri"
        if (uri.isBlank() || key == savedLast) return
        savedLast = key
        savedSource = source; savedAtMs = System.currentTimeMillis(); restoredLocal = false
        val p = lastTrackPrefs()
        // No queue known yet for this song: the one saved with it stays (a pause, a like), another song's goes.
        val sameTrack = p.getString("uri", "") == uri && p.getString("source", "") == source
        val kept = if (queue.isNullOrEmpty() && sameTrack) p.getString("queue", "").orEmpty() else null
        if (!sameTrack) { lastLocalQueue = null; invalidateQueueSave() }
        p.edit()
            .apply { if (!sameTrack) remove(LOCAL_QUEUE_SNAPSHOT) }
            .putString("source", source).putLong("savedAt", savedAtMs)
            .putString("queue", kept ?: queue?.let(com.music.spotui.data.preferences.LastSession::encodeQueue).orEmpty())
            .putString("contextUri", contextUri).putString("contextName", contextName)
            .putString("uri", uri).putString("title", song.title).putString("singer", song.singer)
            .putString("album", song.album).putString("cover", song.coverUri)
            .putLong("duration", durationMs).putLong("position", getCurrentPosition())
            .putBoolean("liked", liked)
            .apply()
    }

    /**
     * The saved session's position kept current while a song plays (every [POSITION_SAVE_MS]): saved on
     * track changes and play/pause only, an app closed mid-song resumed it from its start (reported
     * with an extension's song after a relaunch).
     */
    private val savePosition = object : Runnable {
        override fun run() {
            main.postDelayed(this, POSITION_SAVE_MS)
            if (!(playing || LocalPlayer.isPlaying())) return
            val p = lastTrackPrefs()
            val uri = p.getString("uri", "").orEmpty()
            val now = if (LocalPlayer.active.value) LocalPlayer.current()?.let(::localSessionUri) else _nowPlaying.value.uri
            if (uri.isBlank() || uri != now) return
            p.edit().putLong("position", getCurrentPosition()).apply()
        }
    }
    init { main.postDelayed(savePosition, POSITION_SAVE_MS) }

    private fun acceptsSessionUpdates() = Graph.app.getSharedPreferences("myspoti_prefs", Context.MODE_PRIVATE)
        .getBoolean("LoggedIn", false)

    /** Call on the main thread before navigating to logout. */
    fun clearSession() {
        // The account leaving: the song it was on is recorded before its history goes aside.
        flushListen()
        com.music.spotui.queue.PlaybackFollow.clear()
        // A live run left on would go on choosing songs for the next account, or over the sign-in page.
        com.music.spotui.run.LiveRun.stop()
        main.removeCallbacksAndMessages(null)
        // A play, pause or skip still waiting (a slow page, a page still loading) belongs to the
        // session that ends: it is dropped, not sent once the next account's page is ready.
        sessionGen.incrementAndGet()
        com.music.spotui.extensions.ExtensionAudio.forgetAll()
        resetSpotifyRecovery()
        fallbackWatch?.cancel()
        fallbackRest = null
        fallbackFailures = 0
        spotifyPlayed.clear()
        clearNotificationCues()
        com.music.spotui.data.api.LyricsApi.cancelPrefetch()
        preparingDownloads = null
        cancelPendingSourceRoute()
        invalidateQueueSave()
        transportGen.incrementAndGet()
        runningTransport?.cancel()
        pendingTrackId = null
        pendingItemUri = null
        pendingUntil = 0L
        intentUri = ""; intentUntil = 0L
        wantPlayingUntil = 0L; wantPausedUntil = 0L
        // Its own end puts nothing back on screen: the seq it ends with is no longer the last.
        seekSeq++; seekJob?.cancel(); seekUntil = 0L; seekUri = ""
        stateSeen = false
        playing = false; bufferingState.value = false; adState.value = false; durationMs = 0L; positionMs = 0L
        currentTrackId = ""; currentContextUri = ""
        contextRegistry.clear(); contextRows.clear(); contextNames.clear(); library.clear()
        synchronized(wantedSaved) { wantedSaved.clear() }
        _queue.value = EngineQueue(); apiQueue = null; _nowPlaying.value = NowPlaying()
        lastTrackPrefs().edit().clear().apply(); savedLast = ""; resumeWhenReady = false
        lastLocalQueue = null; restoredQueue = null; fallbackLocalQueue = null; queueIds.clear()
        savedSource = com.music.spotui.data.preferences.LastSession.SOURCE_SPOTIFY; savedAtMs = 0L; restoredLocal = false
        _activeDevice.value = null; _sleepEndsAt.value = null; sleepFade?.cancel(); main.removeCallbacks(sleepFadeRunnable); sleepTrackId = null; spotifyFallbackId = null
        // The Connect device picked was the account's that leaves: the next one starts on this phone.
        chosenRemote = null
        boundState?.let { state ->
            state.updateQueue(emptyList())
            state.updateSongState("", "", "", false, 0, 0, "")
            state.likeState.value = false
        }
    }

    private fun trackIdOf(uri: String) = uri.removePrefix(SPOTIFY_TRACK_PREFIX).takeIf { uri.startsWith(SPOTIFY_TRACK_PREFIX) }.orEmpty()

    private fun songIdFor(trackId: String, fallback: String) =
        (if (trackId.isNotBlank()) "track:$trackId" else "uri:$fallback").hashCode() and 0x7fffffff

    internal fun songOf(n: app.myspoti.api.NowPlaying): SongsModel {
        val id = trackIdOf(n.uri)
        val artists = n.artists.joinToString(", ") { it.name }
        return SongsModel(
            id = songIdFor(id, n.uri),
            title = n.name,
            album = n.album?.name.orEmpty(),
            singer = artists,
            coverUri = n.imageUrl.orEmpty(),
            url = if (n.kind == ItemKind.EPISODE) "episode:" + n.uri.substringAfterLast(':') else buildSpotifyPlayQuery(id, n.name, artists),
            spotifyTrackId = id,
            explicit = n.explicit,
            durationMs = n.durationMs.toInt(),
            albumId = n.album?.uri?.substringAfterLast(':').orEmpty(),
        )
    }

    /**
     * The page says it plays but its sound stands still (a slow network), or plays again. The page's
     * own clock goes on over the silence (reported: "the time was counting, the song not playing"):
     * the screen's clock stops where it is and goes on from there once the sound does.
     */
    private fun onSoundStalled(on: Boolean) {
        if (on == soundStalled) return
        // Read before the flag changes: the running clock as it stands, or the held one.
        positionMs = getCurrentPosition()
        positionAt = SystemClock.elapsedRealtime()
        soundStalled = on
        // A song shown before the page plays it is waiting already (see [markPending]).
        if (LocalPlayer.active.value || pendingTrackId != null) return
        val s = api.player.state.value ?: return
        bufferingState.value = waiting(s)
        pushNotification(null, boundState?.likeState?.value ?: false)
        com.music.spotui.video.MusicVideoController.onAudioBuffering(isBuffering, currentTrackId)
    }

    /** An ad break starts or ends: the notification, the widget and the screens follow (T4). */
    private fun onAdPlaying(on: Boolean) {
        if (adState.value == on) return
        adState.value = on
        pushNotification(null, boundState?.likeState?.value ?: false)
    }

    /** Wakes the refresh loop of [attachEngine] when it sleeps: a state was pushed, or a Connect device took over. */
    private val refreshWake = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    /** Notification, lock screen, Bluetooth and Android Auto. */
    private fun pushNotification(song: SongsModel?, liked: Boolean) {
        refreshWake.trySend(Unit)
        val st = boundState
        // T4: during an ad break the page reports no track (the song before it would sit there,
        // buffering), so the notification and the widget say an ad is on instead of that song.
        val ad = adState.value
        val waitingBackup = com.music.spotui.ui.feedback.PlaybackRecovery.automaticPending
        val title = if (ad) Graph.app.getString(app.myspoti.engine.R.string.ad_playing) else song?.title ?: st?.title?.value.orEmpty()
        val artist = if (ad) "" else song?.singer ?: st?.singer?.value.orEmpty()
        val cover = if (ad) null else song?.coverUri ?: st?.coverUri?.value
        PlaybackService.update(Graph.app, NowPlayingInfo(
            id = if (ad) "spotify:ad" else _nowPlaying.value.uri,
            title = title,
            artist = artist,
            album = if (ad) "" else song?.album ?: st?.album?.value.orEmpty(),
            coverUrl = cover,
            durationMs = if (ad) 0L else getDuration(),
            positionMs = if (ad) 0L else getCurrentPosition(),
            // The session offers Pause while a delayed start is pending. Buffering holds the
            // existing foreground/CPU protection when the screen is locked; no state claims audio yet.
            playing = (isPlaying() || waitingBackup) && !ad,
            buffering = (isBuffering || waitingBackup) && !ad,
            liked = !ad && liked,
            // The car and the lock screen flip what they read here: the local queue's own on an
            // extension's song, or their shuffle button could only ever turn it on (reported).
            shuffle = isShuffleOn(),
            episode = !ad && isEpisode,
            live = !ad && LocalPlayer.active.value && LocalPlayer.current()?.isRadio == true,
            lyricLines = if (ad) emptyList() else lyricLines(song),
            liveLyrics = !ad && com.music.spotui.data.preferences.LiveLyricsPref.on,
            mayUseNetwork = ad || routing || waitingBackup || LocalPlayer.current().let {
                !LocalPlayer.active.value || (it?.uri?.scheme != "file" && it?.uri?.scheme != "content")
            },
        ))
        com.music.spotui.widget.NowPlayingWidget.show(Graph.app,
            title = title,
            artist = artist,
            coverUrl = cover,
            playing = isPlaying() && !ad)
        com.music.spotui.widget.VinylWidget.show(Graph.app,
            title = title,
            artist = artist,
            coverUrl = cover,
            playing = isPlaying() && !ad)
        // The 4x2: the same song, and the two after it from the queue (see publishCarQueue for them).
        com.music.spotui.widget.QueueWidget.show(Graph.app,
            title = title,
            artist = artist,
            coverUrl = cover,
            playing = isPlaying() && !ad,
            upNext = upNextPeek())
        // The system's own surfaces: the Quick Settings tile and the launcher's long-press shortcuts.
        com.music.spotui.tile.MusicTile.refresh(Graph.app, isPlaying() && !ad, title.isNotBlank() && !ad, title)
        com.music.spotui.shortcuts.HomeShortcuts.refresh(Graph.app)
    }

    /**
     * The song's timed lines for the live update, when they are already here (the lyrics are
     * fetched ahead with the song). Empty while they load, while the setting is off, or when the
     * source has no timings: the notification then shows the artist, never a guessed line.
     */
    private class NotificationCues(val key: String) {
        var lines = emptyList<NowPlayingInfo.LyricCue>()
        var job: kotlinx.coroutines.Job? = null
    }

    private var notificationCues: NotificationCues? = null

    private fun clearNotificationCues() {
        notificationCues?.job?.cancel()
        notificationCues = null
    }

    private fun lyricLines(song: SongsModel?): List<NowPlayingInfo.LyricCue> {
        if (!com.music.spotui.data.preferences.LiveLyricsPref.on) {
            clearNotificationCues()
            return emptyList()
        }
        val track = song?.takeIf { it.spotifyTrackId.isNotBlank() }?.let(::lyricsTrack)
            ?: currentLyricsTrack() ?: return emptyList()
        val key = track.key
        notificationCues?.let { if (it.key == key) return it.lines }
        clearNotificationCues()
        val state = NotificationCues(key)
        notificationCues = state
        // Includes negative results: a progress event must never reopen a per-track JSON file.
        // The lyrics cache's final update above explicitly invalidates this projection.
        state.job = scope.launch {
            val lines = withContext(Dispatchers.IO) {
                val lyrics = com.music.spotui.data.api.LyricsApi.known(track) ?: return@withContext emptyList()
                com.music.spotui.data.entity.LyricsTiming.timedLines(lyrics)
                    .map { NowPlayingInfo.LyricCue(it.startMs, it.text) }
            }
            if (notificationCues !== state || lines.isEmpty()) return@launch
            state.lines = lines
            if (!adState.value && currentLyricsTrack()?.key == key &&
                com.music.spotui.data.preferences.LiveLyricsPref.on) {
                pushNotification(null, boundState?.likeState?.value ?: false)
            }
        }
        return state.lines
    }

    /** The hidden songs ("Not interested") skipped in a row; one met twice means the list holds nothing else. */
    private val hiddenSkipped = mutableSetOf<String>()
    /** The hidden song the user asked for by hand: it plays, it is not skipped. */
    private var playedByHand = ""
    /** What the listener put on last themselves, on Spotify ("" once the player went on from it). */
    internal val pickedByHandUri: String get() = playedByHand

    /**
     * A hidden song the player moved on to by itself (the list, the radio, the queue, a skip) is
     * skipped. Songs picked by hand play; a run of skips ends at the first song met twice, or at
     * [HIDDEN_SKIPS_MAX], and that song then plays.
     */
    private fun skipHidden(id: String, uri: String) {
        val byHand = uri == playedByHand
        if (!byHand) playedByHand = ""
        if (byHand || !com.music.spotui.data.preferences.HiddenSongs.isHidden(id)) { hiddenSkipped.clear(); return }
        if (!hiddenSkipped.add(id) || hiddenSkipped.size > HIDDEN_SKIPS_MAX) {
            app.myspoti.host.android.Logbook.log("hidden: only hidden songs left, $id plays")
            hiddenSkipped.clear(); playedByHand = uri
            return
        }
        app.myspoti.host.android.Logbook.log("hidden: $id skipped (not interested)")
        main.post { if (_nowPlaying.value.uri == uri && !LocalPlayer.active.value) next(by = "hidden song") }
    }

    private const val HIDDEN_SKIPS_MAX = 30

    /**
     * "Not interested": the song is kept in a list on this phone (nothing goes to Spotify), taken
     * out of the queue, and skipped if it plays now. From then on lists skip it ([skipHidden]).
     */
    fun hideSong(song: SongsModel) {
        val id = song.spotifyTrackId
        if (id.isBlank()) return
        com.music.spotui.data.preferences.HiddenSongs.hide(Graph.app, song)
        Haptics.confirm()
        _queue.value.let { it.queued + it.nextUp }.filter { it.provider != LOCAL && it.uri == SPOTIFY_TRACK_PREFIX + id }.forEach(::removeFromQueue)
        LocalPlayer.upcoming().filter { LocalPlayer.spotifyIdOf(it.second) == id }.map { it.first }.sortedDescending().forEach(LocalPlayer::remove)
        val playingNow = if (LocalPlayer.active.value) LocalPlayer.current()?.let(LocalPlayer::spotifyIdOf) == id else trackIdOf(_nowPlaying.value.uri) == id
        if (playingNow) next(by = "not interested")
    }

    /** The autoplay item already paused on, so it is paused once, not on every state. */
    private var autoplayHandledUri = ""

    /** Spotify may end the single fallback item with no following item in its own queue. */
    private fun checkFallbackQueueEnd(sample: PlayerState) {
        if (!sample.isPaused || !playing || isBuffering) return
        val saved = fallbackRest ?: return
        val target = saved.second.firstOrNull() ?: return
        if (saved.first.isBlank()) return
        val uri = SPOTIFY_TRACK_PREFIX + saved.first
        val active = fallbackPlaybackSample?.takeIf { it.first === saved }?.second ?: return
        if (_nowPlaying.value.uri != uri ||
            !FallbackQueueEnd.completed(sample, uri, durationMs, getCurrentPosition(), active)) return
        fun allowed() = spotifyFallbackId == saved.first && fallbackRest === saved &&
            (canContinueOnSpotify() || (target.spotifyTrackId.isBlank() && losslessFallback.granted &&
                _activeDevice.value == null && !com.music.spotui.cast.CastPlayback.active)) &&
            !LocalPlayer.active.value && !routing && !soundStalled &&
            !adState.value && !MyspotiRuntime.spotify.player.adPlaying.value &&
            pendingTrackId == null && !resumeWhenReady && !seekHeld(uri) &&
            sleepTrackId == null && sleepFade?.isActive != true &&
            _repeatMode.value != LocalRepeat.ONE && _repeatMode.value != LocalRepeat.ONCE &&
            SystemClock.elapsedRealtime() >= wantPausedUntil && SystemClock.elapsedRealtime() >= wantPlayingUntil
        if (!allowed()) return
        val action = userActionEpoch.get()
        val session = sessionGen.get()
        val request = routeAsk.get()
        val transport = transportGen.get()
        val source = sourcePickEpoch.get()
        val seek = seekSeq
        main.post {
            // The page may have advanced, or a transport action may have won, in this same turn.
            if (userActionEpoch.get() != action || sessionGen.get() != session || routeAsk.get() != request ||
                transportGen.get() != transport || sourcePickEpoch.get() != source || seekSeq != seek ||
                api.player.state.value !== sample || playing || isBuffering || !allowed()) return@post
            advanceFallbackQueue(target, saved)
        }
    }

    // The engine occurrence that really played for this retained tail. A duplicate
    // recording or a stale item in a terminal sample must not advance a newer tail.
    private var fallbackPlaybackSample: Pair<Triple<String, List<SongsModel>, String>, app.myspoti.api.NowPlaying>? = null

    private fun applyState(s: PlayerState?) {
        if (s == null) return
        stateSeen = true
        if (LocalPlayer.active.value && engineWhileLocal(s)) return
        // Spotify's server still shows the song played before the local-player session saved at exit.
        if (com.music.spotui.data.preferences.LastSession.engineStateIsStale(savedSource, savedAtMs, s.timestampMs, s.isPaused)) return
        if (resumeWhenReady) {
            resumeWhenReady = false
            // The Web Player restored the last session paused: play what was tapped.
            if (s.isPaused && !(strictLossless() && s.item?.uri.orEmpty().startsWith(SPOTIFY_TRACK_PREFIX))) {
                transport { api.player.resume() }
            }
        }
        val item = s.item
        val uri = item?.uri.orEmpty()
        if (uri.isNotEmpty()) lastPageUri = uri
        // The song the extensions are asked for shows meanwhile, not what the engine paused on.
        if (routing && !LocalPlayer.active.value) return
        // A paused echo from the hidden player is not a newer queue intent. Keep the
        // selected recording and decision visible until an explicit action or real takeover.
        if (com.music.spotui.ui.feedback.PlaybackRecovery.current?.isCurrent() == true && s.isPaused) return
        if (!s.isPaused) com.music.spotui.ui.feedback.PlaybackRecovery.clear()
        val id = trackIdOf(uri)
        val pending = pendingTrackId
        if (pending != null) {
            // Rapid A -> B -> C picks can report B while C is pending: keep C until it shows up.
            if (id == pending || pendingItemUri == uri || SystemClock.elapsedRealtime() > pendingUntil) {
                pendingTrackId = null
                pendingItemUri = null
            } else return
        }
        if (pending == null) checkFallbackQueueEnd(s)
        if (!s.isPaused && !s.isBuffering && item != null && id.isNotBlank() && spotifyFallbackId == id) {
            fallbackRest?.takeIf { it.first == id }?.let { fallbackPlaybackSample = it to item }
        }
        val wasPlaying = playing
        val wasBuffering = isBuffering
        val predicted = getCurrentPosition()
        playing = resolvePlaying(s.isPaused)
        if (playing) com.music.spotui.audio.dj.DjHost.start() else com.music.spotui.audio.dj.DjSpeaker.cancel()
        bufferingState.value = waiting(s)
        SpeakerKeepAlive.set(playing && _activeDevice.value == null)
        val lengthBefore = durationMs
        durationMs = item?.durationMs ?: 0L
        val sampledAt = SystemClock.elapsedRealtime()
        val reported = s.positionAt(System.currentTimeMillis())
        // A seek on its way: the page's old position does not take the clock back (see [seekTo]).
        if (seekHeld(uri) && seekLanded(s)) seekUntil = 0L
        val seeking = seekHeld(uri)
        // Keep the running clock when the player only nudges it (< 1 s).
        if (!seeking && !(wasPlaying && playing && !wasBuffering && !isBuffering && kotlin.math.abs(reported - predicted) < 1000)) {
            positionMs = reported
            positionAt = sampledAt
        }
        // A stable scrubber can ignore sub-second corrections; lyrics cannot. Do not
        // apply samples taken during a seek, buffering, a paused intent, or another route.
        lyricsSample = if (!seeking && playing && !isBuffering && !s.isPaused && !s.isBuffering &&
            !adState.value && !soundStalled && item != null
        ) com.music.spotui.data.entity.LyricsPlaybackSample(
            uri, reported, sampledAt, s.speed.takeIf { it.isFinite() && it > 0.0 } ?: 1.0, item.durationMs,
        ) else null
        val leftId = trackIdOf(_nowPlaying.value.uri)
        val trackChanged = uri != _nowPlaying.value.uri
        // Repeat once on a Spotify song: the page's repeat-track loops for good. The page seen
        // starting the song again is its one replay: repeat goes off there, and that replay ends
        // into the next song. Another song under repeat-track (a skip, a pick) cancels it.
        if (item != null && s.repeat == Repeat.TRACK && _repeatMode.value == LocalRepeat.ONCE) {
            if (LocalRepeat.pageRestarted(!trackChanged, predicted, lengthBefore, reported)) {
                app.myspoti.host.android.Logbook.log("repeat once: ${item.name} replayed, back to off")
                setRepeatMode(LocalRepeat.OFF)
            } else if (trackChanged && _nowPlaying.value.uri.isNotBlank() && !seeking) {
                app.myspoti.host.android.Logbook.log("repeat once: cancelled (${item.name} plays now), back to off")
                setRepeatMode(LocalRepeat.OFF)
            }
        }
        // Autoplay off: stop once, when the player moves on to a track it picked itself.
        // Tracks only: this is the music setting (similar songs). An episode the page rolls on
        // to after the previous one belongs to the show, not to that recommendation autoplay —
        // pausing it there is how a podcast "stopped by itself" (B11).
        if (item != null && item.provider == "autoplay" && uri.startsWith(SPOTIFY_TRACK_PREFIX) &&
            uri != autoplayHandledUri && !com.music.spotui.data.preferences.AutoplayPref.on) {
            autoplayHandledUri = uri
            if (!s.isPaused) pauseSilently()
        }
        if (item != null && trackChanged && playing && !adState.value && uri.startsWith(SPOTIFY_TRACK_PREFIX)) skipHidden(id, uri)
        currentContextUri = s.contextUri.orEmpty()
        if (item != null) { checkEndOfTrackTimer(id); currentTrackId = id }
        _nowPlaying.value = NowPlaying(
            contextUri = s.contextUri.orEmpty(),
            contextName = s.contextName.orEmpty(),
            provider = item?.provider.orEmpty(),
            uri = uri,
            explicit = item?.explicit == true,
            albumUri = item?.album?.uri.orEmpty(),
            prev = s.previous?.let(::songOf),
            next = s.next?.let(::songOf),
        )
        // Started or moved on without Myspoti asking (another device, a transfer back here): the
        // Connect mirror sends it back through the extensions. After this state's own follow-ups.
        val moved = trackChanged || (!wasPlaying && playing)
        if (moved || ConnectMirror.waitsBack) {
            val intended = engineIntended()
            main.post { if (!LocalPlayer.active.value && !routing) ConnectMirror.onEngine(s, moved, intended) }
        }
        // A resume Spotify took because another device played (see resumeThroughExtensions): the
        // song now plays on this phone, so the extensions play it, from where it is.
        resumeAfterPull?.let { (pulledId, at) ->
            when {
                SystemClock.elapsedRealtime() - at > RESUME_AFTER_PULL_MS -> resumeAfterPull = null
                !s.isPaused && !s.isBuffering && trackIdOf(uri) == pulledId && _activeDevice.value == null -> {
                    resumeAfterPull = null
                    main.post {
                        if (LocalPlayer.active.value || routing || _activeDevice.value != null) return@post
                        app.myspoti.host.android.Logbook.log("audio: $pulledId pulled back to this phone: the extensions play it again")
                        resumeThroughExtensions()
                    }
                }
            }
        }
        val state = boundState ?: return
        val holding = SystemClock.elapsedRealtime() < shuffleWantedUntil
        if (holding && s.shuffle == shuffleWanted) shuffleWantedUntil = 0L
        // Myspoti's shuffle plays the list in its own order with Spotify's off: shown on.
        val trusted = !holding || s.shuffle == shuffleWanted
        val dealt = AppShuffle.onPage(s.contextUri.orEmpty(), uri, s.shuffle, trusted)
        if (trusted) state.shuffle.value = s.shuffle || dealt
        // The page reports a speed other than 1 only for episodes: music stays at 1.
        _speed.value = s.speed.takeIf { it > 0.0 } ?: 1.0
        // A song from an extension keeps its own repeat: the muted Spotify copy that counts it
        // reports repeat off and turned the button back off right after a tap (reported: loop
        // button does nothing). A tap on a Spotify song is held until the page shows it.
        val repeatHeld = SystemClock.elapsedRealtime() < repeatWantedUntil
        if (repeatHeld && s.repeat.ordinal == repeatWanted) repeatWantedUntil = 0L
        if (!LocalPlayer.active.value && (!repeatHeld || s.repeat.ordinal == repeatWanted)) {
            // Repeat once is the page's repeat-track too: the page reporting it does not turn once into for good.
            if (!(s.repeat == Repeat.TRACK && _repeatMode.value == LocalRepeat.ONCE)) _repeatMode.value = s.repeat.ordinal
            state.repeat.value = s.repeat != Repeat.OFF
        }
        if (item == null) {
            state.updatePlayingState(playing)
            pushNotification(null, state.likeState.value)
            return
        }
        val liked = likedFor(uri, library[uri] ?: false)
        state.likeState.value = liked
        val song = songOf(item)
        djSong = song
        if (trackChanged) com.music.spotui.audio.dj.DjHost.onTrackChanged(uri)
        state.updateSongState(
            coverUri = song.coverUri,
            title = song.title,
            singer = song.singer,
            playingState = playing,
            songId = song.id,
            songIndex = state.queue.value.indexOfFirst { it.id == song.id }.coerceAtLeast(0),
            album = song.album,
        )
        pushNotification(song, liked)
        saveLastTrack(song, uri, liked, s.contextUri.orEmpty(), s.contextName.orEmpty(), queue = spotifyQueueOf(id))
        trackListen(uri, song, com.music.spotui.data.local.ListenHistory.Source.SPOTIFY, playing,
            context = s.contextUri.orEmpty(), episode = uri.startsWith("spotify:episode:"))
        // A song never asked about (the one restored at launch is not a change): its state is asked
        // once, not read as "not liked" until the next song. A failed ask is not repeated by every state.
        if (!trackChanged && library[uri] == null) refreshCurrentLiked(fromState = true)
        if (trackChanged) {
            refreshCurrentLiked()
            refreshDevice()
            // The engine moved on by itself. A Pause, seek, other play or account change
            // already queued on Main must not be undone by this older transition.
            val intent = userActionEpoch.get()
            val session = sessionGen.get()
            val request = routeAsk.get()
            if (playing && !adState.value) main.post {
                if (intent == userActionEpoch.get() && session == sessionGen.get() &&
                    request == routeAsk.get() && playing && !adState.value && _nowPlaying.value.uri == uri) {
                    backToExtensions(song, leftId, upcomingSongs(song)) { resumeFallback(song) }
                }
            }
        }
        val mv = com.music.spotui.video.MusicVideoController
        mv.onAudioBuffering(isBuffering, song.spotifyTrackId)
        // Clips are shown by the Classic player only: under the Immersive look no clip is looked up.
        val clipsShown = com.music.spotui.data.preferences.LookPref.look == com.music.spotui.data.preferences.Look.CLASSIC
        // Clip lookup only where it can pay off: video wanted, or the player screen
        // is up (toggle then is instant). Looking up every track by default cost
        // searches and full-audio alignment downloads for users who never watch.
        if (clipsShown && !isBuffering && playing && mv.inForeground && (mv.wantVideo || mv.hasPlayerScreen) && song.spotifyTrackId.isNotBlank())
            com.music.spotui.video.MusicVideoController.prepare(song.spotifyTrackId, song.title, song.singer, durationMs)
        val lookups = app.myspoti.power.EnergySettings.state.value.policy.allowBackgroundLookups
        // Lyrics are warmed in the background too (the next song's are there when it starts), but not on a metered network.
        if (!isBuffering && playing && lookups && (mv.inForeground || !com.music.spotui.data.DataSaver.metered)) {
            // The next song's once the playing one's are found: an extension answers one call at a time.
            com.music.spotui.data.api.LyricsApi.prefetch(lyricsTrack(song), then = _nowPlaying.value.next?.let { lyricsTrack(it) })
        }
        if (!isBuffering && playing && mv.inForeground && lookups) {
            // The next song's clip is looked up now, so its button is there when it starts. The
            // controller itself stays off under the data saver; a Spotify limit holds it too, as
            // it holds every other request. Only for someone who has the player open or wants
            // the clip: a lookup downloads ~145 s of audio, too much data and battery to spend on
            // every song for a user who never looks at the player.
            if (clipsShown && (mv.wantVideo || mv.hasPlayerScreen) && !MyspotiRuntime.host.licenseLimited()) _nowPlaying.value.next?.takeIf { it.spotifyTrackId.isNotBlank() && it.durationMs > 0 }?.let {
                // Without the song's length the match could not be checked, so nothing is cached for it.
                mv.prefetch(it.spotifyTrackId, it.title, it.singer, it.durationMs.toLong())
            }
        }
    }

    /** Songs whose saved state is being asked for by [refreshCurrentLiked] (one check in flight per song). */
    private val likeChecking = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** When a check of each song got no answer (even after its retry): states do not start another for a while. */
    private val likeCheckFailedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** The last line [refreshCurrentLiked] logged, so the same answer for the same song is logged once. */
    @Volatile private var lastLikeLog = ""

    /**
     * Asks Spotify whether the song shown is liked (a state it confirmed less than [SAVED_FRESH_MS]
     * ago is not asked for again). [fromState]: called because the page state shows a song with no
     * answer yet, so a song whose check just failed waits [LIKE_RETRY_AFTER_MS] before the next one.
     * An answer that never comes leaves the heart as it is: no "not liked" is written for it.
     */
    private fun refreshCurrentLiked(fromState: Boolean = false) {
        val uri = currentLikeUri().takeIf { it.startsWith(SPOTIFY_TRACK_PREFIX) || it.startsWith("spotify:episode:") } ?: return
        if (fromState && SystemClock.elapsedRealtime() - (likeCheckFailedAt[uri] ?: -LIKE_RETRY_AFTER_MS) < LIKE_RETRY_AFTER_MS) return
        if (!likeChecking.add(uri)) return
        scope.launch {
            try {
                // Through the shared, cached request path: a state Spotify confirmed less than
                // [SAVED_FRESH_MS] ago is not asked for again (its row asked for it already).
                var check = checkLibrary(listOf(uri))
                if (check.failed) {
                    // The page was not ready, or the request was lost: once more, for this song only.
                    kotlinx.coroutines.delay(LIKE_RETRY_MS)
                    if (currentLikeUri() == uri) check = checkLibrary(listOf(uri))
                }
                val answer = when {
                    check.failed -> "failed, from Spotify, song $uri, reason ${savedError.ifBlank { "no answer" }}"
                    uri in check.asked -> "${if (uri in check.saved) "liked" else "not liked"}, from Spotify, song $uri"
                    else -> "${if (uri in check.saved) "liked" else "not liked"}, from memory, song $uri"
                }
                val line = "liked check: answer $answer"
                if (line != lastLikeLog) { lastLikeLog = line; app.myspoti.host.android.Logbook.log(line) }
                if (check.failed) { likeCheckFailedAt[uri] = SystemClock.elapsedRealtime(); return@launch }
                likeCheckFailedAt.remove(uri)
                if (uri in check.asked) onLibraryItem(uri, uri in check.saved)
            } finally {
                likeChecking.remove(uri)
            }
        }
    }

    /** The app is on screen again, or a player opens: the song shown is asked for if its state is old (see [SAVED_FRESH_MS]). */
    fun refreshLikedIfStale() = refreshCurrentLiked()

    /** Back from the local player: the page is heard again if a mirror (an extension's, or the Connect mirror) had muted it. */
    fun unmuteMirror() {
        com.music.spotui.extensions.Extensions.mirrorReset("the local player stopped")
        // The Connect mirror unmutes the page itself, after pausing the song it mirrored.
        if (!ConnectMirror.stop("the local player stopped")) unmuteMirrorNow()
    }

    /** The page heard again, unless the Connect mirror holds it (an extension's mirror ending must not unmute it then). */
    fun unmuteMirrorNow() { if (api.player.localMute && !ConnectMirror.running) command { api.player.setLocalMute(false) } }

    /** The local player's state for the mirror guard: playing, track uri, duration. */
    fun localSnapshot3(): Triple<Boolean, String?, Long> =
        Triple(LocalPlayer.active.value && playing, _nowPlaying.value.uri.takeIf { LocalPlayer.active.value }, durationMs)
    fun localSnapshot(): Pair<Boolean, String?> = localSnapshot3().let { it.first to it.second }

    /** Back from the local player: the Spotify queue again. */
    fun restoreEngineQueue() = main.post { _queue.value = EngineQueue(); applyQueue(apiQueue) }

    private fun applyQueue(q: app.myspoti.api.Queue?) {
        apiQueue = q
        // While a downloaded or local file plays, the queue shown is the local player's.
        if (q == null || LocalPlayer.active.value) return
        // A move is under way: its steps are not shown, the order dropped stays (see [queueMove]).
        if (queueMovesInFlight.get() > 0) return
        if (SystemClock.elapsedRealtime() < staleUntil && order(q) in staleOrders) return
        fun items(list: List<app.myspoti.api.NowPlaying>) = list
            .filter { it.uri.startsWith("spotify:track:") || it.uri.startsWith("spotify:episode:") }
            .map { QueueItem(songOf(it), it.uri, it.uid.orEmpty(), "") }
        _queue.value = EngineQueue(
            current = q.current?.let(::songOf),
            queued = items(q.queued),
            nextUp = items(q.nextUp),
            currentUid = q.current?.uid.orEmpty(),
        )
        saveSpotifyQueue()
    }

    /** The page's queue from the song [id] on, for the saved session (see [saveLastTrack]). */
    private fun spotifyQueueOf(id: String): List<SongsModel> {
        val q = _queue.value
        if (LocalPlayer.active.value || id.isBlank()) return emptyList()
        return com.music.spotui.data.preferences.LastSession.queueFor(id, listOfNotNull(q.current) + (q.queued + q.nextUp).map { it.song })
    }

    /** The queue arrives after the song's state: it is saved with the song once it is there. */
    private fun saveSpotifyQueue() {
        val uri = _nowPlaying.value.uri
        val queue = spotifyQueueOf(trackIdOf(uri)).ifEmpty { return }
        val p = lastTrackPrefs()
        if (savedSource != com.music.spotui.data.preferences.LastSession.SOURCE_SPOTIFY || p.getString("uri", "") != uri) return
        val encoded = com.music.spotui.data.preferences.LastSession.encodeQueue(queue)
        if (p.getString("queue", "") != encoded) p.edit().putString("queue", encoded).apply()
    }

    /**
     * The car's queue: the current song as row 0, then the queued and next songs, capped at
     * [CAR_QUEUE_MAX]. A row's id is its place, which [Controls.skipToQueueItem] maps back through
     * [carQueue] (a uid is empty for some remote rows).
     */
    private fun publishCarQueue(q: EngineQueue, contextName: String) {
        val rows = (q.queued.asSequence() + q.nextUp.asSequence()).take(CAR_QUEUE_MAX).toList()
        carQueue = rows
        // The widget's peek follows the same queue, which moves without the song changing.
        com.music.spotui.widget.QueueWidget.showQueue(Graph.app, rows.map { peekOf(it.song) })
        fun entry(id: Long, s: SongsModel) = app.myspoti.host.android.QueueEntry(id, s.title, s.singer, ArtworkProvider.uriFor(s.coverUri)?.toString())
        val entries = listOfNotNull(q.current?.let { entry(0L, it) }) + rows.mapIndexed { i, item -> entry(i + 1L, item.song) }
        PlaybackService.updateQueue(
            title = contextName.ifBlank { Graph.app.getString(app.myspoti.engine.R.string.next_up) },
            items = entries,
            activeId = if (q.current != null) 0L else null,
        )
    }

    /** The songs the queue widget peeks at, in play order: the queued ones, then the page's list. */
    private fun upNextPeek(): Iterable<com.music.spotui.widget.QueueWidgetContent.Song> =
        _queue.value.let { q -> (q.queued.asSequence() + q.nextUp.asSequence()).map { peekOf(it.song) }.asIterable() }

    private fun peekOf(s: SongsModel) = com.music.spotui.widget.QueueWidgetContent.Song(s.title, s.singer, s.coverUri)

    // ── Listen history (in-app recap, year in review) ──
    private var listenKey = ""
    private var listenSong: SongsModel? = null
    private var listenSource = com.music.spotui.data.local.ListenHistory.Source.SPOTIFY
    private var listenContext = ""
    private var listenEpisode = false
    private var listenOnline: Boolean? = null
    private var listenPlayedMs = 0L
    private var listenTickAt = 0L
    private var listenWasPlaying = false

    /**
     * Adds the time played since the last call; a new [key] closes the previous listen.
     * [context] is the collection it was played from (album, playlist, liked, "") and [episode] a
     * podcast rather than a song: both go on the record for the year in review.
     */
    private fun trackListen(
        key: String,
        song: SongsModel?,
        source: com.music.spotui.data.local.ListenHistory.Source,
        isPlaying: Boolean,
        context: String = "",
        episode: Boolean = false,
    ) {
        val now = SystemClock.elapsedRealtime()
        if (listenWasPlaying && listenTickAt > 0) listenPlayedMs += now - listenTickAt
        val wasPlaying = listenWasPlaying
        if (key != listenKey) {
            closeListen()
            listenKey = key; listenSong = song; listenSource = source; listenPlayedMs = 0
            listenContext = context; listenEpisode = episode
            // Read once, when it starts: the phone may be offline by the time it ends.
            listenOnline = com.music.spotui.data.local.ListenHistory.online(Graph.app)
        }
        listenTickAt = now
        listenWasPlaying = isPlaying
        // The player stopped (a pause from the phone or another one, a call, the app closed for
        // good): its listen is written now, since the next song that would have written it may
        // never come.
        if (wasPlaying && !isPlaying) flushListen()
        com.music.spotui.queue.PlaybackFollow.onState()
    }

    /** The open listen is written and closed: nothing more is added to it when the same song comes back. */
    private fun closeListen() {
        val s = listenSong ?: return
        val listen = com.music.spotui.data.local.ListenHistory.Listen(
            System.currentTimeMillis(), listenKey, s.title, s.singer, s.album, s.coverUri, listenPlayedMs, listenSource,
            com.music.spotui.data.local.ListenHistory.artistsOf(s.singer, s.artistIds),
            durationMs = s.durationMs.toLong().takeIf { it > 0L },
            context = listenContext, episode = listenEpisode, online = listenOnline,
        )
        // "Don't count this" was on while it played: neither the record nor a scrobbler hears of it.
        if (!com.music.spotui.data.history.DontCount.covers(listen.startedAtMs, listen.endedAtMs)) {
            com.music.spotui.data.local.ListenHistory.record(listen)
            com.music.spotui.data.scrobble.Scrobbler.onListen(listen)
        }
        listenKey = ""; listenSong = null; listenPlayedMs = 0; listenTickAt = 0; listenWasPlaying = false
    }

    /**
     * Playback stops here: the song it was on is put down. Pausing, the app being closed and the
     * service going all end a session, and the listen of the last song of one is otherwise only
     * written when the next song arrives — never, if the app is killed first. Writing it twice is
     * not possible: whatever it writes, the open record goes with it.
     */
    fun flushListen() {
        val now = SystemClock.elapsedRealtime()
        if (listenWasPlaying && listenTickAt > 0) listenPlayedMs += now - listenTickAt
        listenTickAt = now
        listenWasPlaying = false
        closeListen()
    }

    // ── Commands ──

    /** Runs an API call off the caller, logging failures instead of crashing the UI. */
    private fun command(onFailure: (Throwable) -> Unit = {}, block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }.onFailure { Log.w(TAG, "command failed: ${it.message}"); onFailure(it) }
        }
    }

    private val transportLock = kotlinx.coroutines.sync.Mutex()
    private val transportGen = java.util.concurrent.atomic.AtomicInteger()

    /** Moved by [clearSession]: a transport started for an account that signed out is never sent. */
    private val sessionGen = java.util.concurrent.atomic.AtomicInteger()

    /**
     * Play, pause, skip: sent one at a time and only the newest one counts. Taps sent all
     * at once raced in the Web Player (a skip and a play crossing, a player stuck on one
     * song until restarted); one still waiting when a newer one comes is dropped.
     */
    /** [pullBack]: playback taken by another device comes back here first (not for a pause). */
    /**
     * [waitReady]: wait for the page when it is loading. Skips do not once a state was seen:
     * the player keeps them for after the reload (the song the taps point at plays then).
     */
    /**
     * [checkAfter]: when this phone was the one playing, the device check runs after the command
     * instead of before it, so the tap does not wait on a server round trip. A takeover it finds
     * then is pulled back as before; with another device known to be active, the check still
     * comes first, since the pull-back has to happen before the command.
     */
    /**
     * [done]: told once, on the main thread, whether the command was answered (true) or not
     * (failed, timed out, dropped for a newer one or for a page that never loaded).
     */
    private fun transport(
        pullBack: Boolean = true,
        waitReady: Boolean = true,
        checkAfter: Boolean = false,
        done: ((ok: Boolean) -> Unit)? = null,
        block: suspend (isLatest: () -> Boolean) -> Unit,
    ) {
        val gen = transportGen.incrementAndGet()
        val session = sessionGen.get()
        runningTransport?.let { job ->
            val held = SystemClock.elapsedRealtime() - runningSince
            if (job.isActive && held >= TRANSPORT_STUCK_MS) {
                Log.w(TAG, "transport stuck for $held ms: given up for the newer one")
                job.cancel()
            }
        }
        scope.launch {
            val self = coroutineContext[kotlinx.coroutines.Job]
            var told = false
            fun tell(ok: Boolean) {
                if (told) return
                told = true
                done?.invoke(ok)
            }
            var answered = false
            // Counted from inside: a coroutine cancelled before it starts never runs its finally.
            transportsInFlight.incrementAndGet()
            try {
                transportLock.withLock {
                    if (gen != transportGen.get()) return@withLock
                    runningTransport = self
                    runningSince = SystemClock.elapsedRealtime()
                    // A tap while the page loads (cold start, a reload): sent once it is there,
                    // instead of failing at once with "not ready".
                    if (waitReady && !api.ready.value && kotlinx.coroutines.withTimeoutOrNull(READY_WAIT_MS) { api.ready.first { it } } == null) {
                        Log.w(TAG, "transport dropped: the player page is not ready")
                        return@withLock
                    }
                    if (gen != transportGen.get()) return@withLock
                    // A Connect mirror just ended: the page is heard again before this command reaches it.
                    ConnectMirror.awaitEnded()
                    if (session != sessionGen.get() || gen != transportGen.get()) return@withLock
                    val checkLater = pullBack && checkAfter && _activeDevice.value == null
                    if (pullBack && !checkLater && api.ready.value) takeBackPlayback()
                    // Both may wait (a mirror's end, a device check): the session may have ended meanwhile.
                    if (session != sessionGen.get() || gen != transportGen.get()) return@withLock
                    // A cancellation of the caller is never swallowed (it must unwind); only the
                    // transport's own timeout and a real failure are logged here.
                    try {
                        kotlinx.coroutines.withTimeout(TRANSPORT_TIMEOUT_MS) { block { gen == transportGen.get() } }
                        answered = true
                        tell(true)
                    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                        Log.w(TAG, "transport timed out after ${TRANSPORT_TIMEOUT_MS} ms")
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "transport failed: ${e.message}")
                    }
                    if (checkLater && gen == transportGen.get() && api.ready.value) takeBackPlayback()
                }
            } finally {
                // A newer transport may hold the lock already: only this one's own mark is cleared.
                if (runningTransport === self) runningTransport = null
                tell(false)
                transportsInFlight.decrementAndGet()
                // An answered play or pause: the page gets a moment to say so before the screen
                // is put back on what it says (a slow network answers late, its state later).
                // One that failed is put right then too, whatever was wanted.
                if (answered) {
                    val until = SystemClock.elapsedRealtime() + COMMAND_SETTLE_MS
                    if (wantPlayingUntil != 0L) wantPlayingUntil = maxOf(wantPlayingUntil, until)
                    if (wantPausedUntil != 0L) wantPausedUntil = maxOf(wantPausedUntil, until)
                }
                reconcileAfter(commandSettled, COMMAND_SETTLE_MS)
            }
        }
    }

    /**
     * An extension's player command (spotify.player.* in the extension API), run the way the app's
     * own taps are: on the main thread, one at a time under [transportLock], after any tap already
     * being sent. It does not drop a waiting tap the way a newer tap does: the user's own command
     * still goes after it. Times out like a transport.
     */
    suspend fun <T> extensionCommand(block: suspend () -> T): T =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
            transportLock.withLock {
                transportsInFlight.incrementAndGet()
                try {
                    kotlinx.coroutines.withTimeout(TRANSPORT_TIMEOUT_MS) { block() }
                } finally {
                    transportsInFlight.decrementAndGet()
                    reconcileAfter(commandSettled, COMMAND_SETTLE_MS)
                }
            }
        }

    /** Transports started and not over yet: [reconcile] leaves the screen to them meanwhile. */
    private val transportsInFlight = java.util.concurrent.atomic.AtomicInteger()

    /** The transport holding [transportLock], and since when (see [TRANSPORT_STUCK_MS]). */
    @Volatile private var runningTransport: kotlinx.coroutines.Job? = null
    @Volatile private var runningSince = 0L

    /**
     * Plays [itemUri], then checks that the page really moved to it; a play the page lost
     * (busy, reloading) is sent once more instead of leaving the old song playing.
     */
    private suspend fun playChecked(itemUri: String, isLatest: () -> Boolean, play: suspend () -> Unit) {
        if (itemUri.startsWith(SPOTIFY_TRACK_PREFIX) && !allowsSpotifyMusic()) return
        play()
        repeat(2) { attempt ->
            val moved = kotlinx.coroutines.withTimeoutOrNull(PLAY_CHECK_MS) {
                api.player.state.first { it?.item?.uri == itemUri || !isLatest() }
            }
            if (moved != null || !isLatest()) return
            if (attempt == 0 && (!itemUri.startsWith(SPOTIFY_TRACK_PREFIX) || allowsSpotifyMusic())) {
                Log.w(TAG, "play of $itemUri not taken: sent again"); play()
            }
        }
    }

    /** Remember the Spotify context the given play keys belong to. */
    fun registerContext(urls: List<String>, contextUri: String) {
        urls.forEach { contextRegistry[it] = contextUri }
        contextRows[contextUri] = urls
    }

    /**
     * Each list's play keys in its own order, as last registered: where a picked song sits in it
     * (see [rowIndex]). The app's rows map one to one onto the list's items, in Spotify's order.
     */
    private val contextRows = ConcurrentHashMap<String, List<String>>()

    /**
     * The place of [song] in the list [ctx], sent with its uri as the official player sends a row's
     * index with its uri. Reported (900+ songs, Liked Songs): a song picked far down a big list
     * started another song. The uri alone is looked up in the list's first pages only (lists of a
     * hundred songs played the song picked); the index says where it is. Only past that first
     * stretch, so the plays that worked go out exactly as before. A given [order] is played as one
     * page of those songs (see player-bridge.js), where the uri is always found: no index then.
     */
    private fun rowIndex(song: String, ctx: String, order: List<String>?): Int? {
        if (order != null) return null
        val at = contextRows[ctx]?.indexOf(song) ?: return null
        return at.takeIf { it >= INDEXED_ROW_FROM }
    }

    // Names of the lists playback started from, as the app's own pages name them. Spotify's
    // state carries a context label, but it comes back blank for some lists, and the player
    // then showed the album name instead of the playlist's (B26). A context the page does not
    // name is shown with the name the app played it from.
    private val contextNames = ConcurrentHashMap<String, String>()

    /** [name] of the list at [contextUri], for the player header and the queue sheet. */
    fun registerContextName(contextUri: String, name: String) {
        if (contextUri.isNotBlank() && name.isNotBlank()) contextNames[contextUri] = name
    }

    /** The app's name for [contextUri], "" when the app never played from it (B26). */
    fun knownContextName(contextUri: String): String = contextNames[contextUri].orEmpty()

    /** Liked Songs plays as its own context: Spotify maps it to the account's liked list. */
    fun registerLikedSongs(urls: List<String>) = registerContext(urls, LIKED_CONTEXT)

    /** [holdMs]: how long states of another song are ignored, at most, while this one comes. */
    private fun markPending(
        trackId: String,
        itemUri: String? = trackId.takeIf { it.isNotBlank() }?.let { SPOTIFY_TRACK_PREFIX + it },
        holdMs: Long = PENDING_MS,
    ) {
        pendingSkip = 0
        pendingItemUri = itemUri
        bufferingState.value = true
        itemUri?.let { boundState?.likeState?.value = library[it] ?: false }
        intendPlaying()
        pendingTrackId = trackId
        pendingUntil = SystemClock.elapsedRealtime() + holdMs
        reconcileAfter(pendingEnded, holdMs)
        playing = true
        positionMs = 0
        positionAt = SystemClock.elapsedRealtime()
    }

    /**
     * Play [song] (a play key "spotify:track:<id>|<text>" or "episode:<id>"). [contextUri] is
     * the list it was picked from; when null, the last list that registered this track is used.
     */
    /**
     * [order]: the context's track uris in the order to play them (a sorted playlist).
     * [songs]: what the caller knows of the song (and of its list, in play order), for the
     * audio-source extensions: asked first when one is on ([askExtensions]), they play it in the
     * local player with the rest as the queue; a miss plays on Spotify as before. Without
     * [songs], the song is looked up on Spotify (a link, Recents, an extension's block).
     * [alone]: no list at all, not even the one that registered the track (a search hit), so
     * Spotify goes on with its own autoplay of related songs instead of, say, Liked Songs.
     */
    fun playSong(
        song: String, context: Context? = null, contextUri: String? = null, order: List<String>? = null, positionMs: Long? = null,
        songs: List<SongsModel>? = null, askExtensions: Boolean = true, alone: Boolean = false,
        fallbackTitle: String? = null,
        playlistIndex: Int? = null,
        pickedSong: SongsModel? = null,
    ) {
        userActed()
        // Data saver on mobile data: Spotify can't stream, only downloads and Local Files play.
        if (com.music.spotui.data.DataSaver.active) {
            app.myspoti.host.android.Logbook.log("audio: play blocked by Data Saver before source selection")
            main.post {
                com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.data_saver_blocked)
            }
            return
        }
        val routedId = if (song.startsWith("episode:")) null else spotifyTrackIdForPlayback(song)
        if (askExtensions && com.music.spotui.extensions.AudioRoute.asks(routedId,
                strictLossless() || com.music.spotui.extensions.Extensions.hasAudioSource())) {
            val ctx = if (alone) "" else (contextUri ?: contextRegistry[song]).orEmpty()
            val shuffle = isShuffleOn()
            val exactPick = pickedSong?.takeIf { it.spotifyTrackId == routedId }
            val picked = exactPick ?: songs?.firstOrNull { it.url == song && it.spotifyTrackId == routedId }
                ?: songs?.firstOrNull { it.spotifyTrackId == routedId }
            playThroughExtensions(routedId!!, picked, knownContextName(ctx), {
                // A history/list pick may have no Spotify context. Sending only one URI
                // would lose the remaining queue when Spotify ends that single item.
                if (ctx.isBlank() && !alone && canContinueOnSpotify()) {
                    keepFallbackOrder(routedId, songs, picked, order, knownContextName(ctx), shuffle)
                }
                val title = picked?.title ?: song.substringAfter('|', "").ifBlank { _nowPlaying.value.uri.takeIf { trackIdOf(it) == routedId }?.let { djSong?.title }.orEmpty() }
                playSong(song, context, contextUri, order, positionMs, askExtensions = false, alone = alone,
                    fallbackTitle = title, playlistIndex = playlistIndex)
            }) { isLatest, shown ->
                if (exactPick != null && songs != null)
                    com.music.spotui.extensions.ExtensionAudio.playList(songs, exactPick, knownContextName(ctx),
                        shuffle, ctx, isLatest, positionMs ?: 0L)
                else com.music.spotui.extensions.ExtensionAudio.route(routedId, songs, knownContextName(ctx),
                    shuffle, ctx, isLatest, shown, positionMs ?: 0L)
            }
            return
        }
        if (routedId != null && !allowsSpotifyMusic()) {
            showStrictUnavailable()
            return
        }
        if (askExtensions && routedId != null) com.music.spotui.extensions.Extensions.audioSkipped()?.let {
            app.myspoti.host.android.Logbook.log("audio: $it, Spotify plays $routedId")
        }
        cancelPendingSourceRoute()
        LocalPlayer.stop()
        cancelBurst()
        val episodeId = song.removePrefix("episode:").takeIf { song.startsWith("episode:") }
        val trackId = episodeId ?: spotifyTrackIdForPlayback(song) ?: return
        val itemUri = if (episodeId != null) "spotify:episode:$episodeId" else SPOTIFY_TRACK_PREFIX + trackId
        val ctx = if (alone) null else contextUri ?: contextRegistry[song]
        // What a smart shuffle ending brings back: the order of the last play that was not one.
        if (ctx != null) {
            val sent = order?.takeIf { ctx == contextUri }
            playedOrder = ctx to sent
            if (com.music.spotui.ui.screens.SmartShuffle.on.value != ctx) { plainOrder = ctx to AppShuffle.unshuffled(ctx, sent); smartPlayed = null }
            else if (sent != null) smartPlayed = ctx
        }
        playedByHand = itemUri
        markPending(if (episodeId != null) "" else trackId, itemUri)
        val fallbackEpoch = userActionEpoch.get()
        val owner = sessionGen.get()
        val revision = losslessFallback.revision
        // Context-page callbacks do not pass fallbackTitle and the new song need not
        // have reached djSong yet. A missing display title must not disable the watchdog.
        val observedTitle = fallbackTitle ?: if (canContinueOnSpotify() && routedId != null && routedId == spotifyFallbackId) {
            djSong?.takeIf { it.spotifyTrackId == routedId }?.title.orEmpty()
        } else null
        val observation = observedTitle?.let { FallbackTiming() }
        val guarded = observation != null && canContinueOnSpotify() && routedId != null && spotifyFallbackId == routedId
        transport(pullBack = !guarded, done = { ok ->
            // An unready/cancelled transport never starts the per-track watchdog.
            if (!ok && observation != null && !observation.dispatched && routedId != null &&
                ownsFallback(routedId, fallbackEpoch, owner, revision)) backupNotStarted(routedId)
        }) { isLatest ->
            if (strictLossless() && routedId != null && spotifyFallbackId == routedId)
                applyFallbackStreamingQuality(isLatest)
            val current = { isLatest() && (!guarded || (routedId != null && ownsFallback(routedId, fallbackEpoch, owner, revision))) }
            if (!current()) return@transport
            playChecked(itemUri, current) {
                if (observation != null && !observation.dispatched && routedId != null && observedTitle != null) {
                    observation.onDispatch(SystemClock.elapsedRealtime())
                    watchFallback(routedId, observedTitle, observation, fallbackEpoch)
                }
                Log.d(TAG, "playing $itemUri in ${ctx ?: "no context"}: ${queueTag()}")
                if (ctx != null) {
                    val sent = order?.takeIf { ctx == contextUri }
                    api.player.play(ctx, trackUri = itemUri,
                        index = playlistIndex?.takeIf { it >= 0 && ctx == contextUri } ?: rowIndex(song, ctx, sent),
                        positionMs = positionMs, order = sent)
                }
                else api.player.play(itemUri, positionMs = positionMs)
            }
        }
    }

    // ── A song sent to the audio-source extensions ──
    /** Bumped by every play; a resolution that finishes after a newer one was asked plays nothing. */
    private val routeAsk = java.util.concurrent.atomic.AtomicInteger()
    private var routeJob: kotlinx.coroutines.Job? = null
    private var routeDeadline: Runnable? = null
    private fun clearRouteDeadline() {
        routeDeadline?.let(main::removeCallbacks)
        routeDeadline = null
    }
    /** The Spotify id of the song the extensions are being asked for, shown loading meanwhile. */
    private val routingState = mutableStateOf<String?>(null)
    private fun strictLossless() = com.music.spotui.data.preferences.StrictLosslessPref.on
    private fun allowsSpotifyMusic() = com.music.spotui.extensions.LosslessRoutePolicy.allowsSpotifyMusic(
        com.music.spotui.data.preferences.StrictLosslessPref.onlyOn,
    )

    /** Enabling FLAC-only invalidates any earlier Spotify fallback or pending source pick. */
    fun flacOnlyEnabled() {
        resetSpotifyRecovery()
        transportGen.incrementAndGet()
        sourcePickEpoch.incrementAndGet()
        spotifyDue = null
        spotifyFallbackId = null
        fallbackWatch?.cancel()
        resumeWhenReady = false
        cancelBurst()
        cancelPendingSourceRoute()
        if (com.music.spotui.extensions.Extensions.sessionSource.value == com.music.spotui.extensions.SPOTIFY_SOURCE)
            com.music.spotui.extensions.Extensions.setSessionSource(null)
        ConnectMirror.stop("FLAC-only playback")
        com.music.spotui.extensions.Extensions.mirrorReset("FLAC-only playback")
        if (LocalPlayer.active.value) LocalPlayer.enforceFlacOnly()
        else if (_activeDevice.value == null && _nowPlaying.value.uri.startsWith(SPOTIFY_TRACK_PREFIX)) pauseSilently()
    }

    private suspend fun applyFallbackStreamingQuality(isLatest: () -> Boolean) {
        if (!isLatest() || com.music.spotui.data.DataSaver.active) return
        val configured = com.music.spotui.data.preferences.getStreamingQuality(
            Graph.app, cellular = com.music.spotui.data.DataSaver.metered,
        )
        val level = com.music.spotui.data.preferences.spotifyFallbackQuality(configured, app.myspoti.spotify.AccountPlan.premium.value)
        kotlinx.coroutines.withTimeoutOrNull(1_500L) {
            MyspotiRuntime.spotify.player.setAudioQuality(level.level)
        }
    }

    private fun cancelPendingSourceRoute() {
        clearRouteDeadline()
        com.music.spotui.ui.feedback.PlaybackRecovery.clear()
        preparingDownloads = null
        // A tap can wait behind a WebView command (or change devices without a new play).
        // Retire Spotify's delayed refusal retry now, not when the next command gets through.
        if (MyspotiRuntime.isStarted) MyspotiRuntime.spotify.player.cancelPendingPlayRecovery()
        routeJob?.cancel()
        routeJob = null
        if (routingState.value == null) return
        routeAsk.incrementAndGet()
        routingState.value = null
        bufferingState.value = false
    }

    private fun showStrictUnavailable() {
        main.post {
            com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.strict_lossless_unavailable, long = true)
        }
    }

    private val losslessFallback = LosslessFallbackSession()

    /** A new account, explicit source choice or changed lossless setting revokes the grant and old cards. */
    internal fun resetSpotifyRecovery() {
        losslessFallback.clear()
        com.music.spotui.ui.feedback.PlaybackRecovery.clear()
    }
    internal val spotifyRecoveryRevision: Long get() = losslessFallback.revision

    private fun canOfferSpotifyRecovery(): Boolean =
        allowsSpotifyMusic() && _activeDevice.value == null && !com.music.spotui.cast.CastPlayback.active &&
            !com.music.spotui.data.DataSaver.active && !adState.value

    internal fun canContinueOnSpotify(): Boolean = losslessFallback.allows(
        strictLossless(), com.music.spotui.data.preferences.StrictLosslessPref.onlyOn, canOfferSpotifyRecovery(),
    )

    /** Only the still-current, local music intent may start an unattended backup. */
    private fun readyForAutomaticSpotifyBackup(): Boolean =
        MyspotiRuntime.isStarted && acceptsSessionUpdates() && api.ready.value && !phoneBusy &&
            !MyspotiRuntime.host.loginRequired.value && !MyspotiRuntime.spotify.player.playsElsewhere.value &&
            api.jam.session.value == null && com.music.spotui.data.offline.OfflineStore.networkAllowed(Graph.app)

    private fun showFlacRecovery(
        message: String,
        isCurrent: () -> Boolean,
        retry: () -> Unit,
        next: (() -> Unit)?,
        continueOnSpotify: ((automatic: Boolean) -> Unit)? = null,
    ) {
        val revision = losslessFallback.revision
        val intent = userActionEpoch.get()
        val owner = sessionGen.get()
        val route = routeAsk.get()
        val source = sourcePickEpoch.get()
        val guarded = {
            revision == losslessFallback.revision && intent == userActionEpoch.get() &&
                owner == sessionGen.get() && route == routeAsk.get() &&
                source == sourcePickEpoch.get() && !routing && !isPlaying() && isCurrent()
        }
        val allowed = { !losslessFallback.granted && canOfferSpotifyRecovery() && strictLossless() }
        fun startBackup(automatic: Boolean) {
            val play = continueOnSpotify ?: return
            if (!guarded() || !allowed() || (automatic && !readyForAutomaticSpotifyBackup())) return
            userActed()
            // The existing per-process listening grant tries FLAC first on future occurrences.
            // It is not a quality/source setting and is never restored after process death.
            losslessFallback.grant()
            play(automatic)
        }
        com.music.spotui.ui.feedback.PlaybackRecovery.show(Graph.app, PlaybackDecision.Choice(
            message = message,
            isCurrent = guarded,
            retry = retry,
            next = next,
            mayUseSpotify = allowed,
            useSpotify = continueOnSpotify?.let { { startBackup(false) } },
            automaticReady = ::readyForAutomaticSpotifyBackup,
            useSpotifyAutomatically = continueOnSpotify?.let { { startBackup(true) } },
            stayPaused = continueOnSpotify?.let { { if (guarded()) pause(by = "playback recovery") } },
            automaticStateChanged = { pushNotification(null, boundState?.likeState?.value ?: false) },
        ))
    }

    internal fun showQueuedFlacRecovery(track: LocalTrack, positionMs: Long, reason: SourceFailure) {
        val message = Graph.app.getString(when (reason) {
            SourceFailure.NO_MATCH, SourceFailure.NO_FLAC -> app.myspoti.engine.R.string.flac_queue_paused_absent
            SourceFailure.STARTING, SourceFailure.BUSY, SourceFailure.COOLDOWN, SourceFailure.TIMEOUT,
            SourceFailure.TEMPORARY -> app.myspoti.engine.R.string.flac_queue_paused_temporary
            else -> app.myspoti.engine.R.string.flac_queue_paused
        })
        val eligible = streamedTrackId(track).isNotBlank() && !track.speech && !track.isRadio
        showFlacRecovery(
            message,
            isCurrent = { LocalPlayer.active.value && LocalPlayer.current() === track && !LocalPlayer.playWhenReady() },
            retry = { LocalPlayer.retryInterrupted(track, positionMs) },
            next = if (LocalPlayer.upcoming().isNotEmpty()) ({ next(by = "playback recovery") }) else null,
            continueOnSpotify = if (eligible) ({ automatic ->
                val why = if (automatic) "session backup after 10-second recovery countdown" else "chosen after FLAC could not start"
                playLocalOnSpotify(track, positionMs, why)
                Unit
            }) else null,
        )
    }

    internal fun showInterruptedPlayback(track: LocalTrack, positionMs: Long) {
        val offline = !com.music.spotui.data.offline.OfflineStore.isOnline(Graph.app)
        val message = Graph.app.getString(if (offline) app.myspoti.engine.R.string.playback_recovery_offline
            else app.myspoti.engine.R.string.source_playback_interrupted)
        showFlacRecovery(
            message,
            isCurrent = { LocalPlayer.active.value && LocalPlayer.current() === track && !LocalPlayer.playWhenReady() },
            retry = { LocalPlayer.retryInterrupted(track, positionMs) },
            next = if (LocalPlayer.upcoming().isNotEmpty()) ({ next(by = "playback recovery") }) else null,
        )
    }

    private var routingUntil = 0L
    private var routingStartedAt = 0L
    private var routingContext = ""
    private var routingOccurrence: SongsModel? = null
    /** A song is shown loading while the extensions are asked for its audio (nothing plays yet). */
    val routing: Boolean get() = routingState.value != null && SystemClock.elapsedRealtime() < routingUntil

    /**
     * Plays the song [trackId] through the audio-source extensions ([play]: ExtensionAudio, told
     * whether its answer is still the latest ask and how to show the song once it knows it).
     * What played pauses and the song shows at once, loading, under its own Spotify uri: its
     * lyrics, Canvas, artists and colours load while the extensions answer. The latest pick wins:
     * an older answer plays nothing. [contextName]: the list it is played from, shown meanwhile.
     * [fallback] (on the main thread): they had nothing, Spotify plays.
     */
    fun playThroughExtensions(
        trackId: String, song: SongsModel?, contextName: String, fallback: () -> Unit,
        nextOnFailure: (() -> Unit)? = null,
        play: suspend (isLatest: () -> Boolean, shown: (SongsModel) -> Unit) -> Boolean,
    ) {
        val old = routingOccurrence
        val sameRow = old === song || (old?.rowUid.orEmpty().isBlank() && song?.rowUid.orEmpty().isBlank()) ||
            (old?.rowUid?.isNotBlank() == true && old.rowUid == song?.rowUid)
        if (sameRow && strictLossless() && com.music.spotui.extensions.LosslessRoutePolicy.samePendingLookup(
                routing, routingState.value, routingContext, trackId, contextName,
            )) return
        com.music.spotui.ui.feedback.PlaybackRecovery.clear()
        if (MyspotiRuntime.isStarted) MyspotiRuntime.spotify.player.cancelPendingPlayRecovery()
        clearRouteDeadline()
        routeJob?.cancel()
        val ask = routeAsk.incrementAndGet()
        app.myspoti.host.android.Logbook.log("audio: request routed (FLAC only=${!allowsSpotifyMusic()}, FLAC preferred=${strictLossless()})")
        transportGen.incrementAndGet()
        val deviceAtRequest = _activeDevice.value?.id
        val isLatest = { routeAsk.get() == ask && _activeDevice.value?.id == deviceAtRequest &&
            !com.music.spotui.cast.CastPlayback.active }
        spotifyFallbackId = null; fallbackRest = null; fallbackLocalQueue = null
        cancelBurst()
        if (LocalPlayer.active.value) LocalPlayer.pause()
        else if (playing && (allowsSpotifyMusic() || _activeDevice.value == null)) { intendPaused(); transport(pullBack = false) { api.player.pause() } }
        playing = false; bufferingState.value = true
        positionMs = 0; positionAt = SystemClock.elapsedRealtime()
        routingState.value = trackId
        routingStartedAt = SystemClock.elapsedRealtime()
        routingUntil = routingStartedAt + ROUTE_HOLD_MS
        routingContext = contextName
        routingOccurrence = song
        song?.let(::showRouted)
        val recoveryRevision = losslessFallback.revision
        // Both the clock and a normal completion run on Main. Retire the exact request
        // before dispatching: a slow extension may finish even after coroutine cancellation.
        fun continueAfterMiss(reason: com.music.spotui.extensions.SourceFailure): Boolean {
            if (!isLatest() || routingState.value != trackId || recoveryRevision != losslessFallback.revision ||
                !canContinueOnSpotify()) return false
            clearRouteDeadline()
            routeAsk.incrementAndGet()
            routingState.value = null
            routeJob?.cancel()
            routeJob = null
            spotifyFallbackId = trackId
            com.music.spotui.extensions.Extensions.noteAttempt(trackId) {
                it.copy(fallback = "Spotify: session backup after " + reason.label)
            }
            fallback()
            return true
        }
        if (canContinueOnSpotify()) {
            // Do not wait for a blocking provider to acknowledge cancellation. A successful
            // local start, a newer pick, Pause, a source change or a transfer wins instead.
            routeDeadline = Runnable { continueAfterMiss(com.music.spotui.extensions.SourceFailure.TIMEOUT) }
                .also { main.postDelayed(it, LosslessFallbackSession.START_BUDGET_MS) }
        }
        routeJob = scope.launch {
            fun stopWithoutFallback(reason: com.music.spotui.extensions.SourceFailure) {
                main.post {
                    if (!isLatest() || routingState.value != trackId || continueAfterMiss(reason)) return@post
                    clearRouteDeadline()
                    routingState.value = null
                    bufferingState.value = false
                    // The loading snapshot kept the service awake. A rejected source may never
                    // send another player event, so publish this terminal state immediately.
                    pushNotification(null, boundState?.likeState?.value ?: false)
                    val message = Graph.app.getString(
                        if (allowsSpotifyMusic()) app.myspoti.engine.R.string.strict_lossless_check_failed
                        else app.myspoti.engine.R.string.flac_only_failed,
                        reason.label,
                    )
                    com.music.spotui.extensions.Extensions.noteAttempt(trackId) { it.copy(fallback = "Spotify not started: ${reason.label}") }
                    showFlacRecovery(message,
                        // A link can fail before metadata has reached Now Playing. The
                        // route generation still identifies that exact failed request.
                        isCurrent = { isLatest() && (song == null || trackIdOf(_nowPlaying.value.uri) == trackId) },
                        retry = { playThroughExtensions(trackId, song, contextName, fallback, nextOnFailure, play) },
                        next = nextOnFailure ?: if (_queue.value.let { it.queued.isNotEmpty() || it.nextUp.isNotEmpty() }) {
                            { next(by = "playback recovery") }
                        } else null,
                        continueOnSpotify = { automatic ->
                            spotifyFallbackId = trackId
                            spotifyPlayed.add(trackId)
                            com.music.spotui.extensions.Extensions.noteAttempt(trackId) {
                                it.copy(fallback = if (automatic) "Spotify: session backup after 10-second recovery countdown"
                                    else "Spotify: explicitly chosen after FLAC could not start")
                            }
                            fallback()
                        },
                    )
                }
            }
            val played = try {
                play(isLatest) { s -> main.post { if (isLatest()) showRouted(s) } }
            } catch (blocked: com.music.spotui.extensions.ExtensionAudio.FlacLookupBlocked) {
                stopWithoutFallback(blocked.reason)
                return@launch
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                stopWithoutFallback(com.music.spotui.extensions.SourceFailure.TIMEOUT)
                return@launch
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                app.myspoti.host.android.Logbook.log("audio: asking the extensions for $trackId failed: $error")
                if (strictLossless() && com.music.spotui.extensions.Extensions.sessionSource.value != com.music.spotui.extensions.SPOTIFY_SOURCE) {
                    stopWithoutFallback(com.music.spotui.extensions.SourceFailure.TEMPORARY)
                    return@launch
                }
                false
            }
            if (!played && !allowsSpotifyMusic()) {
                stopWithoutFallback(com.music.spotui.extensions.SourceFailure.NO_FLAC)
                return@launch
            }
            if (!played || !isLatest()) main.post {
                if (routeAsk.get() == ask && !isLatest()) {
                    cancelPendingSourceRoute()
                    return@post
                }
                if (!played && isLatest()) {
                    clearRouteDeadline()
                    if (!allowsSpotifyMusic()) {
                        stopWithoutFallback(com.music.spotui.extensions.SourceFailure.NO_FLAC)
                        return@post
                    }
                    app.myspoti.host.android.Logbook.log("audio: no extension had ${song?.title ?: trackId}, Spotify plays")
                    // A slow source does not blacklist a later occurrence. The current one stays
                    // on Spotify through pause/resume unless the listener explicitly switches.
                    if (com.music.spotui.extensions.Extensions.missedLately(trackId)) spotifyPlayed.add(trackId)
                    com.music.spotui.extensions.Extensions.noteAttempt(trackId) { it.copy(fallback = it.fallback ?: "Spotify: no playable extension source") }
                    routingState.value = null; spotifyFallbackId = trackId; fallback()
                }
            }
        }
    }

    /**
     * A song of the local queue an extension streams had no audio there, or would not play: Spotify
     * plays it from [positionMs], in the list it came from, and goes on with that list (as a miss
     * at the pick does). False: it cannot (no Spotify id, data saver), the caller skips it.
     */
    fun playUnavailableOnSpotify(t: LocalTrack, positionMs: Long, reason: SourceFailure): Boolean {
        if (!allowsSpotifyMusic()) {
            com.music.spotui.extensions.Extensions.noteAttempt(streamedTrackId(t)) { it.copy(fallback = "Spotify not started: FLAC only") }
            return false
        }
        val ext = com.music.spotui.extensions.Extensions
        if (strictLossless() && ext.sessionSource.value != com.music.spotui.extensions.SPOTIFY_SOURCE &&
            !reason.confirmsFlacUnavailable && !canContinueOnSpotify()) {
            ext.noteAttempt(streamedTrackId(t)) { it.copy(fallback = "Spotify not started: " + reason.label) }
            return false
        }
        return playLocalOnSpotify(t, positionMs, reason.label)
    }

    private fun playLocalOnSpotify(t: com.music.spotui.data.local.LocalTrack, positionMs: Long, why: String): Boolean {
        val id = streamedTrackId(t)
        if (id.isBlank() || t.speech || t.isRadio || !canOfferSpotifyRecovery() ||
            !LocalPlayer.active.value || LocalPlayer.current() !== t) return false
        app.myspoti.host.android.Logbook.log("local: ${t.title} $why, Spotify plays it")
        spotifyPlayed.add(id)
        spotifyFallbackId = id
        com.music.spotui.extensions.Extensions.noteAttempt(id) { it.copy(fallback = "Spotify: ${why}") }
        // The local queue after it, for the extensions to go on with once Spotify has played it.
        fallbackLocalQueue = makeLocalSnapshot(t, LocalPlayer.upcoming(), LocalPlayer.queuedCount())
        fallbackRest = Triple(id, fallbackLocalQueue?.upcoming.orEmpty().map { it.song }, LocalPlayer.contextName)
        playSong(buildSpotifyPlayQuery(id, t.title, t.artist), contextUri = LocalPlayer.contextUri.ifBlank { null },
            positionMs = positionMs.takeIf { it > 0 }, askExtensions = false, fallbackTitle = t.title)
        return true
    }

    private fun ownsFallback(id: String, action: Long, owner: Int, revision: Long) =
        revision == losslessFallback.revision && owner == sessionGen.get() &&
            action == userActionEpoch.get() && spotifyFallbackId == id &&
            !LocalPlayer.active.value && !routing && canOfferSpotifyRecovery()

    private fun backupNotStarted(id: String) {
        Log.w(TAG, "Spotify fallback was not dispatched; queue left in place")
        intendPaused()
        bufferingState.value = false
        playing = false
        pendingTrackId = null
        pendingItemUri = null
        pushNotification(null, boundState?.likeState?.value ?: false)
        val saved = fallbackRest
        val position = getCurrentPosition()
        val contextUri = _nowPlaying.value.contextUri.ifBlank { null }
        showFlacRecovery(Graph.app.getString(app.myspoti.engine.R.string.spotify_backup_not_started),
            isCurrent = { spotifyFallbackId == id && fallbackRest === saved },
            retry = {
                // This retries the same explicitly requested/eligible backup, never changes
                // the listening session's preference, and still obeys FLAC-only.
                if (canOfferSpotifyRecovery()) playSong(SPOTIFY_TRACK_PREFIX + id, contextUri = contextUri,
                    positionMs = position.takeIf { it > 0 }, askExtensions = false, fallbackTitle = "")
            },
            next = if (saved?.second?.isNotEmpty() == true) ({ next(by = "playback recovery") }) else null)
    }

    /** The engine already selected this occurrence and was paused for the lossless lookup. */
    private fun resumeFallback(song: SongsModel) {
        val id = song.spotifyTrackId
        val action = userActionEpoch.get()
        val owner = sessionGen.get()
        val revision = losslessFallback.revision
        val expected = SPOTIFY_TRACK_PREFIX + id
        if (!ownsFallback(id, action, owner, revision) || _nowPlaying.value.uri != expected) return
        val observation = if (canContinueOnSpotify()) FallbackTiming() else null
        intendPlaying()
        playing = true
        transport(pullBack = false, done = {
            if (observation != null && !observation.dispatched && ownsFallback(id, action, owner, revision) &&
                _nowPlaying.value.uri == expected) backupNotStarted(id)
        }) { isLatest ->
            if (!isLatest() || !ownsFallback(id, action, owner, revision) || _nowPlaying.value.uri != expected ||
                api.player.state.value?.item?.uri != expected) return@transport
            if (observation != null) {
                observation.onDispatch(SystemClock.elapsedRealtime())
                watchFallback(id, song.title, observation, action)
            }
            api.player.resume()
        }
    }

    /**
     * A song of the local queue sent to Spotify for want of the extensions ([playLocalOnSpotify])
     * must be playing there within [FALLBACK_START_MS]; else (Spotify refused it: a Jam, a free
     * account's limits, no network to it) the queue goes on with its next song, as a song neither
     * has is skipped, rather than standing still on a refused play.
     */
    private fun watchFallback(id: String, title: String, timing: FallbackTiming, action: Long) {
        fallbackWatch?.cancel()
        val owner = sessionGen.get()
        val revision = losslessFallback.revision
        val initial = api.player.state.value
        val before = trackIdOf(initial?.item?.uri.orEmpty()).ifBlank { trackIdOf(_nowPlaying.value.uri) }
        // Looked at twice a second (the scope is the main thread's): the song seen playing once is
        // a success. Only one never seen playing within the time, with nobody else having moved
        // on, is skipped. Looked at once at the end, it took a song played then skipped or paused
        // by the user for a refused one: it skipped again and played on after a pause (dev 3136).
        fallbackWatch = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(FALLBACK_LOOK_MS)
                if (!ownsFallback(id, action, owner, revision)) return@launch
                val state = api.player.state.value
                val now = trackIdOf(state?.item?.uri.orEmpty())
                // Neither the optimistic UI nor the state held before command dispatch is proof.
                if (state !== initial && now == id && state?.isPaused == false && !state.isBuffering) {
                    fallbackFailures = 0
                    return@launch
                }
                if (state !== initial && now.isNotBlank() && now != id && now != before) return@launch
                if (timing.expired(SystemClock.elapsedRealtime(), FALLBACK_START_MS)) break
            }
            fallbackFailed(id, title)
        }
    }

    /** When the user last skipped, went back, paused, played or picked a song (elapsedRealtime). */
    private val userActionEpoch = java.util.concurrent.atomic.AtomicLong()
    // Home may still be loading an album when Pause or Next arrives. A late result
    // is never permission to undo that newer playback command.
    internal val playbackIntentVersion: Long get() = userActionEpoch.get()
    private fun userActed() {
        userActionEpoch.incrementAndGet()
        com.music.spotui.ui.feedback.PlaybackRecovery.clear()
    }

    private var fallbackWatch: kotlinx.coroutines.Job? = null
    /** Songs skipped in a row because neither the extensions nor Spotify played them. */
    private var fallbackFailures = 0

    private fun fallbackFailed(id: String, title: String) {
        val rest = fallbackRest?.takeIf { it.first == id }
        // The saved tail already excludes the current occurrence. A second copy of
        // the same recording is a distinct, intentional queue entry.
        val songs = rest?.second.orEmpty()
        val next = songs.firstOrNull()
        fallbackFailures++
        if (next == null || fallbackFailures > MAX_FALLBACK_FAILURES) {
            app.myspoti.host.android.Logbook.log("local: Spotify did not play $title either, ${if (next == null) "no song after it" else "$fallbackFailures songs failed in a row"}: stopped")
            fallbackFailures = 0
            // Keep the saved tail available for an explicit Play or Next, but do not
            // dispatch another item automatically after the consecutive-failure cap.
            intendPaused()
            bufferingState.value = false
            playing = false
            pendingTrackId = null
            pendingItemUri = null
            pushNotification(null, boundState?.likeState?.value ?: false)
            val message = if (title.isNotBlank()) Graph.app.getString(app.myspoti.engine.R.string.song_unavailable, title)
                else Graph.app.getString(app.myspoti.engine.R.string.spotify_backup_not_started)
            showFlacRecovery(message, isCurrent = { spotifyFallbackId == id && fallbackRest === rest },
                retry = { play(by = "playback recovery") },
                next = if (next != null) ({ next(by = "playback recovery") }) else null)
            return
        }
        app.myspoti.host.android.Logbook.log("local: Spotify did not play $title within ${FALLBACK_START_MS / 1000} s: the queue goes on with ${next.title}")
        com.music.spotui.ui.feedback.Feedback.show(Graph.app, Graph.app.getString(app.myspoti.engine.R.string.song_unavailable_skipped, title))
        val savedQueue = rest ?: return
        val name = savedQueue.third
        if ((strictLossless() || next.spotifyTrackId.isBlank()) && advanceFallbackQueue(next, savedQueue)) return
        if (next.spotifyTrackId.isBlank()) return
        playThroughExtensions(next.spotifyTrackId, next, name, fallback = {
            // The next one is not on the extensions either: Spotify is tried for it, watched the same way.
            spotifyPlayed.add(next.spotifyTrackId)
            fallbackRest = Triple(next.spotifyTrackId, songs.drop(1), name)
            playSong(buildSpotifyPlayQuery(next.spotifyTrackId, next.title, next.singer),
                positionMs = null, askExtensions = false, fallbackTitle = next.title)
        }) { isLatest, _ ->
            com.music.spotui.extensions.ExtensionAudio.playList(songs, next, name, shuffle = false, isLatest = isLatest)
                .also { if (it) fallbackFailures = 0 }
        }
    }

    /** What picking an audio source in the quality sheet did to the song playing ([switchSource]). */
    private val sourcePickEpoch = java.util.concurrent.atomic.AtomicInteger()

    enum class SourceSwitch {
        /** The song plays from it, from where it was (or already did). */
        PLAYING,
        /** It does not have the song (or cannot answer now): the song goes on where it played, the order is the one before. */
        MISSING, STARTING, INACTIVE, COOLDOWN, TIMEOUT, TEMPORARY, UNVERIFIED, SIGN_IN, NO_FLAC, INVALID_RESPONSE,
        /** A stream was offered to the player; it has not necessarily opened yet. */
        PREPARING, SUPERSEDED, BLOCKED_BY_FLAC_ONLY,
        /** The song goes on as it plays (its download, another device, a cast, the song changed): the songs after it come from it. */
        NEXT_SONG,
    }

    /**
     * The audio source [id] (an extension, or [com.music.spotui.extensions.SPOTIFY_SOURCE]) picked
     * in the quality sheet: first of the order for this session (Extensions.setSessionSource, never
     * saved) and the song playing plays from it, from where it is. An extension is asked for the
     * song alone first, nothing stopping meanwhile: without it ([SourceSwitch.MISSING]) the song
     * goes on and the order stays as it was. Spotify picked while an extension streams: Spotify
     * plays the song from there, in its list. Picked while paused, the song stays paused: put on
     * the new source where it was, it starts at the user's next play ([putPausedOnExtension],
     * [spotifyDue]). [done] on the main thread.
     */
    fun switchSource(id: String, done: (SourceSwitch) -> Unit) {
        resetSpotifyRecovery()
        val ext = com.music.spotui.extensions.Extensions
        val pick = sourcePickEpoch.incrementAndGet()
        val owner = sessionGen.get()
        val device = _activeDevice.value?.id
        spotifyDue = null
        val local = LocalPlayer.active.value
        val t = if (local) LocalPlayer.current() else null
        val streamed = t?.let(::streamedTrackId).orEmpty()
        val trackId = if (local) streamed else trackIdOf(_nowPlaying.value.uri)
        val elsewhere = _activeDevice.value != null || routing || com.music.spotui.data.DataSaver.active || com.music.spotui.cast.CastPlayback.active
        if (id == com.music.spotui.extensions.SPOTIFY_SOURCE) {
            if (!allowsSpotifyMusic()) { done(SourceSwitch.BLOCKED_BY_FLAC_ONLY); return }
            ext.setSessionSource(id)
            done(when {
                !local -> SourceSwitch.PLAYING
                t == null || streamed.isBlank() || elsewhere -> SourceSwitch.NEXT_SONG
                // Paused: it stays paused where it is, the user's next play plays it on Spotify from there.
                !LocalPlayer.playWhenReady() -> {
                    spotifyDue = streamed
                    app.myspoti.host.android.Logbook.log("local: ${t.title} paused, Spotify plays it at the next play")
                    SourceSwitch.PLAYING
                }
                playLocalOnSpotify(t, LocalPlayer.position(), "picked in the player") -> SourceSwitch.PLAYING
                else -> SourceSwitch.NEXT_SONG
            })
            return
        }
        if (local && streamed.isNotBlank() && com.music.spotui.extensions.ExtensionAudio.providerOf(streamed) == id) { ext.setSessionSource(id); done(SourceSwitch.PLAYING); return }
        val song = when {
            trackId.isBlank() || elsewhere -> null
            t != null -> localSong(t)
            else -> _queue.value.current?.takeIf { it.spotifyTrackId == trackId }
        }
        if (song == null) { ext.setSessionSource(id); done(SourceSwitch.NEXT_SONG); return }
        app.myspoti.host.android.Logbook.log("audio: ${song.title} asked to $id, picked in the player")
        scope.launch {
            val result = try {
                ext.audioFrom(id, ext.trackInfo(trackId, song.title, song.singer, song.album, song.durationMs.toLong(), song.coverUri), strictLossless())
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                com.music.spotui.extensions.Extensions.AudioPick.Unavailable(com.music.spotui.extensions.SourceFailure.INVALID_RESPONSE)
            }
            main.post {
                val nowLocal = LocalPlayer.active.value
                val nowTrack = if (nowLocal) LocalPlayer.current() else null
                val nowId = if (nowLocal) nowTrack?.let(::streamedTrackId).orEmpty() else trackIdOf(_nowPlaying.value.uri)
                if (sourcePickEpoch.get() != pick || sessionGen.get() != owner || device != _activeDevice.value?.id ||
                    com.music.spotui.cast.CastPlayback.active || nowId != trackId || routing ||
                    (local && nowTrack !== t)) {
                    done(SourceSwitch.SUPERSEDED)
                    return@post
                }
                if (result is com.music.spotui.extensions.Extensions.AudioPick.Unavailable) {
                    done(when (result.reason) {
                        com.music.spotui.extensions.SourceFailure.NO_MATCH -> SourceSwitch.MISSING
                        com.music.spotui.extensions.SourceFailure.STARTING -> SourceSwitch.STARTING
                        com.music.spotui.extensions.SourceFailure.INACTIVE -> SourceSwitch.INACTIVE
                        com.music.spotui.extensions.SourceFailure.COOLDOWN -> SourceSwitch.COOLDOWN
                        com.music.spotui.extensions.SourceFailure.TIMEOUT -> SourceSwitch.TIMEOUT
                        SourceFailure.TEMPORARY, SourceFailure.BUSY -> SourceSwitch.TEMPORARY
                        com.music.spotui.extensions.SourceFailure.UNVERIFIED -> SourceSwitch.UNVERIFIED
                        com.music.spotui.extensions.SourceFailure.SIGN_IN -> SourceSwitch.SIGN_IN
                        com.music.spotui.extensions.SourceFailure.NO_FLAC -> SourceSwitch.NO_FLAC
                        SourceFailure.INVALID_RESPONSE, SourceFailure.STREAM_FAILED -> SourceSwitch.INVALID_RESPONSE
                    })
                    return@post
                }
                val stream = (result as com.music.spotui.extensions.Extensions.AudioPick.Offered).stream
                val policy = com.music.spotui.extensions.LosslessRoutePolicy
                if (!policy.accept(policy.requiresFlac(strictLossless(), id), stream)) {
                    done(SourceSwitch.NO_FLAC)
                    return@post
                }
                ext.setSessionSource(id)
                com.music.spotui.extensions.ExtensionAudio.use(trackId, stream)
                if (nowLocal) { done(if (LocalPlayer.reopen()) SourceSwitch.PREPARING else SourceSwitch.NEXT_SONG); return@post }
                // The engine's list is already in play order. Reusing it avoids another
                // provider lookup, duplicate collapse, or reshuffling during a source change.
                val np = _nowPlaying.value
                val q = _queue.value
                val manual = q.queued.map { it.song }.filter { it.spotifyTrackId.isNotBlank() }
                val later = q.nextUp.map { it.song }.filter { it.spotifyTrackId.isNotBlank() }
                val list = (listOf(song) + manual + later).map(com.music.spotui.extensions.ExtensionAudio::localTrack)
                val ctx = np.contextUri.ifBlank { contextRegistry[np.uri].orEmpty() }
                LocalPlayer.play(list, 0, context = knownContextName(ctx), contextUri = ctx,
                    startMs = getCurrentPosition(), continues = true, paused = !playbackRequested,
                    savedOrder = LocalPlayer.SavedOrder((1..manual.size).toSet(), null))
                done(SourceSwitch.PREPARING)
            }
        }
    }

    /**
     * An extension picked in the player while Spotify had the song [trackId] paused, its answer kept
     * (ExtensionAudio.use): the local player takes it from where Spotify was, with [songs] as its
     * queue (as ExtensionAudio.playList does), paused; nothing plays until the user's play (the page
     * stays paused, the Connect mirror starts only with it). At once, on the main thread: the
     * sources changing next keep the answer of the song the local player is on.
     */
    private fun putPausedOnExtension(trackId: String, songs: List<SongsModel>, done: (SourceSwitch) -> Unit) {
        if (_activeDevice.value != null) { done(SourceSwitch.NEXT_SONG); return }
        val np = _nowPlaying.value
        val picked = songs.first { it.spotifyTrackId == trackId }
        val ctx = np.contextUri.ifBlank { contextRegistry[np.uri].orEmpty() }
        val at = getCurrentPosition()
        app.myspoti.host.android.Logbook.log("audio: ${picked.title} paused, put on the extension at $at ms, still paused")
        val (list, index) = com.music.spotui.extensions.AudioRoute.queue(songs, picked)
        LocalPlayer.play(list.map(com.music.spotui.extensions.ExtensionAudio::localTrack), index, shuffle = isShuffleOn(), context = knownContextName(ctx),
            contextUri = ctx, startMs = at, continues = true, paused = true)
        done(SourceSwitch.PREPARING)
    }

    /**
     * The song an extension streams that Spotify was picked for while it was paused (see
     * [switchSource]): the user's next play plays it on Spotify from where it is, the local player
     * stays on it paused until then. Null: none.
     */
    private var spotifyDue: String? = null

    /** The user's play on the song [spotifyDue] names: Spotify plays it from where it is. False: the local player resumes as usual. */
    private fun playDueOnSpotify(): Boolean {
        val due = spotifyDue.also { spotifyDue = null } ?: return false
        val t = LocalPlayer.current() ?: return false
        val first = com.music.spotui.extensions.Extensions.sourceLine(app.myspoti.extensions.Action.AUDIO_SOURCE).firstOrNull()
        if (!com.music.spotui.extensions.SessionSource.spotifyDue(due, streamedTrackId(t), first)) return false
        if (_activeDevice.value != null || routing || com.music.spotui.cast.CastPlayback.active) return false
        return playLocalOnSpotify(t, LocalPlayer.position(), "picked in the player while paused")
    }

    /**
     * The local queue the extensions played ended with no song radio to go on with: Spotify goes
     * on after its last song [t] ([trackId]) as after a song played alone (its autoplay), from the
     * song's last second; the song it moves on to is asked to the extensions again (backToExtensions).
     */
    fun continueOnSpotify(t: com.music.spotui.data.local.LocalTrack, trackId: String) {
        if (strictLossless() || trackId.isBlank() || com.music.spotui.data.DataSaver.active) return
        app.myspoti.host.android.Logbook.log("local: queue ended, Spotify continues")
        spotifyFallbackId = trackId
        val end = (t.durationMs.takeIf { it > 0 } ?: LocalPlayer.duration()) - END_LEAD_MS
        playSong(buildSpotifyPlayQuery(trackId, t.title, t.artist), contextUri = SPOTIFY_TRACK_PREFIX + trackId,
            positionMs = end.takeIf { it > 0 }, askExtensions = false)
    }

    private const val POSITION_SAVE_MS = 10_000L

    /** How long a song sent to Spotify for want of the extensions may take to start there. */
    private const val FALLBACK_START_MS = TRANSPORT_TIMEOUT_MS + 2_000L
    private const val FALLBACK_LOOK_MS = 500L
    /** How long a resume pulled from another device waits to play here before the extensions are not asked. */
    private const val RESUME_AFTER_PULL_MS = 20_000L
    private const val MAX_FALLBACK_FAILURES = 3

    /** How long before its end the last song is played by Spotify, so its autoplay goes on at once. */
    private const val END_LEAD_MS = 1_000L

    /**
     * The audio-source extensions changed (one installed, turned on, updated or removed, or the
     * order of the sources): [added] gives audio now and did not, [any]: one gives audio. The songs
     * they had nothing for this session are asked again; the answers kept for the songs to come are
     * dropped (asked again in the new order). The local queue asks again for its next song, and the
     * song it stopped on for want of a source; with a new source while Spotify plays, the song after
     * the one playing goes to the extensions (as after a fallback), asked ahead. On the main thread.
     */
    fun audioSourcesChanged(added: List<String>, any: Boolean) {
        spotifyPlayed.clear()
        if (!any) return
        val local = LocalPlayer.active.value
        // The song playing, or the one being asked (a source picked for it in the player), keeps its answer.
        com.music.spotui.extensions.ExtensionAudio.forgetAllBut(if (local) LocalPlayer.current()?.let(LocalPlayer::spotifyIdOf) else routingState.value)
        if (local) { LocalPlayer.sourcesChanged(); return }
        if (added.isEmpty() || _activeDevice.value != null || routing || com.music.spotui.data.DataSaver.active) return
        val id = trackIdOf(_nowPlaying.value.uri).ifBlank { return }
        spotifyFallbackId = id
        val next = _queue.value.let { it.queued + it.nextUp }.map { it.song }.firstOrNull { it.spotifyTrackId.isNotBlank() && it.spotifyTrackId != id }
        app.myspoti.host.android.Logbook.log("audio: ${added.joinToString()} gives audio now: the song after $id goes to the extensions${next?.let { ", ${it.title} asked ahead" } ?: ""}")
        if (next != null) scope.launch { runCatching { com.music.spotui.extensions.ExtensionAudio.warm(listOf(next)) } }
    }

    /** The songs the extensions had nothing for this session: a resume of one goes straight to Spotify. */
    private val spotifyPlayed = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * The song Spotify plays because no extension had it: only that one falls back, the song after
     * it (a next, a previous, the engine moving on) is asked to the extensions again ([backToExtensions]).
     */
    private var spotifyFallbackId: String? = null

    /**
     * The song Spotify plays for want of the extensions while the local player played a queue, the
     * songs that came after it there, and that queue's name: the extensions go on with them
     * ([backToExtensions]) rather than with the engine's list, which has neither the songs the
     * user queued, nor the local order, nor the song radio.
     */
    private var fallbackRest: Triple<String, List<SongsModel>, String>? = null

    /** No new Spotify context or queue mutation: keep the caller's upcoming occurrences in memory. */
    private fun keepFallbackOrder(
        id: String, songs: List<SongsModel>?, picked: SongsModel?, order: List<String>?, name: String, shuffle: Boolean,
    ) {
        val tail = FallbackQueueOrder.after(id, songs.orEmpty(), picked, order, shuffle)
        if (tail.isNotEmpty()) fallbackRest = Triple(id, tail, name)
    }

    /**
     * [target], played after [leftId], asked to the extensions as a pick is, with [songs] (from it
     * on) as the list, when [leftId] is the song Spotify played for want of them. A song they
     * missed lately is not asked: Spotify plays it, and the one after it is asked. [fallback] (on
     * the main thread): they had nothing, the engine goes on. False: the engine goes on as usual.
     * Going [forward] off a song of the local queue, the song after it there is asked, not the engine's.
     */
    private fun backToExtensions(asked: SongsModel, leftId: String, songs: List<SongsModel>, forward: Boolean = true, fallback: () -> Unit): Boolean {
        val target = fallbackRest?.takeIf { forward && it.first == leftId }?.second?.firstOrNull() ?: asked
        val id = target.spotifyTrackId
        val remote = _activeDevice.value != null || routing || LocalPlayer.active.value || com.music.spotui.cast.CastPlayback.active
        // A saved local file is not a Spotify item. Try its own route before checking a Spotify id.
        if (forward && !remote && id.isBlank() && spotifyFallbackId == leftId) {
            fallbackRest?.takeIf { it.first == leftId && it.second.firstOrNull() === target }?.let {
                return advanceFallbackQueue(target, it)
            }
        }
        // A saved successor is an occurrence, even when its Spotify id repeats.
        // This runs only after a real engine transition, never from an ordinary resume.
        if (forward && !remote && canContinueOnSpotify() && spotifyFallbackId == leftId && id == leftId) {
            fallbackRest?.takeIf { it.first == leftId && it.second.firstOrNull() === target }?.let {
                return advanceFallbackQueue(target, it)
            }
        }
        if (!com.music.spotui.extensions.AudioRoute.backFromFallback(spotifyFallbackId, leftId, id,
                strictLossless() || com.music.spotui.extensions.Extensions.hasAudioSource(), remote)) return false
        if (strictLossless() && forward) {
            fallbackRest?.takeIf { it.first == leftId }?.let { saved ->
                return advanceFallbackQueue(target, saved)
            }
        }
        if (!strictLossless() && (id in spotifyPlayed || com.music.spotui.extensions.Extensions.missedLately(id))) {
            spotifyFallbackId = id
            // Spotify plays this one too: the local queue goes on after it.
            fallbackRest = fallbackRest?.takeIf { it.first == leftId }?.let { (_, rest, n) ->
                com.music.spotui.extensions.AudioRoute.resumeList(rest, id)?.let { Triple(id, it.drop(1), n) }
            }
            return false
        }
        app.myspoti.host.android.Logbook.log("audio: back to the extensions for ${target.title}")
        val ctx = _nowPlaying.value.contextUri
        val local = fallbackRest?.takeIf { it.first == leftId }?.let { (_, rest, name) ->
            com.music.spotui.extensions.AudioRoute.resumeList(rest, id)?.let { it to name }
        }
        val name = local?.second ?: knownContextName(ctx)
        val preserved = fallbackLocalQueue?.takeIf { local != null && forward }
            ?.let { snapshot ->
                val at = snapshot.upcoming.indexOfFirst { it.song.spotifyTrackId == id }
                if (at < 0) null else snapshot.copy(current = snapshot.upcoming[at], upcoming = snapshot.upcoming.drop(at + 1))
            }
        val shuffle = local == null && isShuffleOn()
        playThroughExtensions(id, target, name, fallback) { isLatest, shown ->
            if (preserved != null && withContext(Dispatchers.Main) {
                    isLatest() && playSavedLocalQueue(preserved, ctx, name, 0L)
                }) true
            else com.music.spotui.extensions.ExtensionAudio.route(id, local?.first ?: songs, name, shuffle, ctx, isLatest, shown)
        }
        return true
    }

    private fun advanceFallbackQueue(target: SongsModel, saved: Triple<String, List<SongsModel>, String>): Boolean {
        if (fallbackRest !== saved || saved.second.firstOrNull() !== target) return false
        val id = target.spotifyTrackId
        val ctx = _nowPlaying.value.contextUri
        val original = fallbackLocalQueue
        val snapshot = original?.let { queue ->
            val entry = queue.upcoming.firstOrNull()?.takeIf { it.song === target } ?: return@let null
            queue.copy(current = entry, upcoming = queue.upcoming.drop(1))
        }
        // Restore device occurrences from their saved URI. Do not look for Spotify metadata
        // or remove the row from the retained queue if a permission is missing.
        if (snapshot?.current?.source == "device") {
            val originalQueue = checkNotNull(original)
            fun restart() {
                if (fallbackRest !== saved || fallbackLocalQueue !== original) return
                if (playSavedLocalQueue(snapshot, ctx, saved.third, 0L)) {
                    fallbackFailures = 0
                    fallbackRest = null
                    fallbackLocalQueue = null
                    return
                }
                pauseSilently()
                showFlacRecovery(Graph.app.getString(app.myspoti.engine.R.string.playback_recovery_local_unavailable),
                    isCurrent = { fallbackRest === saved && fallbackLocalQueue === original },
                    retry = { restart() }, next = saved.second.getOrNull(1)?.let { successor ->
                        {
                            val tail = Triple(saved.first, saved.second.drop(1), saved.third)
                            fallbackRest = tail
                            fallbackLocalQueue = originalQueue.copy(upcoming = originalQueue.upcoming.drop(1))
                            advanceFallbackQueue(successor, tail)
                            Unit
                        }
                    })
            }
            restart()
            return true
        }
        if (id.isBlank()) return false
        playThroughExtensions(id, target, saved.third, fallback = {
            fallbackLocalQueue = snapshot
            fallbackRest = Triple(id, snapshot?.upcoming?.map { it.song } ?: saved.second.drop(1), saved.third)
            playSong(SPOTIFY_TRACK_PREFIX + id, contextUri = ctx.ifBlank { null }, askExtensions = false,
                fallbackTitle = target.title)
        }) { isLatest, shown ->
            if (snapshot != null && withContext(Dispatchers.Main) { isLatest() && playSavedLocalQueue(snapshot, ctx, saved.third, 0L) }) true
            else com.music.spotui.extensions.ExtensionAudio.route(id, saved.second, saved.third, false, ctx, isLatest, shown)
        }
        return true
    }

    /** [first] then the engine's songs after it, for the extensions' list. */
    private fun upcomingSongs(first: SongsModel): List<SongsModel> {
        val up = _queue.value.let { it.queued + it.nextUp }.map { it.song }.filter { it.spotifyTrackId.isNotBlank() }
        val from = up.indexOfFirst { it.spotifyTrackId == first.spotifyTrackId }
        return listOf(first) + if (from >= 0) up.drop(from + 1) else up.filter { it.spotifyTrackId != first.spotifyTrackId }
    }

    /**
     * A resume of the engine's paused song with an audio-source extension on (after a launch, the
     * mini player, the notification, headphones) is asked there first, from where it was, with
     * the engine's queue after it; Spotify resumes when they have nothing. False: Spotify resumes.
     */
    /** A resume sent to Spotify because another device played: the song and when, until it plays here. */
    @Volatile private var resumeAfterPull: Pair<String, Long>? = null

    private fun resumeThroughExtensions(restoredLocal: Boolean = false): Boolean {
        val np = _nowPlaying.value
        val id = trackIdOf(np.uri)
        val ext = com.music.spotui.extensions.Extensions
        // The session put back at launch was the extensions' (this phone's local player): it goes
        // back to them, the extensions still starting are waited for ([Extensions.audio]), and a
        // device Spotify still lists as active (the page has not caught up yet) does not send it to Spotify.
        // Reported: a play right after a relaunch resumed on Spotify, and the source had to be picked again.
        val why = when {
            !np.uri.startsWith(SPOTIFY_TRACK_PREFIX) || id.isBlank() -> "not a song"
            routing -> "a song is being asked"
            _activeDevice.value != null && !restoredLocal -> "another device plays"
            spotifyFallbackId == id && allowsSpotifyMusic() -> "keep this occurrence on Spotify"
            id in spotifyPlayed && !strictLossless() -> "no extension had it this session"
            !strictLossless() && !ext.hasAudioSource() && !(restoredLocal && ext.audioSourceOn()) -> ext.audioSkipped() ?: "no audio source on"
            else -> null
        }
        if (why != null) {
            if (np.uri.startsWith(SPOTIFY_TRACK_PREFIX)) app.myspoti.host.android.Logbook.log("audio: resume of $id on Spotify: $why")
            // Resumed here while another device played: Spotify brings it to this phone first, and
            // once it plays here the extensions take it on (reported: back from a Connect device,
            // the song stayed on Spotify; the mirror's own rule skips a move Myspoti asked for).
            if (_activeDevice.value != null && !restoredLocal && ext.hasAudioSource()) resumeAfterPull = id to SystemClock.elapsedRealtime()
            return false
        }
        val q = _queue.value
        val songs = (listOfNotNull(q.current) + (q.queued + q.nextUp).map { it.song }).takeIf { l -> l.any { it.spotifyTrackId == id } }
        app.myspoti.host.android.Logbook.log("audio: resume of $id asked to the extensions")
        playSong(np.uri, contextUri = np.contextUri.ifBlank { null }, positionMs = getCurrentPosition(), songs = songs)
        return true
    }

    /**
     * A song picked on another device while the Connect mirror played: asked to the extensions as a
     * pick here is, from where the page is, with the page's queue after it; Spotify plays it when they
     * have nothing. An episode is Spotify's own and already plays there: it is only heard again.
     */
    fun followRemotePlay(item: app.myspoti.api.NowPlaying, contextUri: String?, positionMs: Long) {
        if (strictLossless() && item.uri.startsWith(SPOTIFY_TRACK_PREFIX)) return
        if (!item.uri.startsWith(SPOTIFY_TRACK_PREFIX)) {
            ConnectMirror.stop("${item.uri} picked on another device", pausePage = false)
            LocalPlayer.stop()
            return
        }
        val after = apiQueue?.let { it.queued + it.nextUp }.orEmpty().filter { it.uri.startsWith(SPOTIFY_TRACK_PREFIX) && it.uri != item.uri }
        playSong(item.uri, contextUri = contextUri?.ifBlank { null }, positionMs = positionMs.takeIf { it > 0 },
            songs = listOf(songOf(item)) + after.map(::songOf))
    }

    /**
     * Playback came back to this phone (a transfer from another device, or picked here) after the
     * Connect mirror had handed it away: Spotify plays it here now, heard; the song goes back to the
     * extensions from where it is, as a resume does.
     */
    fun backThroughExtensions() {
        if (LocalPlayer.active.value || routing || !com.music.spotui.data.preferences.ConnectMirrorPref.on) return
        if (api.player.state.value?.isPaused != false) return
        _activeDevice.value = null
        if (resumeThroughExtensions()) app.myspoti.host.android.Logbook.log("mirror: playback back on this phone, the extensions play it again")
    }

    /** The song being resolved, as if it played (paused, loading): screens, notification, lyrics. */
    private fun showRouted(song: SongsModel) {
        val uri = SPOTIFY_TRACK_PREFIX + song.spotifyTrackId
        currentTrackId = song.spotifyTrackId
        durationMs = song.durationMs.toLong()
        val changed = _nowPlaying.value.uri != uri
        if (changed) _nowPlaying.value = NowPlaying(uri = uri, contextName = routingContext)
        // Its real saved state, as for a song Spotify plays: known at once when seen, else asked.
        val liked = likedFor(uri, library[uri] ?: false)
        // Its large cover, as a song Spotify plays shows (the list gave the small one).
        val cover = app.myspoti.host.android.Covers.large(song.coverUri)
        boundState?.let { st ->
            st.likeState.value = liked
            st.updateSongState(cover, song.title, song.singer, false, songIdFor(song.spotifyTrackId, uri), 0, song.album)
        }
        pushNotification(song.copy(coverUri = cover), liked)
        if (changed) refreshCurrentLiked()
        if (com.music.spotui.video.MusicVideoController.inForeground && app.myspoti.power.EnergySettings.state.value.policy.allowBackgroundLookups)
            com.music.spotui.data.api.LyricsApi.prefetch(lyricsTrack(song))
    }

    /** [by]: who asked, for the diagnostic (the app's screens, the media session, an extension...). */
    fun play(by: String = "user") {
        app.myspoti.host.android.Logbook.log("play asked by $by")
        if (by != BY_CALL) callPause.userActed()
        userActed()
        if (routing) return // the song asked for starts by itself
        Haptics.transport(by)
        if (LocalPlayer.active.value) { if (!playDueOnSpotify()) LocalPlayer.resume(); return }
        val wasLocal = restoredLocal
        if (resumeRestoredLocal()) return
        if (resumeThroughExtensions(wasLocal)) return
        // A restored local file that cannot play again (grant gone, permission revoked) must
        // never fall through to resuming whatever Spotify had paused: that is a different song.
        if (wasLocal && _nowPlaying.value.uri.startsWith("local:")) {
            com.music.spotui.ui.feedback.Feedback.show(Graph.app,
                Graph.app.getString(app.myspoti.engine.R.string.local_original_not_opened), long = true)
            return
        }
        if (!allowsSpotifyMusic() && !_nowPlaying.value.uri.startsWith("spotify:episode:")) {
            val song = _queue.value.current
            val uri = _nowPlaying.value.uri
            if (uri.startsWith(SPOTIFY_TRACK_PREFIX)) playSong(uri, songs = listOfNotNull(song), positionMs = getCurrentPosition())
            else showStrictUnavailable()
            return
        }
        // Smart shuffle was turned off while paused: the list's order comes back as it plays on.
        plainOrderDue?.let { if (restorePlainOrder(it)) return }
        // Myspoti's shuffle turned on or off while paused: the song goes on in the list's new order.
        if (AppShuffle.resume()) return
        intendPlaying(); playing = true; positionAt = SystemClock.elapsedRealtime()
        // Loading until the page plays: the clock ran from the tap before, over silence when the
        // resume came late or never (reported on a slow network).
        if (api.player.state.value?.isPaused != false) bufferingState.value = true
        // Tapped on the restored mini player while the Web Player is still loading.
        if (!stateSeen) resumeWhenReady = true
        val uri = _nowPlaying.value.uri
        transport(checkAfter = true) {
            if (allowsSpotifyMusic() || uri.startsWith("spotify:episode:")) api.player.resume()
        }
        jamFollowUp(wantPaused = false)
        // An episode ignored by a plain resume (the page's element stays paused, which is what
        // "the podcast stopped and the play button does nothing" was — B11) is asked for again
        // by its uri, where it was. Music keeps the plain resume: it never showed that.
        if (!uri.startsWith("spotify:episode:")) return
        scope.launch {
            kotlinx.coroutines.delay(EPISODE_RESUME_CHECK_MS)
            if (!playing || LocalPlayer.active.value) return@launch
            val s = api.player.state.value
            if (s?.item?.uri == uri && s.isPaused) {
                Log.i(TAG, "episode resume not taken: playing $uri again (${queueTag()})")
                // In its show: played alone, Spotify goes on with its own autoplay after the episode.
                val ctx = _nowPlaying.value.contextUri.ifBlank { uri }
                runCatching { api.player.play(ctx, trackUri = uri.takeIf { ctx != it }, positionMs = getCurrentPosition()) }
            }
        }
    }

    private const val BY_CALL = "phone call"
    private val callPause = CallPause()
    private var phoneBusy = false

    /** The phone rings or a call ends, on the main thread. ExoPlayer deals with its own audio focus. */
    private fun phoneCall(busy: Boolean) {
        phoneBusy = busy
        if (busy && _activeDevice.value == null && !com.music.spotui.cast.CastPlayback.active && pendingLocalStart()) {
            pause(by = BY_CALL)
            return
        }
        if (LocalPlayer.holdsFocus || MyspotiRuntime.spotify.player.playsElsewhere.value) return
        when (callPause.modeChanged(busy, isPlaying(), SystemClock.elapsedRealtime())) {
            CallPause.Action.PAUSE -> pause(by = BY_CALL)
            CallPause.Action.RESUME -> play(by = BY_CALL)
            CallPause.Action.NONE -> Unit
        }
    }

    /** A held validation or lookup may still start sound, even with no active audio focus. */
    internal fun pendingLocalStart(): Boolean = routingState.value != null ||
        com.music.spotui.ui.feedback.PlaybackRecovery.automaticPending ||
        LocalPlayer.awaitingExtensionRecovery() || preparingDownloads == playbackIntentVersion

    // File checks and media descriptors can take time on a large library. Treat this interval
    // like a pending local lookup, including the unplug and phone-call guards above.
    private var preparingDownloads: Long? = null

    internal fun beginDownloadStart(): Long {
        userActed()
        cancelPendingSourceRoute()
        return playbackIntentVersion.also { preparingDownloads = it }
    }

    internal fun downloadStartCurrent(token: Long) =
        preparingDownloads == token && playbackIntentVersion == token

    internal fun finishDownloadStart(token: Long) {
        if (preparingDownloads == token) preparingDownloads = null
    }

    fun pause(by: String = "user") {
        if (strictLossless() && com.music.spotui.extensions.LosslessRoutePolicy.ignoresRapidLookupToggle(
                routing, by == "user", SystemClock.elapsedRealtime() - routingStartedAt,
            )) return
        if (routing) app.myspoti.host.android.Logbook.log("audio: user cancelled the pending lookup ($by)")
        if (by != BY_CALL) callPause.userActed()
        app.myspoti.host.android.Logbook.log("pause asked by $by")
        userActed()
        Haptics.transport(by); cancelBurst(); pauseSilently()
    }

    /** [send] false: the engine has paused already (the sleep timer's fade). */
    private fun pauseSilently(send: Boolean = true) {
        // Paused is where a session usually ends, and the app is closed from here: the song it
        // was on is recorded now (see [flushListen]).
        flushListen()
        cancelPendingSourceRoute()
        bufferingState.value = false
        if (LocalPlayer.active.value) { LocalPlayer.pause(); return }
        intendPaused()
        positionMs = getCurrentPosition(); positionAt = SystemClock.elapsedRealtime(); playing = false
        if (send) { transport(pullBack = false) { api.player.pause() }; jamFollowUp(wantPaused = true) }
    }

    /**
     * In a Jam this phone controls (the music on the host's device): a play or pause the host has
     * not followed [JAM_FOLLOW_MS] later is sent once more. Reported: "starting the sound from the
     * phone does not work": the first play after joining was answered 202 by Spotify and never
     * reached the host; the next one did.
     */
    private fun jamFollowUp(wantPaused: Boolean) {
        val jam = api.jam.session.value ?: return
        if (jam.isHost || jam.listensHere) return
        scope.launch {
            kotlinx.coroutines.delay(JAM_FOLLOW_MS)
            if ((!wantPaused && !allowsSpotifyMusic()) || playing == wantPaused) return@launch // asked otherwise since
            kotlinx.coroutines.withTimeoutOrNull(RECONCILE_READ_MS) { runCatching { MyspotiRuntime.spotify.player.refresh() } }
            val s = api.player.state.value ?: return@launch
            if (s.isPaused == wantPaused || playing == wantPaused) return@launch
            app.myspoti.host.android.Logbook.log("jam: the host did not ${if (wantPaused) "pause" else "play"} in ${JAM_FOLLOW_MS / 1000} s, sent again")
            transport(pullBack = false) { if (wantPaused) api.player.pause() else api.player.resume() }
        }
    }
    private val JAM_FOLLOW_MS = 3_000L

    fun stop() {
        resetSpotifyRecovery()
        pause(by = "stop")
    }

    /**
     * Next, from any control: the player, the mini player, the notification, headphones, the car,
     * the widget. The song it lands on is shown at once ([showSkipTarget]) and stays shown until the
     * page plays it or the skip fails. Only the in-app buttons showed it before, for [PENDING_MS] at
     * most: on a slow network the skip took longer and the screen went back to the old song
     * (reported: "Next does not move").
     */
    fun next(by: String = "user") {
        sourcePickEpoch.incrementAndGet()
        Log.d(TAG, "next tapped")
        app.myspoti.host.android.Logbook.log("next asked by $by")
        userActed()
        // A skip is the user's: a line under it is cut, and the DJ does not answer a skip with a line.
        if (by == "user" || by == "media session") com.music.spotui.audio.dj.DjHost.userSkipped()
        Haptics.transport(by)
        cancelPendingSourceRoute()
        if (LocalPlayer.active.value) { LocalPlayer.next(); return }
        val retained = fallbackRest?.takeIf { it.first == spotifyFallbackId &&
            (_nowPlaying.value.uri.isBlank() || it.first == trackIdOf(_nowPlaying.value.uri)) }
        val nextFile = retained?.second?.firstOrNull()?.takeIf { it.spotifyTrackId.isBlank() }
        if (retained != null && nextFile != null && _activeDevice.value == null && !adState.value &&
            !com.music.spotui.cast.CastPlayback.active && advanceFallbackQueue(nextFile, retained)) return
        if (strictLossless() && _nowPlaying.value.uri.startsWith(SPOTIFY_TRACK_PREFIX)) {
            val currentId = trackIdOf(_nowPlaying.value.uri)
            val saved = fallbackRest?.takeIf { it.first == currentId }
            val t = saved?.second?.firstOrNull() ?: _queue.value.let { (it.queued + it.nextUp).firstOrNull()?.song }
            if (saved != null && t != null && advanceFallbackQueue(t, saved)) return
            if (t != null && t.spotifyTrackId.isNotBlank()) {
                playSong(SPOTIFY_TRACK_PREFIX + t.spotifyTrackId, songs = upcomingSongs(t))
            } else showStrictUnavailable()
            return
        }
        cancelRepeatOnce("next")
        com.music.spotui.extensions.Extensions.skipAsked("forward")
        // Spotify is refusing licences: every skip asks for one more and makes the limit last
        // (a tester's log: 183 refusals in 8 min of fast skipping, the page then skipping on its
        // own through songs it could not play). Nothing is sent until the limit is over.
        if (MyspotiRuntime.host.licenseLimited()) {
            com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.spotify_limited)
            return
        }
        // Off a song Spotify played for want of an extension: the next one is asked there first.
        if (pendingSkips == 0) _queue.value.let { it.queued + it.nextUp }.firstOrNull()?.song?.let { t ->
            if (backToExtensions(t, trackIdOf(_nowPlaying.value.uri), upcomingSongs(t)) { intendPlaying(); transport(pullBack = false) { api.player.next() } }) return
        }
        intendPlaying()
        tapSeq++
        // The first tap skips at once. Taps that follow it within SKIP_BURST_MS, or within
        // MIN_SKIP_GAP_MS of the last skip sent, become one jump to the song they add up to: a
        // burst of "next" commands left the Web Player out of step (state conflicts, then a
        // player stuck until reloaded), and each song skipped through asks for a licence.
        val now = SystemClock.elapsedRealtime()
        val sinceSent = now - skipSentAt
        if (now - burstAt > SKIP_BURST_MS && sinceSent >= MIN_SKIP_GAP_MS) {
            burstAt = now
            burstUpcoming = apiQueue?.let { it.queued + it.nextUp }.orEmpty()
            burstTaps = 1
            pendingSkips = 0
            skipSentAt = now
            // The next song starts at 0: a previous tapped before Spotify reports must not read
            // the old song's position and restart instead of going back.
            positionMs = 0L
            positionAt = now
            val shown = showSkipTarget()
            // Reported: one skip went two songs on. A song that ends while the skip waits its turn
            // (the device check, a command still running, a slow page) is left by the page on its
            // own, and the skip then left the next song too. The skip is for the song it was
            // tapped on: gone already, it is not sent.
            val tappedOn = api.player.state.value?.item?.uri
            // The device check after the skip, as for a resume: before it, a slow network held
            // every skip for the device list's round trip (up to DEVICES_WAIT_MS).
            transport(waitReady = !stateSeen, checkAfter = true, pullBack = false, done = { ok -> skipDone(shown, ok) }) {
                val now = api.player.state.value?.item?.uri
                if (tappedOn != null && now != null && now != tappedOn) {
                    app.myspoti.host.android.Logbook.log("next not sent: the song it was tapped on had already ended")
                    return@transport
                }
                api.player.next()
            }
            return
        }
        burstAt = now
        // A burst whose first tap was held (it came too soon after the last skip sent, e.g. a
        // previous): its songs are counted from the one playing now, none of its taps sent yet.
        if (burstTaps == 0 || burstUpcoming.isEmpty()) {
            burstUpcoming = apiQueue?.let { it.queued + it.nextUp }.orEmpty()
            burstTaps = 0
        }
        burstTaps++
        pendingSkips++
        showSkipTarget()
        main.removeCallbacks(sendSkips)
        main.postDelayed(sendSkips, maxOf(SKIP_BURST_MS, MIN_SKIP_GAP_MS - sinceSent))
    }

    /** Hands out the tokens of [showSkipTarget]; 0 is never one. */
    private var skipShownSeq = 0
    /** The skip whose song is pending on screen; 0 when the pending song is not a skip's (a pick). */
    private var pendingSkip = 0

    /**
     * Shows the song the taps so far land on, before the page plays it: the song after the one
     * playing at the first tap, or [burstTaps] songs after it. -> the token [skipDone] is told
     * with, 0 when the target is unknown (the page's own states then show where it lands).
     */
    private fun showSkipTarget(): Int {
        val token = ++skipShownSeq
        // Reported (beta.9): each fast tap showed `nowPlaying.next` — the same second song every
        // time, held as pending, so the screen stayed on it for seconds while the page went on to
        // the fifth. A burst shows the song its taps add up to.
        val n = if (burstTaps <= 1) _nowPlaying.value.next
            else burstUpcoming.getOrNull(burstTaps - 1)?.let(::songOf)
        if (n == null) {
            pendingTrackId = null
            pendingItemUri = null
            pendingSkip = 0
            return 0
        }
        markPending(n.spotifyTrackId, holdMs = SKIP_PENDING_MAX_MS)
        pendingSkip = token
        boundState?.updateSongState(n.coverUri, n.title, n.singer, true, n.id, 0, n.album)
        durationMs = n.durationMs.toLong()
        pushNotification(n, false)
        return token
    }

    /**
     * The skip shown as [token] was answered ([ok]): the page now has [SKIP_ANSWERED_MS] to report the
     * song. Not answered (failed, timed out, dropped): the screen goes back at once to what the
     * page really plays, instead of showing a song nothing is going to play. A newer skip or a
     * pick shown since owns the screen, and is left alone.
     */
    private fun skipDone(token: Int, ok: Boolean) {
        if (token == 0 || token != pendingSkip || pendingTrackId == null) return
        if (ok) {
            val now = SystemClock.elapsedRealtime()
            pendingUntil = minOf(pendingUntil, now + SKIP_ANSWERED_MS)
            reconcileAfter(pendingEnded, pendingUntil - now)
            return
        }
        Log.w(TAG, "skip not taken by the page: the screen shows what it plays")
        pendingSkip = 0
        pendingTrackId = null
        pendingItemUri = null
        applyState(api.player.state.value)
    }

    /** When the last skip command left (see [next]). */
    private var skipSentAt = 0L

    /** When the last "next" tap came, the queue as it was at the first one, and the taps since. */
    private var burstAt = 0L
    private var burstUpcoming: List<app.myspoti.api.NowPlaying> = emptyList()
    private var burstTaps = 0
    private var pendingSkips = 0
    private val sendSkips = Runnable {
        if (pendingSkips <= 0) return@Runnable
        pendingSkips = 0
        skipSentAt = SystemClock.elapsedRealtime()
        // The song [burstTaps] after the one playing at the first tap.
        val target = burstUpcoming.getOrNull(burstTaps - 1)
        app.myspoti.host.android.Logbook.log("next taps merged: $burstTaps skips${if (target != null) " in one jump to ${target.name}" else ", sent as a plain next"}")
        val shown = pendingSkip
        transport(waitReady = !stateSeen, checkAfter = true, pullBack = false, done = { ok -> skipDone(shown, ok) }) {
            if (target == null) api.player.next() else api.player.skipTo(target)
        }
        if (target != null) {
            burstTarget = target
            burstContext = _nowPlaying.value.contextUri
            burstSeq++
            verifyTap = tapSeq
            main.removeCallbacks(verifyBurst)
            main.postDelayed(verifyBurst, BURST_VERIFY_MS)
        }
    }

    /*
     * Measured on the test phone: the burst's first "next" is acknowledged by the page, applied
     * a second late, after the jump to the target — the page then lands one song past it (the
     * screen showed the target, the speaker the song after). Where the burst landed is checked,
     * and the target played by name when it is not there.
     */
    private var burstTarget: app.myspoti.api.NowPlaying? = null
    private var burstContext = ""
    private var burstSeq = 0
    private var lastPageUri = ""

    /** Bumped by every user transport action (tap or pick); [verifyBurst] only runs if it did not move since it was scheduled. */
    private var tapSeq = 0
    private var verifyTap = 0
    private const val BURST_VERIFY_MS = 2_500L
    private val verifyBurst = Runnable {
        val t = burstTarget ?: return@Runnable
        burstTarget = null
        val seq = burstSeq
        val tap = verifyTap
        // A newer tap, pick or pause: the user moved on (a reported log: a previous pressed
        // 1 s after the burst was undone by this check, which played the burst's song again).
        if (tap != tapSeq || SystemClock.elapsedRealtime() - burstAt < BURST_VERIFY_MS || !playing) return@Runnable
        if (lastPageUri == t.uri || burstContext.isBlank()) return@Runnable
        Log.d(TAG, "skips landed on $lastPageUri, not ${t.name}: playing it (${queueTag()})")
        app.myspoti.host.android.Logbook.log("skips landed on another song than ${t.name}: it is played by name")
        // In the order it was played in (a sorted list, a smart shuffle), and a song the user
        // queued is not in the list: asking for it there would restart the list.
        if (t.provider == "queue") return@Runnable
        val order = playedOrder?.takeIf { it.first == burstContext }?.second
        transport { if (seq == burstSeq && tap == tapSeq) api.player.play(burstContext, t.uri, order = order) }
    }

    /**
     * The user does something else than "next" (a pick, a pause, a seek, a previous): whatever
     * the burst still had to send or check is dropped, or it would undo that action (reported:
     * a previous after two nexts was overridden by the burst's jump, then by its check).
     */
    private fun cancelBurst() {
        tapSeq++
        pendingSkips = 0
        burstTarget = null
        burstTaps = 0
        burstAt = 0L
        burstUpcoming = emptyList()
        main.removeCallbacks(sendSkips)
        main.removeCallbacks(verifyBurst)
    }

    /** "shuffle=…, next=[…]": the page's shuffle flag and the first upcoming songs, for the play logs. */
    private fun queueTag(): String {
        val up = apiQueue?.let { it.queued + it.nextUp }.orEmpty().take(5).joinToString { it.name.take(30) }
        return "shuffle=${api.player.state.value?.shuffle} next=[$up]"
    }

    fun previous(by: String = "user") {
        sourcePickEpoch.incrementAndGet()
        app.myspoti.host.android.Logbook.log("previous asked by $by")
        userActed()
        if (by == "user" || by == "media session") com.music.spotui.audio.dj.DjHost.userSkipped()
        Haptics.transport(by)
        cancelPendingSourceRoute()
        if (LocalPlayer.active.value) { LocalPlayer.previous(); return }
        if (strictLossless() && _nowPlaying.value.uri.startsWith(SPOTIFY_TRACK_PREFIX)) {
            val t = _nowPlaying.value.prev
            if (t != null) playSong(t.url, songs = listOf(t) + upcomingSongs(_queue.value.current ?: t))
            else showStrictUnavailable()
            return
        }
        cancelRepeatOnce("previous")
        if (getCurrentPosition() <= 3_000) com.music.spotui.extensions.Extensions.skipAsked("backward")
        intendPlaying()
        // A previous counts as -1 in the burst. Skips still waiting to be sent (nexts tapped
        // within SKIP_BURST_MS) just lose one: next, next, previous is one next, and nothing
        // is sent for the previous. Once the burst has left (or there is none), previous is a
        // plain one, and the burst is forgotten so it cannot send or verify anything later.
        if (pendingSkips > 0) {
            pendingSkips--
            burstTaps--
            tapSeq++
            burstAt = SystemClock.elapsedRealtime()
            if (pendingSkips == 0) main.removeCallbacks(sendSkips)
            return
        }
        // Off a song Spotify played for want of an extension (a previous that goes back a song).
        if (getCurrentPosition() <= 3_000) _nowPlaying.value.prev?.let { t ->
            val songs = listOf(t) + upcomingSongs(_queue.value.current ?: t).filter { it.spotifyTrackId != t.spotifyTrackId }
            if (backToExtensions(t, trackIdOf(_nowPlaying.value.uri), songs, forward = false) { intendPlaying(); transport(pullBack = false) { api.player.previous() } }) return
        }
        cancelBurst()
        skipSentAt = SystemClock.elapsedRealtime()
        // Either way the song now starts at 0 (a restart or the one before): without this the old
        // position stays until Spotify reports, and a quick second previous would restart again.
        positionMs = 0L
        positionAt = SystemClock.elapsedRealtime()
        transport(waitReady = !stateSeen, checkAfter = true, pullBack = false) { api.player.previous() }
    }

    /** Tracks shufflePlay plays without a context: the first one, plus up to 49 queued. */
    private const val SHUFFLE_QUEUE_MAX = 50
    /** After pulling playback back, the page needs a moment before it takes commands. */
    private const val PULL_BACK_SETTLE_MS = 600L
    private const val PULL_BACK_WAIT_MS = 6_000L
    private const val DEVICES_WAIT_MS = 2_000L
    private const val DISCOVERY_WAIT_MS = 800L

    /**
     * How long the device list read by [takeBackPlayback] is trusted. Long enough that a burst of
     * taps pays for it once, short enough that a device taking playback in between is noticed.
     */
    private const val DEVICES_FRESH_MS = 10_000L
    /** A transport command waits that long for the page to load before it is dropped. */
    private const val READY_WAIT_MS = 30_000L

    /**
     * Shuffle-play a list: Spotify picks the first track of its own shuffled context. With an
     * audio-source extension on, it is asked first for a random song of the list, which then
     * plays shuffled in the local player.
     */
    fun shufflePlay(songs: List<SongsModel>, askExtensions: Boolean = true) {
        if (songs.isEmpty()) return
        val first = if (askExtensions && (strictLossless() || com.music.spotui.extensions.Extensions.hasAudioSource())) com.music.spotui.extensions.AudioRoute.shufflePick(songs) else null
        if (askExtensions && first == null) com.music.spotui.extensions.Extensions.audioSkipped()?.let {
            app.myspoti.host.android.Logbook.log("audio: $it, Spotify shuffles the list")
        }
        if (first != null) {
            val ctx = contextRegistry[songs.first().url].orEmpty()
            playThroughExtensions(first.spotifyTrackId, first, knownContextName(ctx), {
                if (strictLossless()) {
                    if (ctx.isBlank() && canContinueOnSpotify()) {
                        keepFallbackOrder(first.spotifyTrackId, songs, first, null, knownContextName(ctx), true)
                    }
                    playSong(SPOTIFY_TRACK_PREFIX + first.spotifyTrackId, contextUri = ctx.ifBlank { null }, askExtensions = false)
                } else shufflePlay(songs, askExtensions = false)
            }) { isLatest, _ ->
                com.music.spotui.extensions.ExtensionAudio.playList(songs, first, knownContextName(ctx), true, ctx, isLatest)
            }
            return
        }
        if (!allowsSpotifyMusic()) { showStrictUnavailable(); return }
        routeAsk.incrementAndGet(); routingState.value = null
        LocalPlayer.stop()
        val ctx = contextRegistry[songs.first().url]
        cancelBurst()
        intendPlaying()
        transport {
            if (!allowsSpotifyMusic()) return@transport
            api.player.setShuffle(true)
            Log.d(TAG, "shuffle-playing ${ctx ?: "a shuffled list"}: ${queueTag()}")
            if (ctx == null) {
                // No registered context: play the list in a shuffled order (first
                // track now, the rest queued), not one random song alone. Capped at
                // SHUFFLE_QUEUE_MAX tracks: the queue is the user's Spotify queue,
                // which outlives this list and follows them to every device, so
                // queuing all of Liked Songs would bury whatever they play next.
                val order = songs.shuffled().take(SHUFFLE_QUEUE_MAX)
                api.player.play(order.first().url)
                if (order.size > 1) api.player.addToQueue(order.drop(1).map { it.url })
            } else api.player.play(ctx)
            // A play command may reset the options: make sure shuffle sticks.
            kotlinx.coroutines.delay(1500)
            api.player.setShuffle(true)
        }
    }

    /** The list and the order of the last play that was not a smart shuffle's (null: the list's own). */
    @Volatile private var plainOrder: Pair<String, List<String>?>? = null
    /** The list a smart shuffle is playing as its own mixed order. */
    @Volatile private var smartPlayed: String? = null
    /** Smart shuffle ended on this list while paused: its order comes back at the next play. */
    @Volatile private var plainOrderDue: String? = null

    /** The list and order of the last play, kept for the replays that name a song only. */
    @Volatile private var playedOrder: Pair<String, List<String>?>? = null

    private fun endSmartShuffle(ctx: String) {
        if (smartPlayed != ctx) return
        smartPlayed = null
        if (_nowPlaying.value.contextUri != ctx) return
        if (playing) restorePlainOrder(ctx) else plainOrderDue = ctx
    }

    /** Plays the song now playing again in [ctx] as it was before the smart shuffle, where it is. */
    private fun restorePlainOrder(ctx: String): Boolean {
        plainOrderDue = null
        val uri = _nowPlaying.value.uri
        if (_nowPlaying.value.contextUri != ctx || uri.isBlank() || LocalPlayer.active.value) return false
        val song = if (uri.startsWith("spotify:episode:")) "episode:" + uri.substringAfterLast(':') else uri
        Log.d(TAG, "smart shuffle off: $ctx back in the list's order from ${_nowPlaying.value.uri}")
        playSong(song, contextUri = ctx, order = plainOrder?.takeIf { it.first == ctx }?.second, positionMs = getCurrentPosition())
        return true
    }

    /** Shuffle as the player shows it (Spotify's, or the local queue's). */
    fun isShuffleOn(): Boolean = if (LocalPlayer.active.value) LocalPlayer.shuffled else boundState?.shuffle?.value == true

    fun setShuffle(on: Boolean) {
        if (isShuffleOn() != on) {
            Haptics.toggle(on)
            spotifyQueueEdited()
        }
        // Neither of these has a page state to bring the news to the media session.
        if (LocalPlayer.active.value) LocalPlayer.setShuffle(on)
        else if (!AppShuffle.toggle(on)) { setPageShuffle(on); return }
        pushNotification(null, boundState?.likeState?.value ?: false)
    }

    /**
     * The queue's Reshuffle: the songs after this one dealt again in a new order, shuffle staying
     * on. The local queue shuffles again at once; Spotless's own shuffle deals a new order from the
     * next song; Spotify's shuffle is turned off and on, which makes the page deal again.
     */
    fun reshuffle() {
        Haptics.toggle(true)
        spotifyQueueEdited()
        when {
            LocalPlayer.active.value -> { LocalPlayer.setShuffle(false); LocalPlayer.setShuffle(true) }
            AppShuffle.toggle(true) -> Unit
            else -> { setPageShuffle(false); setPageShuffle(true) }
        }
    }

    /** Spotify's own shuffle, set on the page (Myspoti's, [AppShuffle], keeps it off). */
    internal fun setPageShuffle(on: Boolean) {
        shuffleWanted = on
        shuffleWantedUntil = SystemClock.elapsedRealtime() + SHUFFLE_HOLD_MS
        command { api.player.setShuffle(on) }
    }

    // Reported: shuffle out of step between the list and the player. A state the page sent
    // before it took the tap flipped the button back, and the two screens then disagreed; the
    // value asked for holds until the page reports it (or for SHUFFLE_HOLD_MS).
    @Volatile private var shuffleWanted = false
    /** The repeat mode last tapped, held against the page's older reports like [shuffleWanted]. */
    @Volatile private var repeatWanted = 0
    @Volatile private var repeatWantedUntil = 0L
    @Volatile private var shuffleWantedUntil = 0L
    private const val SHUFFLE_HOLD_MS = 2_500L

    /** 0 = off, 1 = context, 2 = track for good, 3 = track once (see [LocalRepeat]). */
    private val _repeatMode = mutableStateOf(0)
    val repeatMode: State<Int> get() = _repeatMode

    fun setRepeat(on: Boolean) = setRepeatMode(if (on) 1 else 0)

    fun setRepeatMode(mode: Int) {
        if (_repeatMode.value != mode) Haptics.toggle(mode != 0)
        if (LocalPlayer.active.value) { _repeatMode.value = mode; boundState?.repeat?.value = mode != 0; LocalPlayer.setRepeatMode(mode); lastTrackPrefs().edit().putInt("repeat", mode.coerceIn(0, 3)).apply(); return }
        _repeatMode.value = mode
        repeatWanted = LocalRepeat.pageMode(mode)
        repeatWantedUntil = SystemClock.elapsedRealtime() + SHUFFLE_HOLD_MS
        boundState?.repeat?.value = mode != 0
        lastTrackPrefs().edit().putInt("repeat", mode.coerceIn(0, 3)).apply()
        command { api.player.setRepeat(Repeat.entries[LocalRepeat.pageMode(mode)]) }
    }

    /**
     * Reported: the repeat button forgets what it was. The mode is the user's choice, kept from
     * one run of the app to the next (the page always starts with repeat off): shown at once and
     * set again on the first song the page reports.
     */
    private fun restoreRepeat(state: CurrentSongState) {
        val p = lastTrackPrefs()
        if (!p.contains("repeat")) return
        val mode = p.getInt("repeat", 0).coerceIn(0, 3)
        _repeatMode.value = mode
        state.repeat.value = mode != 0
        MyspotiRuntime.spotify.player.restoreRepeat(Repeat.entries[LocalRepeat.pageMode(mode)])
    }

    /** Off, the queue, the song for good, the song once, off. */
    fun cycleRepeat() = setRepeatMode((_repeatMode.value + 1) % 4)

    /** A manual move on a Spotify song cancels repeat once: it was for the song left. */
    private fun cancelRepeatOnce(why: String) {
        if (_repeatMode.value != LocalRepeat.ONCE) return
        app.myspoti.host.android.Logbook.log("repeat once: cancelled ($why), back to off")
        setRepeatMode(LocalRepeat.OFF)
    }

    /** Podcast playback speed (Spotify refuses it on music). */
    fun setSpeed(speed: Double) {
        _speed.value = speed
        command { api.player.setSpeed(speed) }
    }

    private val _speed = mutableStateOf(1.0)
    /** The speed Spotify reports for what plays (podcasts only); 1.0 for music. */
    val speed: State<Double> get() = _speed

    /** Lands within the episode when skipping: Spotify refuses a position past the end. */
    fun skipBy(deltaMs: Long) = skipBy(deltaMs, by = "user")

    private fun skipBy(deltaMs: Long, by: String) {
        Haptics.transport(by)
        val duration = getDuration()
        val target = (getCurrentPosition() + deltaMs).coerceAtLeast(0L)
        seekTo(if (duration > 0) target.coerceAtMost(duration - 1_000L) else target)
    }

    /** "Add to queue" for a podcast episode (its uri, not a track id). */
    fun addEpisodeToQueue(url: String) {
        val id = url.removePrefix("episode:").takeIf { url.startsWith("episode:") } ?: return
        Haptics.confirm()
        command { api.player.addToQueue(listOf("spotify:episode:$id")) }
    }

    /**
     * What plays is a podcast episode: the player shows its own controls (30-second-free
     * skips, speed, no shuffle), not the music ones.
     */
    val isEpisode: Boolean get() = _nowPlaying.value.uri.startsWith("spotify:episode:")

    fun lyricsTrack(s: SongsModel) = com.music.spotui.data.api.LyricsApi.Track(
        trackId = s.spotifyTrackId, title = s.title, artist = s.singer, album = s.album,
        durationMs = s.durationMs.toLong().takeIf { it > 0 } ?: durationMs, coverUrl = s.coverUri,
    )

    /** The lyrics request for what is playing now. */
    fun currentLyricsTrack(): com.music.spotui.data.api.LyricsApi.Track? {
        val st = boundState ?: return null
        val title = st.title.value
        if (title.isBlank()) return null
        return com.music.spotui.data.api.LyricsApi.Track(
            trackId = currentTrackId, title = title, artist = st.singer.value, album = st.album.value,
            durationMs = if (currentTrackId.isBlank() && LocalPlayer.active.value && !routing)
                LocalPlayer.knownLength() ?: LocalPlayer.current()?.durationMs ?: durationMs else durationMs,
            coverUrl = st.coverUri.value,
        )
    }

    /** Save / remove the current track in Liked Songs. */
    fun setLiked(on: Boolean) = setLiked(on, fromUser = true)

    private fun setLiked(on: Boolean, fromUser: Boolean) {
        // A file of the device is not in the Spotify library; a stream or a download is.
        if (LocalPlayer.active.value && !routing && localSpotifyUri(LocalPlayer.current()) == null) {
            app.myspoti.host.android.Logbook.log("library: like not sent, the local song has no Spotify id (${LocalPlayer.current()?.uri?.scheme})")
            return
        }
        val uri = currentLikeUri().ifBlank { if (currentTrackId.isNotBlank()) SPOTIFY_TRACK_PREFIX + currentTrackId else "" }
        if (uri.isBlank()) { boundState?.likeState?.value = on; app.myspoti.host.android.Logbook.log("library: like not sent, no song id"); return }
        setSaved(uri, on, fromUser)
    }

    // ── Library state (Liked Songs, saved albums / playlists, followed artists) ──
    /** What Spotify's library says about each uri seen so far; every screen reads this. */
    val library: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Boolean> =
        androidx.compose.runtime.mutableStateMapOf()

    /** Confirmed by Spotify less than that long ago: not asked for again (see [libraryContains]). */
    private const val SAVED_FRESH_MS = 60_000L

    /** A check of the song shown that got no answer is made once more after this long. */
    private const val LIKE_RETRY_MS = 2_500L

    /** After a check that failed twice, page states do not start another before this long. */
    private const val LIKE_RETRY_AFTER_MS = 30_000L

    /** When Spotify (or the user's own tap) last settled each uri. */
    private val savedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** One request in flight per uri list, so two callers asking share it. */
    private val savedFlights =
        java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<List<Boolean>?>>()
    private val savedFlightLock = kotlinx.coroutines.sync.Mutex()
    /** Why the last request for saved states got no answer (logged by [refreshCurrentLiked]). */
    @Volatile private var savedError = ""

    // The user's last like/unlike wins briefly over states that were already in flight.
    @Volatile private var intentUri = ""
    @Volatile private var intentValue = false
    @Volatile private var intentUntil = 0L

    private fun likedFor(uri: String, reported: Boolean): Boolean =
        if (uri == intentUri && SystemClock.elapsedRealtime() < intentUntil) intentValue else reported

    private fun onLibraryItem(uri: String, saved: Boolean) {
        if (uri == intentUri && SystemClock.elapsedRealtime() < intentUntil && saved != intentValue) return
        library[uri] = saved
        savedAt[uri] = SystemClock.elapsedRealtime()
        if (uri == currentLikeUri()) {
            boundState?.likeState?.value = saved
            pushNotification(null, saved)
        }
        if (!saved && uri.startsWith(SPOTIFY_TRACK_PREFIX)) {
            val id = trackIdOf(uri)
            com.music.spotui.data.api.Api.LikedCache.tracks =
                com.music.spotui.data.api.Api.LikedCache.tracks?.filterNot { it.spotifyTrackId == id }
        }
    }

    // Rows ask for their saved state one by one; ask Spotify in one batch per frame.
    private val wantedSaved = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
    private val flushSaved = Runnable {
        val uris = synchronized(wantedSaved) { wantedSaved.toList().also { wantedSaved.clear() } }
        if (uris.isNotEmpty()) scope.launch { uris.chunked(50).forEach { libraryContains(it) } }
    }

    /** Make sure [uri]'s saved state ends up in [library]. */
    fun requestSaved(uri: String) {
        // An entry older than [SAVED_FRESH_MS] is asked again (it may have changed in another app); [libraryContains] skips the fresh ones.
        if (uri.isBlank() || (library.containsKey(uri) && SystemClock.elapsedRealtime() - (savedAt[uri] ?: 0L) < SAVED_FRESH_MS)) return
        if (wantedSaved.add(uri)) { main.removeCallbacks(flushSaved); main.postDelayed(flushSaved, 32) }
    }

    /** The in-app swipe and button: [next], which shows the song it lands on at once. */
    fun swipeNext() = next()

    /**
     * A seek the page has not shown yet: the song, the position asked for, when it was asked and
     * until when it holds. States of that song from before the seek (the old position) do not move
     * the clock back meanwhile. Reported: the bar dragged to a new place jumped back, the song
     * playing on from where it was — a state still on the old position, taken over the seek.
     */
    @Volatile private var seekUri = ""
    @Volatile private var seekTarget = 0L
    @Volatile private var seekAt = 0L
    @Volatile private var seekUntil = 0L
    private var seekJob: kotlinx.coroutines.Job? = null
    private var seekSeq = 0
    private val seekEnded = Runnable { reconcile() }

    /** [s] is the song a seek was asked on, somewhere it can have got to since. */
    private fun seekLanded(s: PlayerState): Boolean {
        if (s.item?.uri != seekUri) return false
        val at = s.positionAt(System.currentTimeMillis())
        val played = SystemClock.elapsedRealtime() - seekAt
        return at >= seekTarget - SEEK_NEAR_MS && at <= seekTarget + played + SEEK_NEAR_MS
    }

    private fun seekHeld(uri: String) = uri == seekUri && SystemClock.elapsedRealtime() < seekUntil

    fun seekTo(ms: Long) {
        // The old engine still owns the previous recording. A scrub on the unresolved
        // loading row must neither seek that recording nor cancel the new one.
        if (routingState.value != null) return
        userActed() // Any earlier error card or Spotify-start watchdog is now stale.
        if (LocalPlayer.active.value) { LocalPlayer.seekTo(ms); return }
        cancelBurst()
        val now = SystemClock.elapsedRealtime()
        positionMs = ms
        positionAt = now
        seekUri = _nowPlaying.value.uri
        seekTarget = ms
        seekAt = now
        seekUntil = now + SEEK_HOLD_MS
        reconcileAfter(seekEnded, SEEK_HOLD_MS)
        // The newest seek only: a drag that ends while the last one is still on its way replaces it.
        val seq = ++seekSeq
        seekJob?.cancel()
        seekJob = scope.launch {
            try {
                // Sent once more when the page does not show it (busy, a slow network); after that
                // the page's word stands, wherever it is.
                repeat(2) { attempt ->
                    runCatching { kotlinx.coroutines.withTimeoutOrNull(SEEK_SEND_MS) { api.player.seek(ms) } }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Log.w(TAG, "seek failed: ${it.message}") }
                    val landed = kotlinx.coroutines.withTimeoutOrNull(SEEK_CHECK_MS) {
                        api.player.state.first { it != null && (it.item?.uri != seekUri || seekLanded(it)) }
                    }
                    if (landed != null) return@launch
                    Log.w(TAG, "seek to $ms not taken by the page${if (attempt == 0) ": sent again" else ""}")
                }
            } finally {
                if (seq == seekSeq) {
                    seekUntil = 0L
                    main.removeCallbacks(seekEnded)
                    main.post { reconcile() }
                }
            }
        }
    }

    /** What [checkLibrary] found: [saved] of the uris asked about, [asked] the ones that went to Spotify, [failed] when that got no answer. */
    private class LibraryCheck(val saved: Set<String>, val asked: Set<String>, val failed: Boolean)

    /** Which of [uris] are saved in the user's library (Liked Songs / saved albums…). */
    suspend fun libraryContains(uris: List<String>): Set<String> = checkLibrary(uris).saved

    private suspend fun checkLibrary(uris: List<String>): LibraryCheck {
        if (uris.isEmpty()) return LibraryCheck(emptySet(), emptySet(), false)
        val now = SystemClock.elapsedRealtime()
        // A page prefetch and the page opening ask for the same list within a second, and the
        // rows of a list ask again for what the list just confirmed: only what is unknown (or
        // old enough to have changed elsewhere) goes to Spotify.
        val (known, unknown) = uris.partition { library.containsKey(it) && now - (savedAt[it] ?: 0L) < SAVED_FRESH_MS }
        val out = known.filterTo(mutableSetOf()) { library[it] == true }
        if (unknown.isEmpty()) return LibraryCheck(out, emptySet(), false)
        val flags = savedFlags(unknown) ?: return LibraryCheck(out, emptySet(), true)
        val saved = unknown.filterIndexed { i, _ -> flags.getOrNull(i) == true }.toSet()
        main.post {
            for (u in unknown) {
                if (u == intentUri && SystemClock.elapsedRealtime() < intentUntil) continue
                library[u] = u in saved
                savedAt[u] = now
            }
        }
        return LibraryCheck(out + saved, unknown.toSet(), false)
    }

    /** [uris] in one request; two callers asking the same list share that one request. */
    private suspend fun savedFlags(uris: List<String>): List<Boolean>? {
        val key = uris.sorted().joinToString("\n")
        val flight = savedFlightLock.withLock {
            savedFlights[key] ?: scope.async {
                try {
                    api.library.contains(uris)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    savedError = e.message ?: e.javaClass.simpleName
                    null
                }
            }.also { d ->
                savedFlights[key] = d
                d.invokeOnCompletion { savedFlights.remove(key, d) }
            }
        }
        return try {
            flight.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** Bumped at every like / unlike of a track Spotify took: the Liked Songs page refreshes its top. */
    val likedChanges = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Every like / unlike of a track the moment it is tapped (and its undo): track id, liked. */
    val likedTaps = kotlinx.coroutines.flow.MutableSharedFlow<Pair<String, Boolean>>(extraBufferCapacity = 16)

    /** Like / unlike a track by id. */
    fun setTrackSaved(trackId: String, on: Boolean) {
        if (trackId.isBlank()) return
        setSaved(SPOTIFY_TRACK_PREFIX + trackId, on)
    }

    /** Save / remove any item (album, playlist, track, artist, show, episode) in the user's library. */
    fun setSaved(uri: String, on: Boolean) = setSaved(uri, on, fromUser = true)

    private fun setSaved(uri: String, on: Boolean, fromUser: Boolean) {
        if (fromUser && uri.isNotBlank()) Haptics.saved(on)
        if (fromUser && on && uri.startsWith("spotify:artist:")) com.music.spotui.data.PermissionMoments.artistFollowed.tryEmit(Unit)
        intentUri = uri
        intentValue = on
        intentUntil = SystemClock.elapsedRealtime() + 3000
        onLibraryItem(uri, on)
        val track = uri.startsWith(SPOTIFY_TRACK_PREFIX)
        if (track) likedTaps.tryEmit(trackIdOf(uri) to on)
        val write = libraryWrites.incrementAndGet()
        // No connection: the change stays on screen and is sent when the network is back.
        if (!com.music.spotui.data.offline.OfflineStore.isOnline(Graph.app)) {
            com.music.spotui.data.LibraryOutbox.put(uri, on)
            app.myspoti.host.android.Logbook.log("library: $uri ${if (on) "saved" else "removed"} kept for later (offline${if (com.music.spotui.data.DataSaver.active) ", data saver" else ""})")
            // Sent as soon as Spotify answers (put asks for it), not only when Android reports a
            // network coming up: a network already there (or the data saver turned off) never reports one.
            return
        }
        // An artist unfollowed, an album or a show removed: out of the Library's list at once.
        // Spotify's list (libraryV3) trails the write by seconds, so the artist stayed there and a
        // reload brought it back, as if the button did nothing (reported); playlists already did this.
        val listEdit = if (!track && !on) com.music.spotui.data.api.LibraryEdits.Remove(uri).also(com.music.spotui.data.api.LibraryEdits::begin) else null
        if (!track && on) com.music.spotui.data.api.LibraryEdits.dropRemovals(uri)
        scope.launch {
            // One write at a time; a refused one is undone on screen if no newer tap replaced it.
            libraryLock.withLock {
                runCatching { writeLibrary(uri, on) }.onSuccess {
                    app.myspoti.host.android.Logbook.log("library: $uri ${if (on) "saved" else "removed"} on Spotify")
                    if (track) likedChanges.value++
                    listEdit?.let(com.music.spotui.data.api.LibraryEdits::confirm)
                    // Followed or saved: the Library reads its list again once Spotify has it.
                    if (!track && on) com.music.spotui.data.api.LibraryEdits.reloadSoon()
                }.onFailure {
                    listEdit?.let(com.music.spotui.data.api.LibraryEdits::cancel)
                    Log.w(TAG, "library change failed: ${it.message}")
                    app.myspoti.host.android.Logbook.log("library: $uri change failed: ${it.javaClass.simpleName} ${it.message}")
                    // The connection went while it was sent: kept for later, like an offline tap.
                    if (it is java.io.IOException && !com.music.spotui.data.offline.OfflineStore.isOnline(Graph.app)) {
                        com.music.spotui.data.LibraryOutbox.put(uri, on)
                        return@withLock
                    }
                    if (write == libraryWrites.get()) {
                        intentUntil = 0
                        onLibraryItem(uri, !on)
                        if (track) likedTaps.tryEmit(trackIdOf(uri) to !on)
                        com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.library_change_failed)
                    }
                }
            }
        }
    }
    private val libraryLock = kotlinx.coroutines.sync.Mutex()
    private val libraryWrites = java.util.concurrent.atomic.AtomicInteger()

    private suspend fun writeLibrary(uri: String, on: Boolean) {
        if (uri.startsWith("spotify:playlist:")) {
            if (on) api.playlists.follow(uri) else api.playlists.unfollow(uri)
        } else {
            if (on) api.library.add(listOf(uri)) else api.library.remove(listOf(uri))
        }
    }

    /** The library changes made offline ([com.music.spotui.data.LibraryOutbox]), sent once Spotify is reachable. */
    fun startLibraryOutbox(context: Context) {
        com.music.spotui.data.LibraryOutbox.init(context, scope,
            sender = { uri, on -> libraryLock.withLock { writeLibrary(uri, on) }; if (uri.startsWith(SPOTIFY_TRACK_PREFIX)) likedChanges.value++ },
            // The engine is started after the app's graph: wait for it, then for Spotify to answer,
            // then for the session's account (unknown after a session lost: it may be another one).
            ready = { awaitEngine(); api.ready.first { it }; com.music.spotui.data.api.ProfileCache.awaitId(context, ACCOUNT_WAIT_MS) },
            account = { com.music.spotui.data.api.ProfileCache.id },
            onAvailable = { scope.launch { kotlinx.coroutines.delay(3_000); com.music.spotui.data.LibraryOutbox.request() } },
        )
        // The Web Player ready again (a reload, a new sign-in): what waits is sent (nothing is asked when nothing waits),
        // once the session's account is read: after a session lost, what waits for it is told from what is not its own.
        scope.launch {
            awaitEngine()
            api.ready.collect { if (it) { com.music.spotui.data.api.ProfileCache.awaitId(context, ACCOUNT_WAIT_MS); com.music.spotui.data.LibraryOutbox.request() } }
        }
    }

    private suspend fun awaitEngine() { while (!MyspotiRuntime.isStarted) kotlinx.coroutines.delay(1_000) }

    /** The library changes kept for later wait that long for the account's id (see ProfileCache.awaitId). */
    private const val ACCOUNT_WAIT_MS = 10_000L

    // ── Spotify Connect ──
    data class ConnectDevice(val id: String, val name: String, val type: String, val isSelf: Boolean, val isActive: Boolean)

    private val _activeDevice = mutableStateOf<ConnectDevice?>(null)
    /** The device currently playing, when known and not this one. */
    val activeDevice: State<ConnectDevice?> get() = _activeDevice

    private fun refreshDevice() {
        scope.launch {
            runCatching { api.devices.refresh() }
            val active = api.devices.devices.value.firstOrNull { it.active }
            _activeDevice.value = active?.takeIf { !it.local }?.let { ConnectDevice(it.id, it.name, it.type, false, true) }
            // A negative volume is a device with a fixed one (Web Player: disable_volume): not 0 %.
            // Nor the 0 of a device muted for an ad (RemoteAdMute): the bar keeps the user's level.
            active?.volume?.takeIf { it >= 0 }?.let { if (SystemClock.elapsedRealtime() > volumeHoldUntil && !com.music.spotui.connect.RemoteAdMute.muting) { _remoteVolume.intValue = (it * 100).toInt().coerceIn(0, 100); remoteVolumeOf = active.id } }
            PlaybackService.setPlaybackDevice(_activeDevice.value != null, remoteVolume)
        }
    }

    /** Devices of the account, this phone first. */
    suspend fun devices(): List<ConnectDevice> {
        // What the Web Player's own picker does when it opens: it asks Spotify to look for devices
        // again. The answer is not known (no device test yet); bounded, and a page without it is fine.
        kotlinx.coroutines.withTimeoutOrNull(DISCOVERY_WAIT_MS) { runCatching { MyspotiRuntime.spotify.raw.service("ConnectDiscoveryAPI", "startActiveDiscovery") } }
        runCatching { api.devices.refresh() }
        val list = api.devices.devices.value.map { ConnectDevice(it.id, it.name, it.type, it.local, it.active) }
            .sortedWith(compareByDescending<ConnectDevice> { it.isSelf }.thenBy { it.name })
        _activeDevice.value = list.firstOrNull { it.isActive && !it.isSelf }
        // Kinds only (no names or ids): a report that says "no speaker" shows whether Spotify listed one.
        app.myspoti.host.android.Logbook.log("connect: picker lists ${list.size} devices (${list.joinToString { it.type.lowercase() }})")
        return list
    }

    /**
     * The other device picked in Myspoti to play on; null: this phone. Kept over a restart of the
     * app (a day at most): forgotten, the first skip after the app came back took the device for one
     * that took playback by itself and pulled the music back to the phone (B12, reported: "I skip a
     * song and the audio starts playing through the phone").
     */
    private var chosenRemote: String?
        get() {
            if (!chosenLoaded) {
                chosenLoaded = true
                chosen = runCatching {
                    val p = chosenPrefs()
                    p.getString("device", null)?.takeIf { System.currentTimeMillis() - p.getLong("at", 0L) < CHOSEN_KEEP_MS }
                }.getOrNull()
            }
            return chosen
        }
        set(value) {
            chosenLoaded = true
            chosen = value
            runCatching { chosenPrefs().edit().putString("device", value).putLong("at", System.currentTimeMillis()).apply() }
        }
    @Volatile private var chosen: String? = null
    @Volatile private var chosenLoaded = false
    private fun chosenPrefs() = Graph.app.getSharedPreferences("myspoti_connect_choice", Context.MODE_PRIVATE)
    private const val CHOSEN_KEEP_MS = 24 * 3600_000L
    /** [chosenRemote], read by RemoteAdMute (only that device's ads are muted). */
    val chosenRemoteId: String? get() = chosenRemote

    /**
     * Another device took playback without being picked here (the Spotify app opened on the
     * same account, for instance): Myspoti's play, skip and previous then drove that device,
     * where a free account's commands are refused. The music comes back to this phone first.
     */
    /** When [takeBackPlayback] last read the device list; 0 = never read (read it now). */
    @Volatile private var devicesFreshUntil = 0L

    private suspend fun takeBackPlayback() {
        // The device list as Spotify has it now: the one kept here is only refreshed on a song
        // change, and after a cold start it does not know a device that took playback before.
        // But this used to run on EVERY tap, i.e. a server round trip before the song was even
        // asked for: measured 963 ms from tap to sound against 554 ms for a skip, which takes the
        // same playback path without this call. The list is read again only once the entry is
        // older than [DEVICES_FRESH_MS] — a takeover within those seconds is still caught by the
        // play check (the page does not move, the play is sent again) and by the next read.
        // Measured (15/10 run): this refresh answers from the page's cache in 8-36 ms, so it is not
        // what makes a tap slower than a skip (963 vs 554 ms then) — keeping it unconditional keeps
        // "a device that took playback is pulled back at once" (beta.7 behaviour). The timing stays
        // in the log because the day it becomes slow, that line says so.
        devicesFreshUntil = 0L
        val started = System.currentTimeMillis()
        kotlinx.coroutines.withTimeoutOrNull(DEVICES_WAIT_MS) { runCatching { api.devices.refresh() } }
        Log.i(TAG, "device list read in ${System.currentTimeMillis() - started} ms")
        val active = api.devices.devices.value.firstOrNull { it.active }
        _activeDevice.value = active?.takeIf { !it.local }?.let { ConnectDevice(it.id, it.name, it.type, false, true) }
        val remote = _activeDevice.value ?: return
        if (remote.id == chosenRemote) return
        // A Jam joined here: the music plays on the host's device and the commands go to it (Connect,
        // to the session's device): pulling it back took the host's playback away and broke the Jam.
        // (The Jam is read again first when none is known: after a restart the app has not read it yet.)
        if (api.jam.session.value == null) kotlinx.coroutines.withTimeoutOrNull(1_500) { runCatching { api.jam.refresh() } }
        if (remote.id.startsWith("social-connect") || api.jam.session.value?.isHost == false) {
            Log.i(TAG, "playback on ${remote.name} in a Jam: left there")
            return
        }
        Log.i(TAG, "playback taken by ${remote.name}: pulled back here")
        // A pull-back can land on this phone at 0:00 (reported: "sometimes on Connect the sound
        // starts over"). The position is remembered across the pull and restored only when the same
        // item really rolled back — a new play right after this call asks for its own position.
        val before = api.player.state.value?.let { s -> s.item?.uri?.let { uri -> uri to s.positionAt(System.currentTimeMillis()) } }
        // Bounded: a transfer from a device that went away can leave the page's promise
        // pending for ever, and every later command waiting behind it.
        val pulled = kotlinx.coroutines.withTimeoutOrNull(PULL_BACK_WAIT_MS) { runCatching { api.devices.pullHere() } }
        // Whatever happened, the list just changed under us: read it again next time.
        devicesFreshUntil = 0L
        if (pulled?.isSuccess != true) Log.w(TAG, "pull here failed: ${pulled?.exceptionOrNull()?.message ?: "no answer"}")
        // No answer: the page's Connect layer waits on that device and would hold every later
        // command. A new page claims playback for itself at the first command.
        if (pulled == null) {
            Log.w(TAG, "pull here hangs: player page reloaded")
            app.myspoti.host.android.Logbook.log("pull here hangs (no answer in ${PULL_BACK_WAIT_MS / 1000} s): player page reloaded")
            MyspotiRuntime.spotify.player.reloadPage()
        }
        _activeDevice.value = null
        PlaybackService.setPlaybackDevice(false, remoteVolume)
        kotlinx.coroutines.delay(PULL_BACK_SETTLE_MS)
        // Same item but an earlier position: the page restarted it. Put the listener back where they
        // were. Anything else (a different item, a position that did not move back) is left alone.
        before?.let { (uri, pos) ->
            val now = api.player.state.value
            val at = now?.positionAt(System.currentTimeMillis()) ?: return@let
            if (now.item?.uri == uri && pos > 3_000 && at < pos - 3_000) {
                Log.i(TAG, "playback came back at $at ms on the same item: back to $pos ms")
                runCatching { api.player.seek(pos) }
            } else {
                Log.i(TAG, "playback came back at $at ms (item ${now.item?.uri})")
            }
        }
    }

    /** Move playback to [device] (Spotify Connect transfer). */
    fun transferTo(device: ConnectDevice) {
        if (!allowsSpotifyMusic() && !_nowPlaying.value.uri.startsWith("spotify:episode:")) {
            showStrictUnavailable()
            return
        }
        sourcePickEpoch.incrementAndGet()
        cancelPendingSourceRoute()
        transportGen.incrementAndGet()
        Haptics.confirm()
        resetSpotifyRecovery()
        chosenRemote = if (device.isSelf) null else device.id
        _activeDevice.value = if (device.isSelf) null else device
        // A downloaded or streamed song plays in Myspoti's own player, which no other device can
        // reach: the device gets the same Spotify song, list and place, played by Spotify.
        val trackId = currentTrackId
        if (!device.isSelf && LocalPlayer.active.value && trackId.isNotBlank()) {
            val track = SPOTIFY_TRACK_PREFIX + trackId
            val context = LocalPlayer.contextUri.ifBlank { track }
            val at = LocalPlayer.position()
            val wasPlaying = LocalPlayer.isPlaying()
            Log.i(TAG, "local song to ${device.name}: $track in $context at $at ms")
            ConnectMirror.leaving(device.name)
            LocalPlayer.stop()
            command(onFailure = { transferFailed(device) }) {
                api.devices.transfer(device.id)
                api.player.play(context, trackUri = track.takeIf { it != context }, positionMs = at)
                if (!wasPlaying) api.player.pause()
            }
            return
        }
        command(onFailure = { transferFailed(device) }) { if (device.isSelf) api.devices.pullHere() else api.devices.transfer(device.id) }
    }

    /**
     * A transfer Spotify did not take (no such device any more, a speaker that went to sleep, a
     * refusal): the picker had already shown the device as playing, and the app went on driving a
     * device that plays nothing. Back on this phone, and the person is told.
     */
    private fun transferFailed(device: ConnectDevice) {
        if (device.isSelf || chosenRemote != device.id) return
        chosenRemote = null
        _activeDevice.value = null
        main.post {
            com.music.spotui.ui.feedback.Feedback.show(Graph.app, Graph.app.getString(app.myspoti.engine.R.string.cast_failed, device.name), long = true)
        }
    }

    /** Volume (0..100) of the device that plays, as last reported. State: the player's volume bar follows it. */
    private val _remoteVolume = androidx.compose.runtime.mutableIntStateOf(100)
    val remoteVolume: Int get() = _remoteVolume.intValue
    @Volatile private var volumeHoldUntil = 0L
    /**
     * The device [remoteVolume] is the level of (reported by it, or set by the user while it played);
     * null: the first 100 %, never any device's.
     */
    @Volatile private var remoteVolumeOf: String? = null

    /** [remoteVolume] when it is [deviceId]'s own level, else null (RemoteAdMute never restores a guess). */
    fun knownRemoteVolume(deviceId: String): Int? = remoteVolume.takeIf { remoteVolumeOf == deviceId }

    /**
     * The newest volume asked for, sent one at a time by [volumeSender]. A drag on the player's
     * volume bar asks for dozens of levels a second: sent each in its own command they could
     * reach the device out of order and leave it on an older level.
     */
    private val volumeToSend = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    private val volumeSender by lazy {
        scope.launch {
            volumeToSend.collect { v ->
                if (v != null) runCatching { api.player.setVolume(v * djDuck / 100.0) }.onFailure { Log.w(TAG, "volume failed: ${it.message}") }
            }
        }
    }

    /** Set the volume of the device that plays (volume keys, system slider, the player's volume bar). */
    fun setRemoteVolume(volume: Int) {
        _remoteVolume.intValue = volume.coerceIn(0, 100)
        remoteVolumeOf = _activeDevice.value?.id
        volumeHoldUntil = SystemClock.elapsedRealtime() + 1500
        volumeSender
        // A device muted for an ad is at 0 whatever the bar says: the same level as the last one sent
        // would not go out through [volumeToSend], so it is sent here.
        if (com.music.spotui.connect.RemoteAdMute.userSetVolume()) {
            val v = remoteVolume * djDuck
            scope.launch { runCatching { api.player.setVolume(v / 100.0) } }
        }
        volumeToSend.value = remoteVolume
        PlaybackService.setPlaybackDevice(_activeDevice.value != null, remoteVolume)
    }

    /**
     * The DJ's voice under the music: 1 is the level the user set, less holds the Web Player down
     * for as long as a line lasts (see [com.music.spotui.audio.dj.DjSpeaker]). [remoteVolume] and
     * the volume bar are not touched — only what the page is told — so putting it back to 1 restores
     * exactly the level it had. The page's report of the ducked level is held off as a user change is.
     */
    @Volatile private var djDuck = 1f

    fun setDjDuck(level: Float) {
        djDuck = level.coerceIn(0f, 1f)
        if (LocalPlayer.active.value) return
        volumeHoldUntil = SystemClock.elapsedRealtime() + 1500
        val v = remoteVolume * djDuck
        scope.launch { runCatching { api.player.setVolume(v / 100.0) }.onFailure { Log.w(TAG, "dj volume failed: ${it.message}") } }
    }

    /** The song the DJ introduces after this one (the queue's, whatever plays it), or null at the end. */
    fun nextSongForDj(): SongsModel? =
        if (LocalPlayer.active.value) LocalPlayer.upcoming().firstOrNull()?.second?.let { localSong(it) }
        else _nowPlaying.value.next ?: _queue.value.nextUp.firstOrNull()?.song

    // ── Sleep timer ──
    private val _sleepEndsAt = mutableStateOf<Long?>(null)   // elapsedRealtime, or -1 = end of track
    val sleepEndsAt: State<Long?> get() = _sleepEndsAt
    private val sleepRunnable = Runnable {
        _sleepEndsAt.value = null
        // The fade ends in the pause itself.
        if (sleepFade?.isActive != true) pauseSilently()
    }
    private val sleepFadeRunnable = Runnable { startSleepFade() }
    private var sleepFade: kotlinx.coroutines.Job? = null
    private var sleepTrackId: String? = null

    /** [minutes] null = off, 0 = at the end of the current track. */
    fun setSleepTimer(minutes: Int?) {
        main.removeCallbacks(sleepRunnable)
        main.removeCallbacks(sleepFadeRunnable)
        main.removeCallbacks(endOfTrackWatch)
        sleepFade?.cancel(); sleepFade = null   // a fade under way ends with the volume back, the song going on
        sleepTrackId = null
        when {
            minutes == null -> _sleepEndsAt.value = null
            minutes == 0 -> {
                // Any source (song, episode, local file, repeat one): the uri and the clock.
                sleepTrackId = _nowPlaying.value.uri.ifBlank { currentTrackId }
                _sleepEndsAt.value = -1L
                main.removeCallbacks(endOfTrackWatch); main.post(endOfTrackWatch)
            }
            else -> {
                _sleepEndsAt.value = SystemClock.elapsedRealtime() + minutes * 60_000L
                main.postDelayed(sleepRunnable, minutes * 60_000L)
                main.postDelayed(sleepFadeRunnable, (minutes * 60_000L - SLEEP_FADE_MS).coerceAtLeast(0L))
            }
        }
    }

    /**
     * The last [SLEEP_FADE_MS] of a timed sleep timer: the volume goes down along the ear's curve
     * and the song is paused at the end of the timer, the volume back for the next play. Spotify
     * songs use the pause's own ramp ([app.myspoti.api.Player.pauseSlowly]), the others the player's volume.
     */
    private fun startSleepFade() {
        if (!isPlaying()) return
        sleepFade?.cancel()
        sleepFade = scope.launch {
            if (LocalPlayer.active.value) {
                fadeLocalOut(SLEEP_FADE_MS)
                return@launch
            }
            runCatching { api.player.pauseSlowly(SLEEP_FADE_MS) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            if (playing) { _sleepEndsAt.value = null; pauseSilently(send = false) }
        }
    }

    private suspend fun fadeLocalOut(ms: Long) {
        val cast = com.music.spotui.cast.CastPlayback.active
        val base = if (cast) com.music.spotui.cast.CastPlayback.volume.floatValue else 1f
        fun set(gain: Float) = if (cast) com.music.spotui.cast.CastPlayback.setVolume(base * gain) else LocalPlayer.setGain(gain)
        val startedAt = SystemClock.elapsedRealtime()
        try {
            while (true) {
                if (!isPlaying()) return   // paused meanwhile: only the volume to put back
                val t = ((SystemClock.elapsedRealtime() - startedAt).toFloat() / ms).coerceIn(0f, 1f)
                if (t >= 1f) break
                set(Math.pow(10.0, -2.0 * t).toFloat())   // 1 down to -40 dB
                kotlinx.coroutines.delay(if (cast) 1_000L else 250L)
            }
            _sleepEndsAt.value = null
            pauseSilently()
            kotlinx.coroutines.delay(300)   // the tail of the buffer is not heard at the old level
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) { set(1f) }
        }
    }

    private fun checkEndOfTrackTimer(@Suppress("UNUSED_PARAMETER") newTrackId: String) {
        // Done by [endOfTrackWatch], which pauses before the next item starts.
    }

    /** "End of track": pauses just before the item ends, or as soon as another one plays. */
    private val endOfTrackWatch = object : Runnable {
        override fun run() {
            val t = sleepTrackId ?: return
            val uri = _nowPlaying.value.uri.ifBlank { currentTrackId }
            val duration = getDuration()
            val moved = uri.isNotBlank() && uri != t
            val atEnd = duration > 0 && isPlaying() && getCurrentPosition() >= duration - END_OF_TRACK_MARGIN_MS
            if (moved || atEnd) {
                sleepTrackId = null
                _sleepEndsAt.value = null
                pauseSilently()
                return
            }
            main.postDelayed(this, 250)
        }
    }

    // ── Queue (the API pushes every change) ──

    /** An old occurrence must never be redirected to a different copy of the same recording. */
    private fun findQueueItem(item: QueueItem, q: app.myspoti.api.Queue) =
        matchingOccurrence(q.queued, q.nextUp, item.uri, item.uid, { it.uri }, { it.uid })

    private fun apiItem(item: QueueItem): app.myspoti.api.NowPlaying? =
        apiQueue?.let { findQueueItem(item, it) }

    /**
     * [item] in the page's queue, waited for when the page does not list it yet: an edit made while
     * the page is rebuilt (just after an install or a "player never started" reload, log 04/11
     * 19:10) found no queue and was dropped without a word, the row then going back.
     */
    private suspend fun liveItem(item: QueueItem): app.myspoti.api.NowPlaying? {
        apiItem(item)?.let { return it }
        val q = kotlinx.coroutines.withTimeoutOrNull(QUEUE_READY_MS) {
            api.player.queue.first { q -> q != null && findQueueItem(item, q) != null }
        } ?: return null.also { app.myspoti.host.android.Logbook.log("queue edit: ${item.uri} not in the page's queue, edit dropped") }
        return findQueueItem(item, q)
    }
    private const val QUEUE_READY_MS = 12_000L

    /**
     * Queue edits, one at a time and each after Spotify has shown the one before. Sent together
     * they raced in the Web Player: "move up into the queue" (add + remove) lost its remove and
     * left the song twice, and that copy could then not be moved or taken out (reported).
     */
    private val queueLock = kotlinx.coroutines.sync.Mutex()
    /** A confirmed edit may supersede a pre-handoff snapshot. Never discard it on dispatch. */
    private fun spotifyQueueEdited() {
        if (LocalPlayer.active.value || fallbackRest == null) return
        fallbackRest = null
        fallbackLocalQueue = null
    }

    private fun queueCommand(settled: () -> Unit = {}, block: suspend () -> Boolean) {
        val owner = sessionGen.get()
        val request = playbackIntentVersion
        scope.launch {
            try {
                queueLock.withLock {
                    if (owner != sessionGen.get() || request != playbackIntentVersion || LocalPlayer.active.value) return@withLock
                    val saved = fallbackRest
                    val ok = queueEdit(block) == true
                    if (owner != sessionGen.get() || request != playbackIntentVersion) return@withLock
                    if (ok && fallbackRest === saved) spotifyQueueEdited()
                    if (!ok) showQueueResult(false, next = false)
                }
            } finally {
                settled()
            }
        }
    }

    private suspend fun <T> queueEdit(block: suspend () -> T): T? = try {
        kotlinx.coroutines.withTimeoutOrNull(QUEUE_READY_MS) { block() }
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (_: Exception) {
        Log.w(TAG, "queue change not accepted")
        null
    }

    private const val QUEUE_ECHO_MS = 2_500L

    /** Waits (at most [QUEUE_ECHO_MS]) for Spotify's queue to show [done]; the queue then, or null. */
    private suspend fun awaitQueue(done: (app.myspoti.api.Queue) -> Boolean): app.myspoti.api.Queue? =
        kotlinx.coroutines.withTimeoutOrNull(QUEUE_ECHO_MS) { api.player.queue.first { it != null && done(it) } }

    /** "Play next": first in the queue, right after the current track. */
    fun playNext(trackId: String) = queueTrack(trackId, next = true)
    fun addToQueue(trackId: String, onAccepted: ((() -> Unit)?) -> Unit = { showQueueResult(true, next = false) }) =
        queueTrack(trackId, next = false, onAccepted = onAccepted)

    private fun queueTrack(trackId: String, next: Boolean, onAccepted: ((() -> Unit)?) -> Unit = { showQueueResult(true, next) }) {
        if (trackId.isBlank()) return
        val owner = sessionGen.get()
        val request = playbackIntentVersion
        val route = routeAsk.get()
        val local = LocalPlayer.active.value
        val localOwner = if (local) LocalPlayer.identityOfQueue() else null
        val current = {
            owner == sessionGen.get() && request == playbackIntentVersion && route == routeAsk.get() &&
                local == LocalPlayer.active.value && (!local || LocalPlayer.identityOfQueue() === localOwner)
        }
        scope.launch {
            queueLock.withLock {
                if (!current()) return@withLock
                if (local) {
                    var undo: (() -> Unit)? = null
                    val ok = queueEdit {
                        com.music.spotui.extensions.ExtensionAudio.enqueue(trackId, next,
                            isLatest = current, onAccepted = { undo = it })
                    } == true
                    if (current()) {
                        if (ok) onAccepted(undo)
                        else com.music.spotui.ui.feedback.Feedback.show(Graph.app, app.myspoti.engine.R.string.local_queue_item_unavailable)
                    }
                } else {
                    val inserted = confirmSpotifyInsertion(listOf(SPOTIFY_TRACK_PREFIX + trackId), next, current)
                    if (!current()) return@withLock
                    if (inserted == null) showQueueResult(false, next)
                    else {
                        val row = inserted.single()
                        val undo = row.uid?.takeIf(String::isNotBlank)?.let { uid ->
                            val item = QueueItem(songOf(row), row.uri, uid, row.provider.orEmpty())
                            val remove: () -> Unit = { removeFromQueue(item) }
                            remove
                        }
                        onAccepted(undo)
                    }
                }
            }
        }
    }

    private fun showQueueResult(ok: Boolean, next: Boolean) {
        if (ok) Haptics.confirm()
        com.music.spotui.ui.feedback.Feedback.show(Graph.app,
            if (!ok) app.myspoti.engine.R.string.playback_recovery_queue_unconfirmed
            else if (next) app.myspoti.engine.R.string.playback_recovery_queue_next
            else app.myspoti.engine.R.string.snackbar_added_to_queue,
            if (ok) com.music.spotui.ui.feedback.Feedback.Kind.SUCCESS else com.music.spotui.ui.feedback.Feedback.Kind.ERROR)
    }

    /** Caller owns queueLock. No blind resend if the first command was accepted but the echo was lost. */
    private suspend fun confirmSpotifyInsertion(
        uris: List<String>, next: Boolean, current: () -> Boolean,
    ): List<app.myspoti.api.NowPlaying>? = queueEdit edit@{
        val before = api.player.queue.value ?: awaitQueue { true } ?: return@edit null
        if (!current()) return@edit null
        val saved = fallbackRest
        val previous = before.queued.map { QueueEditReceipt.Row(it.uri, it.uid) }
        if (next) api.player.playNext(uris) else api.player.addToQueue(uris)
        fun range(q: app.myspoti.api.Queue) =
            if (q.current?.uri == before.current?.uri && q.current?.uid == before.current?.uid)
                QueueEditReceipt.insertion(previous, q.queued.map { QueueEditReceipt.Row(it.uri, it.uid) }, uris, next)
            else null
        val echo = awaitQueue { range(it) != null } ?: return@edit null
        if (!current()) return@edit null
        val inserted = echo.queued.slice(range(echo) ?: return@edit null)
        if (saved != null && fallbackRest === saved) {
            // Preserve the local tail, including repeated occurrences and device files
            // the Spotify queue cannot represent. Only add rows proven by the echo.
            val queue = fallbackLocalQueue
            val additions = inserted.map { row ->
                LastSession.QueueEntry("played-backup-${java.util.UUID.randomUUID()}", songOf(row), "extension", true)
            }
            val index = if (next) 0 else queue?.upcoming?.takeWhile { it.manual }?.size ?: saved.second.size
            val updated = queue?.upcoming?.let { rows -> rows.take(index) + additions + rows.drop(index) }
            fallbackLocalQueue = queue?.copy(upcoming = updated.orEmpty())
            val tail = updated?.map { it.song } ?: (saved.second.take(index) + additions.map { it.song } + saved.second.drop(index))
            val revision = Triple(saved.first, tail, saved.third)
            fallbackRest = revision
            fallbackPlaybackSample = fallbackPlaybackSample?.takeIf { it.first === saved }?.let { revision to it.second }
        }
        inserted
    }

    /** Songs per call of Spotify's queue: a whole playlist in one call is a long wait for the page. */
    private const val QUEUE_BATCH = 100

    /**
     * "Play next" / "Add to queue" for a whole list, in the list's order; [done] is told how many
     * songs joined a queue (on the main thread). Every song goes where its single-song action
     * would send it: while the local player plays, a device file, a download or an extension's song
     * joins the local queue and unavailable rows aren't counted; otherwise Spotify's queue takes
     * streamable tracks and episodes. Nothing gets added to a hidden queue.
     */
    fun queueSongs(songs: List<SongsModel>, next: Boolean, done: (Int) -> Unit) {
        Haptics.confirm()
        scope.launch {
            val local = LocalPlayer.active.value
            val localOwner = if (local) LocalPlayer.identityOfQueue() else null
            val owner = sessionGen.get()
            val request = playbackIntentVersion
            val route = routeAsk.get()
            val rows = songs.filter { it.playable && !it.isUnmatchedLocal }
            val files = if (local && rows.any { it.isDeviceFile })
                runCatching { com.music.spotui.data.local.LocalMusic.tracks(Graph.app) }.getOrDefault(emptyList()).associateBy { com.music.spotui.data.local.LocalFileMatch.key(it) }
            else emptyMap()
            val toLocal = ArrayList<com.music.spotui.data.local.LocalTrack>()
            val toSpotify = ArrayList<String>()
            for (s in rows) {
                val uri = when {
                    s.isDeviceFile -> { if (local) files[s.url]?.let { toLocal += it }; continue }
                    s.url.startsWith("episode:") -> "spotify:episode:" + s.url.removePrefix("episode:")
                    s.spotifyTrackId.isNotBlank() -> SPOTIFY_TRACK_PREFIX + s.spotifyTrackId
                    else -> continue
                }
                val own = if (local && !s.url.startsWith("episode:")) com.music.spotui.extensions.ExtensionAudio.queueTrack(s) else null
                if (own != null) toLocal += own
                else if (!local) toSpotify += uri
            }
            val current = { owner == sessionGen.get() && request == playbackIntentVersion &&
                route == routeAsk.get() && local == LocalPlayer.active.value &&
                (!local || LocalPlayer.identityOfQueue() === localOwner) }
            val count = queueLock.withLock {
                if (!current()) return@withLock 0
                if (local) return@withLock LocalPlayer.enqueueAll(toLocal, next)
                val batches = toSpotify.chunked(QUEUE_BATCH).let { if (next) it.asReversed() else it }
                var accepted = 0
                for (batch in batches) {
                    val inserted = confirmSpotifyInsertion(batch, next, current) ?: break
                    accepted += inserted.size
                }
                accepted
            }
            withContext(Dispatchers.Main) { if (current()) done(count) }
        }
    }

    fun skipTo(item: QueueItem) {
        sourcePickEpoch.incrementAndGet()
        cancelPendingSourceRoute()
        // Resolve a dragged row by its stable occurrence, not the old index.
        if (item.provider == LOCAL) { localIndex(item)?.let(LocalPlayer::skipTo); return }
        if (strictLossless() && item.uri.startsWith(SPOTIFY_TRACK_PREFIX)) {
            playSong(item.uri, songs = upcomingSongs(item.song)); return
        }
        val target = apiItem(item) ?: return
        cancelBurst()
        playedByHand = item.uri
        val id = trackIdOf(item.uri)
        if (id.isNotBlank()) markPending(id)
        boundState?.updateSongState(item.song.coverUri, item.song.title, item.song.singer, true, item.song.id, 0, item.song.album)
        durationMs = item.song.durationMs.toLong()
        pushNotification(item.song, false)
        transport(waitReady = !stateSeen) { api.player.skipTo(target) }
    }

    /** "Clear queue": drops the tracks the user queued (not the context's next ones). */
    fun clearQueue() {
        if (LocalPlayer.active.value) { LocalPlayer.clearQueued(); return }
        queueCommand {
            api.player.clearQueue()
            awaitQueue { it.queued.isEmpty() } != null
        }
    }

    /** A stale swipe must never target another occurrence of the same recording. */
    private fun localIndex(item: QueueItem): Int? = LocalPlayer.upcoming().firstOrNull { (_, t) ->
        queueIds[t] == item.uid && "local:${t.id}" == item.uri
    }?.first

    internal fun removeLocalForUndo(item: QueueItem): (() -> Unit)? =
        localIndex(item)?.let(LocalPlayer::removeForUndo)

    /**
     * Queue moves sent to Spotify and not done yet. Spotify shows a move late and in steps (the song
     * out of one part, queued at the end, then placed), and showing them took the song back to where
     * it was before it reached the place it was dropped at. So while a move is under way its reports
     * are held and the order the user dropped ([showQueueOrder]) stays; the last move to finish shows
     * the queue as Spotify has it then, and for [STALE_MS] after, a late report of an order from
     * before the moves is ignored.
     */
    private val queueMovesInFlight = java.util.concurrent.atomic.AtomicInteger()
    private val staleOrders = java.util.Collections.synchronizedSet(HashSet<Pair<List<String>, List<String>>>())
    @Volatile private var staleUntil = 0L
    private const val STALE_MS = 1_500L

    private fun order(q: app.myspoti.api.Queue) = q.queued.map { it.uri } to q.nextUp.map { it.uri }

    /** Shows [queued] / [nextUp] at once: the order a drop made, kept while the move that makes it so runs. */
    fun showQueueOrder(queued: List<QueueItem>, nextUp: List<QueueItem>) {
        if (LocalPlayer.active.value) return
        val shown = _queue.value
        if (shown.queued == queued && shown.nextUp == nextUp) return
        if (queueMovesInFlight.get() == 0) staleOrders.clear()
        staleOrders += shown.queued.map { it.uri } to shown.nextUp.map { it.uri }
        _queue.value = shown.copy(queued = queued, nextUp = nextUp)
    }

    /** A move of a Spotify queue row, run as [queueCommand]; see [queueMovesInFlight]. */
    private fun queueMove(block: suspend () -> Boolean) {
        queueMovesInFlight.incrementAndGet()
        queueCommand(settled = {
            if (queueMovesInFlight.decrementAndGet() == 0) {
                staleUntil = SystemClock.elapsedRealtime() + STALE_MS
                api.player.queue.value?.let { staleOrders -= order(it) }
                main.post { if (acceptsSessionUpdates()) applyQueue(api.player.queue.value ?: apiQueue) }
            }
        }, block = block)
    }

    /** Confirm the exact moved occurrence, not an earlier copy of the same recording. */
    private fun placed(q: app.myspoti.api.Queue, moved: app.myspoti.api.NowPlaying,
        target: app.myspoti.api.NowPlaying, after: Boolean): Boolean {
        val all = q.queued + q.nextUp
        fun index(part: List<app.myspoti.api.NowPlaying>, item: app.myspoti.api.NowPlaying): Int {
            val uid = item.uid
            if (uid.isNullOrBlank() && all.count { it.uri == item.uri } != 1) return -1
            return part.indexOfFirst { it.uri == item.uri && (uid.isNullOrBlank() || it.uid == uid) }
        }
        return listOf(q.queued, q.nextUp).any { part ->
            val i = index(part, moved)
            val at = index(part, target)
            i >= 0 && at >= 0 && i == (if (after) at + 1 else at - 1)
        }
    }

    /** Move [item] just before / after [target]; a Spotify row stays in its section (see [moveIntoQueue]), a local one goes into [target]'s. */
    fun reorder(item: QueueItem, target: QueueItem, after: Boolean) {
        if (item.provider == LOCAL) {
            val from = localIndex(item) ?: return
            val t = localIndex(target) ?: return
            LocalPlayer.moveBeside(from, t, after)
            return
        }
        // Read when the edit runs, after the ones before it: never a row id that has gone stale.
        queueMove {
            val a = liveItem(item) ?: return@queueMove false
            val b = liveItem(target) ?: return@queueMove false
            api.player.moveInQueue(a, b, after)
            // Done once Spotify shows it in place, not at its first report: that one may still be of the old order.
            awaitQueue { placed(it, a, b, after) } != null
        }
    }

    /** Move a "next up" track into the queue, right after the current one. */
    fun moveToQueueFront(item: QueueItem) = moveIntoQueue(item, null, after = false)

    /**
     * A "next up" track moved up into the queue, before / after [target] (a queued row; null: first).
     * As the official app: out of "next up" first, then queued — in that order and one after the
     * other (both at once left it in both places), then placed where it was dropped.
     */
    fun moveIntoQueue(item: QueueItem, target: QueueItem?, after: Boolean) {
        if (item.provider == LOCAL) {
            val from = localIndex(item) ?: return
            LocalPlayer.moveIntoQueue(from, target?.let { localIndex(it) ?: return }, after)
            return
        }
        queueMove {
            val a = liveItem(item) ?: return@queueMove false
            val first = apiQueue?.queued?.firstOrNull()
            if (a.uid.isNullOrBlank()) return@queueMove false
            api.player.removeFromQueue(listOf(a))
            val removed = awaitQueue { q -> q.nextUp.none { it.uid == a.uid } } ?: return@queueMove false
            val before = removed.queued.map { QueueEditReceipt.Row(it.uri, it.uid) }
            api.player.addToQueue(listOf(a.uri))
            val echoed = awaitQueue { q -> QueueEditReceipt.insertion(before, q.queued.map { QueueEditReceipt.Row(it.uri, it.uid) }, listOf(a.uri), false) != null }
            val added = echoed?.queued?.lastOrNull() ?: return@queueMove false
            // Queued at the end: move the accepted occurrence, never a pre-existing copy.
            val t = (if (target != null) apiItem(target) else first?.takeIf { it.uid != added.uid }) ?: return@queueMove true
            val placeAfter = if (target == null) false else after
            if (api.player.queue.value?.let { placed(it, added, t, placeAfter) } == true) return@queueMove true
            api.player.moveInQueue(added, t, placeAfter)
            awaitQueue { placed(it, added, t, placeAfter) } != null
        }
    }

    /** [item] is one of Spotify's own suggestions (autoplay), not of the list or the listener's. */
    internal fun isSuggestion(item: QueueItem): Boolean = item.provider != LOCAL && apiItem(item)?.provider == "autoplay"

    /** The taste tuner takes suggestions out of what is coming, all in one command; what Spotify does with it is not reported. */
    internal fun dropComing(items: List<QueueItem>) {
        // The list the listener put on goes on after this song, kept apart from the page's queue: not
        // the suggestions, and an edit nobody asked for must not throw that list away.
        if (fallbackRest != null) return
        queueCommand {
            val rows = items.mapNotNull(::apiItem)
            if (rows.isNotEmpty()) queueEdit {
                api.player.removeFromQueue(rows)
                awaitQueue { q -> q.nextUp.none { it.uid != null && rows.any { r -> r.uid == it.uid && r.uri == it.uri } } }
            }
            true
        }
    }

    fun removeFromQueue(item: QueueItem) {
        // Found now, as for skipTo: with the index the row was reported with, a swipe right after a
        // drag removed whichever song had taken that place.
        if (item.provider == LOCAL) { localIndex(item)?.let(LocalPlayer::remove); return }
        queueCommand {
            val a = liveItem(item) ?: return@queueCommand false
            api.player.removeFromQueue(listOf(a))
            awaitQueue { q -> (q.queued + q.nextUp).none { it.uid == a.uid && it.uri == a.uri } } != null
        }
    }

    fun isPlaying(): Boolean = if (LocalPlayer.active.value && !routing) LocalPlayer.isPlaying() else playing
    fun getDuration(): Long = if (LocalPlayer.active.value && !routing) LocalPlayer.duration() else durationMs

    fun getCurrentPosition(): Long {
        if (LocalPlayer.active.value && !routing) return LocalPlayer.position()
        val base = positionMs
        if (!playing || isBuffering) return base
        val now = base + (SystemClock.elapsedRealtime() - positionAt)
        return if (durationMs > 0) now.coerceAtMost(durationMs) else now
    }

    /** Exact local player clock or latest accepted Spotify timing, without moving the scrubber. */
    internal fun getLyricsPosition(): Long {
        val uri = _nowPlaying.value.uri
        if (LocalPlayer.active.value || routing || !playing || isBuffering || soundStalled ||
            adState.value || pendingTrackId != null || seekHeld(uri)) return getCurrentPosition()
        return lyricsSample?.positionFor(uri, SystemClock.elapsedRealtime(), positionAt) ?: getCurrentPosition()
    }

    /**
     * Whether [getCurrentPosition] moves on now. Not only paused: a song that is to play but is
     * loading (its start, a seek into what is not loaded yet, a stream that does not keep up)
     * stands still too, for seconds with an extension's stream; the lyrics hold meanwhile.
     */
    fun positionMoving(): Boolean =
        if (LocalPlayer.active.value && !routing) LocalPlayer.isPlaying() else playing && !isBuffering

    /**
     * A tap on a synced lyric line, for the diagnostic: where it jumps, which player plays (and
     * whether its source can seek), then where the song is 300 ms and 2 s later.
     */
    fun logLyricJump(targetMs: Long) {
        val log = app.myspoti.host.android.Logbook::log
        val player = when {
            routing -> "spotify, an extension being asked"
            LocalPlayer.active.value -> "local, ${LocalPlayer.describe()}"
            _activeDevice.value != null -> "spotify connect"
            else -> "spotify"
        }
        log("lyrics: tap on the line at $targetMs ms, from ${getCurrentPosition()} ms ($player)")
        for (afterMs in longArrayOf(300L, 2_000L)) main.postDelayed({
            log("lyrics: $afterMs ms after the tap to $targetMs ms: at ${getCurrentPosition()} ms" +
                if (positionMoving()) "" else if (isPlaying() || LocalPlayer.active.value && LocalPlayer.playWhenReady()) ", loading" else ", paused")
        }, afterMs)
    }

    /** A local file starts: Spotify pauses (wherever it plays). */
    fun pauseEngineForLocal() {
        com.music.spotui.ui.feedback.PlaybackRecovery.clear()
        preparingDownloads = null
        // A song the extensions were asked for has its answer, or other files play: older answers play nothing.
        clearRouteDeadline()
        routeAsk.incrementAndGet(); routingState.value = null
        localStartedAt = SystemClock.elapsedRealtime()
        // What the page reported last (the screens may already show the song asked for).
        engineUriBeforeLocal = lastPageUri
        engineRepaused = false
        // The Connect mirror's page goes on to the new song itself (or is paused by it if that one is not mirrored).
        if (playing && !ConnectMirror.running) command { api.player.pause() }
        playing = false
        // The local player keeps the output open itself; the engine's states, which
        // would close the silent stream, are ignored while it plays.
        SpeakerKeepAlive.set(false)
    }

    private var localStartedAt = 0L
    /** What the engine played when the local file started (to tell a pause that did not take from a takeover). */
    private var engineUriBeforeLocal = ""
    private var engineRepaused = false

    /**
     * The engine reports playing while a local file plays. Two streams must never play
     * at once: a pause that did not take (the engine was not ready) is sent once more;
     * anything else is Spotify taking over (a Connect "play on this phone", a resume from
     * another device), and the local player yields; with the Connect mirror on, the local player
     * follows those commands instead (see [ConnectMirror]). True when the state is to be ignored.
     */
    private fun engineWhileLocal(s: PlayerState): Boolean {
        // The Connect mirror's page: its states are another device's commands for the local player
        // to follow, or the echo of the mirror's own; never a takeover.
        if (ConnectMirror.running) { ConnectMirror.onWeb(s); return true }
        if (s.isPaused) return true
        // An extension mirrors its own song in the page, muted: that is not the engine taking over.
        if (api.player.localMute) return true
        // The page's last states from before the pause reached it.
        if (SystemClock.elapsedRealtime() - localStartedAt < LOCAL_GRACE_MS) return true
        if (s.item?.uri == engineUriBeforeLocal && !engineRepaused) {
            engineRepaused = true
            Log.i(TAG, "engine still playing under a local file: pausing it again")
            command { api.player.pause() }
            return true
        }
        Log.i(TAG, "engine started playing: the local player yields")
        LocalPlayer.stop()
        return false
    }

    /** The local player's track / state, shown like any other (player, mini player, notification). */
    fun onLocalState(t: LocalTrack, isPlaying: Boolean, pos: Long, dur: Long, buffering: Boolean = false) {
        main.post {
            // A state of what played before the song now being asked for, or of a song already left.
            if (routing || LocalPlayer.current() !== t) return@post
            val trackId = streamedTrackId(t)
            // A download keeps its Spotify id too (likes, menu): only a file of the device has none.
            currentTrackId = trackId.ifBlank { localSpotifyUri(t)?.let(::trackIdOf).orEmpty() }
            playing = isPlaying; positionMs = pos; positionAt = SystemClock.elapsedRealtime(); durationMs = dur
            // Played on here (another device's resume through the Connect mirror): Spotify no longer waits for a play.
            if (isPlaying) spotifyDue = null
            bufferingState.value = buffering
            // A song an extension streams keeps its Spotify uri: its lyrics, Canvas and artists load as for Spotify.
            val uri = if (trackId.isNotBlank()) SPOTIFY_TRACK_PREFIX + trackId else "local:${t.id}"
            val songChanged = _nowPlaying.value.uri != uri
            // From the list, its song radio, or the songs the user queued (as Spotify's player says).
            val shown = NowPlaying(uri = uri, contextUri = LocalPlayer.contextUri, contextName = LocalPlayer.contextName,
                provider = if (LocalPlayer.fromQueue()) "queue" else "")
            if (_nowPlaying.value.let { it.uri != uri || it.contextUri != shown.contextUri || it.contextName != shown.contextName || it.provider != shown.provider })
                _nowPlaying.value = shown
            val song = localSong(t, dur)
            djSong = song
            if (songChanged) com.music.spotui.audio.dj.DjHost.onTrackChanged(uri)
            if (isPlaying) com.music.spotui.audio.dj.DjHost.start()
            val likeUri = localSpotifyUri(t)
            val liked = likeUri?.let { likedFor(it, library[it] ?: false) } ?: false
            // Its large cover, as a song Spotify plays shows (the queue keeps the small one).
            val cover = app.myspoti.host.android.Covers.large(song.coverUri)
            boundState?.let { st ->
                st.likeState.value = liked
                st.updateSongState(cover, song.title, song.singer, isPlaying, song.id, 0, song.album)
            }
            pushNotification(song.copy(coverUri = cover), liked)
            if (songChanged) refreshCurrentLiked()
            com.music.spotui.extensions.Extensions.mirrorTick(isPlaying, uri)
            ConnectMirror.onLocal(t, isPlaying, pos, dur)
            val source = if (t.uri.scheme == "file") com.music.spotui.data.local.ListenHistory.Source.DOWNLOAD
                else com.music.spotui.data.local.ListenHistory.Source.LOCAL
            // A picked document has only a temporary grant: never persist its URI or save it
            // as a session to restore after process death. The user picks it again instead.
            val picked = LocalPlayer.isPickedOriginal(t)
            trackListen("local:${t.id}", if (picked) song.copy(url = "local:${t.id}") else song, source, isPlaying,
                context = LocalPlayer.contextUri, episode = t.speech)
            if (!t.isRadio && !picked) {
                saveLastTrack(song.copy(coverUri = cover), localSessionUri(t), liked, LocalPlayer.contextUri,
                    LocalPlayer.contextName, LastSession.SOURCE_LOCAL)
            }
        }
    }

    /**
     * Play on a session put back at launch: a download plays from its file, a song an extension
     * streamed is asked again (its saved stream address may have expired) by [resumeThroughExtensions].
     */
    private fun resumeRestoredLocal(): Boolean {
        if (!restoredLocal) return false
        restoredLocal = false
        val snapshot = restoredQueue ?: return false
        restoredQueue = null
        val np = _nowPlaying.value
        return playSavedLocalQueue(snapshot, np.contextUri, np.contextName, getCurrentPosition())
    }

    /** Build a fresh local timeline without importing the Web Player queue or shuffling it again. */
    private fun playSavedLocalQueue(snapshot: LastSession.QueueSnapshot, contextUri: String, contextName: String, atMs: Long): Boolean {
        fun track(entry: LastSession.QueueEntry): LocalTrack? {
            val song = entry.song
            val store = com.music.spotui.data.offline.OfflineStore
            val id = song.spotifyTrackId
            if (entry.source == "device") {
                val uri = android.net.Uri.parse(song.url.removePrefix("local:"))
                val key = uri.lastPathSegment?.toLongOrNull() ?: return null
                if (uri.scheme != "content" || uri.authority != "media" ||
                    !com.music.spotui.data.local.LocalMusic.hasPermission(Graph.app)) return null
                return LocalTrack(key, uri, song.title, song.singer, song.album, song.durationMs.toLong(),
                    android.net.Uri.parse(song.coverUri))
            }
            if (id.isBlank()) return null
            val downloaded = store.tracks[id]?.takeIf {
                store.isPlayableDownload(id, com.music.spotui.data.preferences.StrictLosslessPref.onlyOn)
            }
            if (downloaded != null) return store.toLocalTrack(downloaded)
            val ext = com.music.spotui.extensions.Extensions
            return if (entry.source == "extension" || ext.audioSourceOn() || ext.hasAudioSource()) {
                com.music.spotui.extensions.ExtensionAudio.localTrack(song)
            } else null
        }
        val current = track(snapshot.current) ?: return false
        val upcoming = snapshot.upcoming.mapNotNull { entry -> track(entry)?.let { entry to it } }
        val pairs = listOf(snapshot.current to current) + upcoming
        val indices = pairs.mapIndexed { index, (entry, t) ->
            queueIds[t] = entry.occurrenceId
            entry.occurrenceId to index
        }.toMap()
        val plan = LocalPlayer.SavedOrder(
            manualIndices = pairs.indices.filter { pairs[it].first.manual }.toSet(),
            unshuffledIndices = snapshot.unshuffledOccurrenceIds.mapNotNull(indices::get).takeIf { snapshot.shuffled },
        )
        val streaming = pairs.any { it.second.uri.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME }
        LocalPlayer.play(pairs.map { it.second }, 0, context = contextName.ifBlank { null }, contextUri = contextUri,
            startMs = atMs, continues = streaming, savedOrder = plan)
        return true
    }

    private fun localSessionUri(t: LocalTrack) = localSpotifyUri(t) ?: "local:${t.id}"

    /** The Spotify uri of what the local player plays: a song an extension streams or a download; null for a file of the device. */
    private fun localSpotifyUri(t: com.music.spotui.data.local.LocalTrack?): String? {
        t ?: return null
        return LocalPlayer.spotifyIdOf(t).takeIf { it.isNotBlank() }?.let { SPOTIFY_TRACK_PREFIX + it }
    }

    /** The uri a like of the song shown saves ("" or a local: uri for a file of the device). */
    private fun currentLikeUri(): String = when {
        routing -> _nowPlaying.value.uri
        LocalPlayer.active.value -> localSpotifyUri(LocalPlayer.current()).orEmpty()
        else -> pendingItemUri ?: _nowPlaying.value.uri
    }

    /**
     * The song shown can be liked: anything with a Spotify id (from Spotify, an extension's stream,
     * a download); not a file of the device. Read by the screens (state: recomposes as it changes).
     */
    val canLike: Boolean get() {
        val uri = _nowPlaying.value.uri
        if (!LocalPlayer.active.value || !uri.startsWith("local:")) return true
        return uri.removePrefix("local:").toLongOrNull()?.let { com.music.spotui.data.offline.OfflineStore.byLocalId(it) } != null
    }

    /** The Spotify id of a song an extension streams (audio-source), "" for files. */
    private fun streamedTrackId(t: com.music.spotui.data.local.LocalTrack) =
        t.uri.takeIf { it.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME }?.lastPathSegment.orEmpty()

    private fun localSong(t: LocalTrack, dur: Long = t.durationMs, trackId: String = streamedTrackId(t)): SongsModel {
        return SongsModel(id = if (trackId.isNotBlank()) songIdFor(trackId, "") else ("local:" + t.id).hashCode() and 0x7fffffff, title = t.title, album = t.album,
            singer = t.artist, coverUri = t.artUri.toString(), url = "local:${t.uri}", durationMs = dur.toInt(), spotifyTrackId = trackId)
    }

    /**
     * The local player's queue: [upcoming] are the songs after [current], with their list index as
     * uid; its first [queuedCount] are the ones the user queued ("Next in queue"), the rest the list's.
     */
    fun onLocalQueue(current: com.music.spotui.data.local.LocalTrack, upcoming: List<Pair<Int, com.music.spotui.data.local.LocalTrack>>, queuedCount: Int = 0) {
        main.post {
            if (!LocalPlayer.active.value || LocalPlayer.current() !== current) return@post
            val items = upcoming.map { (_, t) -> QueueItem(localSong(t), "local:${t.id}", queueOccurrence(t), LOCAL) }
            _queue.value = EngineQueue(current = localSong(current), queued = items.take(queuedCount),
                nextUp = items.drop(queuedCount), currentUid = queueOccurrence(current))
            if (current.isRadio || LocalPlayer.isPickedOriginal(current) ||
                savedSource != LastSession.SOURCE_LOCAL) return@post
            val snapshot = makeLocalSnapshot(current, upcoming, queuedCount) ?: return@post
            val p = lastTrackPrefs()
            if (snapshot != lastLocalQueue && p.getString("uri", "") == localSessionUri(current)) {
                lastLocalQueue = snapshot
                val revision = queueSaves.next()
                val owner = sessionGen.get()
                val uri = localSessionUri(current)
                queueSaveJob?.cancel()
                queueSaveJob = scope.launch {
                    val encoded = withContext(Dispatchers.Default) { LastSession.encodeSnapshot(snapshot) }
                    if (!queueSaves.isCurrent(revision) || sessionGen.get() != owner ||
                        p.getString("uri", "") != uri || p.getString("source", "") != LastSession.SOURCE_LOCAL) return@launch
                    p.edit().putString(LOCAL_QUEUE_SNAPSHOT, encoded).apply()
                }
            }
        }
    }

    private fun makeLocalSnapshot(
        current: LocalTrack,
        upcoming: List<Pair<Int, LocalTrack>>,
        queuedCount: Int,
    ): LastSession.QueueSnapshot? {
        if (current.isRadio) return null
        val store = com.music.spotui.data.offline.OfflineStore
        val idsByDownload by lazy { store.tracks.keys.associateBy(store::localIdOf) }
        fun occurrence(t: LocalTrack) = queueOccurrence(t)
        fun entry(t: LocalTrack, manual: Boolean) = LastSession.QueueEntry(
            occurrence(t), localSong(t, trackId = if (t.uri.scheme == "file") idsByDownload[t.id].orEmpty() else streamedTrackId(t)),
            when (t.uri.scheme) {
                com.music.spotui.extensions.ExtensionAudio.SCHEME -> "extension"
                "file" -> "download"
                else -> "device"
            }, manual,
        )
        val before = LocalPlayer.originalQueueOrder()
        val active = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<LocalTrack, Boolean>())
        active.add(current); upcoming.forEach { active.add(it.second) }
        queueIds.keys.retainAll(active)
        val entries = upcoming.mapIndexedNotNull { index, (_, t) ->
            if (t.isRadio) null else entry(t, index < queuedCount)
        }
        return LastSession.QueueSnapshot(entry(current, LocalPlayer.fromQueue()), entries, before != null,
            before.orEmpty().filter { it in active }.map(::occurrence))
    }

    /** The song a real crossfade fades out, as the screens showed it when the fade began. */
    data class FadingSong(val title: String, val artist: String, val coverUri: String, val durationMs: Long)

    private val fadingOutState = mutableStateOf<FadingSong?>(null)
    /**
     * Set while the local player's crossfade overlaps two songs (none for Spotify's own fades,
     * which do not overlap): the players blend this one into the current song.
     */
    val fadingOut: State<FadingSong?> get() = fadingOutState

    /** [LocalPlayer]'s fade starts (just after its switch to the next song) or ends. */
    fun onLocalFade(on: Boolean) {
        // The new song's state is posted: what the screens hold is still the song going out.
        fadingOutState.value = if (!on) null else boundState?.let {
            FadingSong(it.title.value, it.singer.value, it.coverUri.value, durationMs)
        }
    }
    fun release() {}

    // ── Play-key helpers (url = "spotify:track:<id>|<search text>") ──

    private val featSearchPattern = Regex("""\s*[\(\[]\s*(feat|ft)\..*?[\)\]]""", RegexOption.IGNORE_CASE)

    fun buildSpotifyPlayQuery(spotifyTrackId: String, title: String, artist: String): String {
        val searchText = listOf(title.replace(featSearchPattern, "").trim(), artist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return if (spotifyTrackId.isBlank()) searchText else "$SPOTIFY_TRACK_PREFIX$spotifyTrackId|$searchText"
    }

    private fun spotifyTrackIdForPlayback(song: String): String? =
        if (song.startsWith(SPOTIFY_TRACK_PREFIX)) {
            song.removePrefix(SPOTIFY_TRACK_PREFIX).substringBefore('|').takeIf { it.isNotBlank() }
        } else {
            null
        }

    // Media cache for the looping Canvas video on the now-playing screen, sized as Settings > Storage says (at its first use).
    @Volatile private var mediaCache: androidx.media3.datasource.cache.SimpleCache? = null

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    internal fun mediaCache(context: Context): androidx.media3.datasource.cache.SimpleCache =
        mediaCache ?: synchronized(this) {
            mediaCache ?: androidx.media3.datasource.cache.SimpleCache(
                java.io.File(context.cacheDir, "media"),
                androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor(com.music.spotui.data.AppStorage.mediaCacheLimit()),
                androidx.media3.database.StandaloneDatabaseProvider(context),
            ).also { mediaCache = it }
        }
}
