package app.myspoti.host.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.media.MediaBrowserServiceCompat
import androidx.media.VolumeProviderCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** What the notification, lock screen, Bluetooth and Android Auto show. */
data class NowPlayingInfo(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val coverUrl: String?,
    val durationMs: Long,
    val positionMs: Long,
    val playing: Boolean,
    val buffering: Boolean = false,
    val liked: Boolean = false,
    val shuffle: Boolean = false,
    /** A podcast episode: the notification offers 15 s skips, the headset next / previous skip 15 s. */
    val episode: Boolean = false,
    /** A live radio station: it can be paused, and nothing else (no seek bar, no skips, no like or shuffle). */
    val live: Boolean = false,
    /**
     * The song's timed lyric lines, for the live update of Android 16+ (see [LiveLyrics]) and for
     * the second line of the media controls (see [LockLyrics]). A line starts at its own stamp, or
     * at its first word's when the source times words.
     */
    val lyricLines: List<LyricCue> = emptyList(),
    /**
     * The user asked for lyrics on the lock screen (Settings > Playback): the line being sung is the
     * media panel's second line on every version, and a Live Update notification from Android 16 on.
     */
    val liveLyrics: Boolean = false,
    /** False only for a positively identified on-device file or download. */
    val mayUseNetwork: Boolean = true,
) {
    /** One line of the live update, and when it starts. */
    data class LyricCue(val startMs: Long, val text: String)

    /**
     * Audio goes on, or is about to: a song plays or loads, or an ad break runs. An ad is shown
     * "paused" ([playing] false, for the screens) but the page plays it (muted) and the app is busy
     * getting past it: the service keeps the foreground and its locks then, or a break over a
     * minute let Android freeze the app (cached apps freezer, Android 14+) and, on Android 17,
     * silence a player with no foreground service (background audio hardening).
     */
    val makesSound: Boolean get() = playing || buffering || id == AD_ID

    /** Streaming, buffering or an ad can benefit; disk playback and a Connect device cannot. */
    internal fun wantsWifiProtection(remote: Boolean): Boolean = makesSound && mayUseNetwork && !remote

    /** Everything but the position: a moving position alone is not a new state. */
    fun sameAs(other: NowPlayingInfo) = id == other.id && title == other.title && artist == other.artist &&
        album == other.album && coverUrl == other.coverUrl && durationMs == other.durationMs &&
        playing == other.playing && buffering == other.buffering && liked == other.liked && shuffle == other.shuffle && episode == other.episode && live == other.live &&
        lyricLines == other.lyricLines && liveLyrics == other.liveLyrics && mayUseNetwork == other.mayUseNetwork

    companion object {
        /** The [id] the app gives an ad break (the screens then say "Advertisement"). */
        const val AD_ID = "spotify:ad"
    }
}

/** What the system may ask of a live station, which has no past and no next: play, pause, or something else to play. */
internal const val LIVE_ACTIONS: Long = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
    PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH

/**
 * A row of the queue the car shows (Android Auto, some lock screens). [id] is all the car hands back
 * on a tap ([PlaybackControls.skipToQueueItem]); [iconUri] a content:// URI, the car loads no web image.
 */
data class QueueEntry(val id: Long, val title: String, val artist: String, val iconUri: String?)

/** Commands from the system (notification buttons, headset, car, lock screen). */
interface PlaybackControls {
    fun play()
    fun pause()
    fun next()
    fun previous()
    fun seekTo(ms: Long)
    fun setLiked(liked: Boolean)
    fun playFromMediaId(mediaId: String)
    fun playFromSearch(query: String)
    fun setRemoteVolume(volume: Int)
    fun setShuffle(on: Boolean) {}
    /** What plays is a podcast episode. */
    val isEpisode: Boolean get() = false
    /** Skips [deltaMs] within the episode; at its end, goes on to the next item. */
    fun skipBy(deltaMs: Long) {}
    /** A row of the car's queue was tapped: [id] is its [QueueEntry.id] (see [PlaybackService.updateQueue]). */
    fun skipToQueueItem(id: Long) {}
    /** The service is going (stopped, or the app left for good): what it alone kept is put down now. */
    fun onStopped() {}
}

/** Android Auto / media browser content. */
interface MediaLibrary {
    suspend fun children(context: Context, parentId: String): List<MediaBrowserCompat.MediaItem>
    suspend fun search(query: String): List<MediaBrowserCompat.MediaItem>
}

/**
 * Media session + notification + browser service. The app pushes the state with [update]
 * and receives commands through [controls]; the service never talks to Spotify itself.
 */
class PlaybackService : MediaBrowserServiceCompat() {
    private lateinit var session: MediaSessionCompat
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var foreground = false
    private var lastCoverUrl: String? = null
    private var cover: Bitmap? = null
    private var coverJob: Job? = null

    /**
     * What the session's metadata and the notification last showed. Every state push rebuilt both
     * (the cover bitmap of a 640 px cover goes to the system over binder each time) although only
     * the position had moved: the playhead does not change either of them.
     */
    private var metadataKey: String? = null
    private var shownKey: String? = null
    private var shownNotification: Notification? = null

    /**
     * The lyric live update (Android 16+): what was last posted for which song, the moment it was
     * posted and the mono clock its position was pushed at. A dismissed live update is not posted
     * again until another song plays: the system asks apps not to bring back what a person closed.
     */
    private var lyricShownFor: String? = null
    private var lyricShownLine: String? = null
    private var lyricPostedAt = 0L
    private var lyricsDismissedFor: String? = null
    private var lyricPositionMs = 0L
    private var lyricPositionAt = 0L

    /**
     * The line the session itself last carried (see [LockLyrics]), and when: the tick sets it again
     * when it changes, so the lock screen, the media panel, the watch and the car follow the song.
     */
    private var panelLine: String? = null
    private var panelSetAt = 0L

    /**
     * Asks the line again while the song plays: the position moves between two state pushes. It wakes
     * when the next line starts (or when the progress bar is due to be posted again), not once a
     * second: the line cannot change in between, so the rest were wake-ups that did nothing.
     */
    private val lyricTick = object : Runnable {
        override fun run() {
            val info = current ?: return
            if (!info.playing) return
            val at = lyricPositionMs + (SystemClock.elapsedRealtime() - lyricPositionAt)
            // A new line goes to the session too, not only to the live update: the panel, the lock
            // screen, the watch and the car read it there. At most once per LYRIC_PANEL_MIN_MS —
            // a line that short cannot be read, and each push is a metadata update to the system.
            if (LockLyrics.lineAt(info, at) != panelLine &&
                SystemClock.elapsedRealtime() - panelSetAt >= LYRIC_PANEL_MIN_MS
            ) {
                // The position the line was read at, so the bar stays right; this re-arms the tick.
                apply(info.copy(positionMs = at))
                return
            }
            val wait = showLyrics(info) ?: return
            handler.postDelayed(this, wait)
        }
    }
    /**
     * The last covers: a song heard again, or the one after an ad, shows its artwork at once
     * instead of leaving the notification bare until the download ends. Bitmaps are never
     * recycled by hand: the session, the notification and this cache may all hold one.
     */
    private val covers = object : LruCache<String, Bitmap>(COVER_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        session = MediaSessionCompat(this, "Myspoti").apply {
            setCallback(callback)
            setSessionActivity(launchIntent())
            // Android Auto binds on a cold start, before the app has pushed any state: a
            // session without a playback state gives the car no play button, and no command
            // is ever sent (issue #41). Paused with the full action set: the car can play.
            setPlaybackState(PlaybackStateCompat.Builder()
                .setActions(ACTIONS)
                .setState(PlaybackStateCompat.STATE_PAUSED, 0L, 0f)
                .build())
            isActive = true
        }
        sessionToken = session.sessionToken
        createChannel()
        current?.let { apply(it) }
        applyQueue()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The lyric live update was swiped away: it stays away for this song (see showLyrics).
        if (intent?.action == ACTION_LYRICS_DISMISSED) {
            lyricsDismissedFor = current?.id
            cancelLyrics()
            return START_NOT_STICKY
        }
        // Every start may be a startForegroundService() (playback, a headset button or the
        // notification's dismissal through MediaButtonReceiver, another app): Android kills the
        // app unless startForeground() follows, paused or not. A paused player then leaves the
        // foreground after PAUSE_GRACE_MS, as after any pause.
        val info = current
        // One notification, built once: the foreground start and [show] below used to build it twice.
        val key = notificationKey(info)
        val notification = if (key != shownKey || shownNotification == null) {
            build(info).also { shownKey = key; shownNotification = it }
        } else shownNotification!!
        startForegroundSafely(notification, always = true)
        MediaButtonReceiver.handleIntent(session, intent)
        if (info != null) show(info)
        // The paused notification was swiped away: leave the foreground with it.
        if (info?.playing != true && isStop(intent)) {
            handler.removeCallbacks(leaveForeground)
            holdLocks(false)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foreground = false
        }
        return START_NOT_STICKY
    }

    private fun isStop(intent: Intent?): Boolean =
        intent?.action == Intent.ACTION_MEDIA_BUTTON &&
            androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java)
                ?.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_STOP

    override fun onDestroy() {
        instance = null
        handler.removeCallbacks(lyricTick)
        handler.removeCallbacks(releaseWifi)
        handler.removeCallbacks(closeStop)
        cancelLyrics()
        // Whatever only the service kept (a listen still open) is written before the process may go.
        controls?.onStopped()
        holdLocks(false)
        session.release()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * The app closed from the recent apps. The music stops with it (asked by users: it went on
     * playing with nothing on screen), unless the setting keeps it playing ([keepsPlayingOnClose]);
     * a Spotify Connect device that plays is left playing. The pause fades out, then the
     * notification goes with the service.
     */
    private val closeStop = Runnable {
        if (current?.makesSound == true && !playingRemote && !keepsPlayingOnClose(this)) return@Runnable
        if (current?.makesSound == true) return@Runnable
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        handler.removeCallbacks(closeStop)
        // An ad or a song loading counts as playing: closing the app then stopped the service under it.
        if (current?.makesSound == true && !playingRemote && !keepsPlayingOnClose(this)) {
            controls?.pause()
            handler.postDelayed(closeStop, CLOSE_STOP_MS)
            return
        }
        if (current?.makesSound != true) stopSelf()
    }

    /** A Spotify Connect device plays (the session's volume is that device's). */
    private var playingRemote = false

    /**
     * The car (Android Auto, Bluetooth) binds to this service without ever starting it. A bound-only
     * service cannot always promote itself to the foreground from the background (Android 12+), and
     * the app is then just a cached process the system freezes a few seconds into a song: playback
     * paused by itself and the car's buttons went dead. Every command that makes sound starts the
     * service for real (the media session's callback is allowed to, and [onStartCommand] goes
     * foreground at once), so it also outlives the car's binding.
     */
    private fun ensureStarted() {
        if (foreground) return
        runCatching { androidx.core.content.ContextCompat.startForegroundService(this, Intent(this, PlaybackService::class.java)) }
            .onFailure { Logbook.log("service not started from a car command: ${it.javaClass.simpleName} ${it.message?.take(80)}") }
    }

    /** Runs a system command on the app's player; a command with nobody to take it is logged, not lost silently. */
    private inline fun command(name: String, wake: Boolean = true, run: PlaybackControls.() -> Unit) {
        Logbook.log("media session: $name")
        if (wake) ensureStarted()
        val c = controls
        if (c == null) android.util.Log.w("Myspoti", "media session: $name dropped, the player is not attached yet") else c.run()
    }

    /** A transport command from the system: on a podcast episode the earbuds skip 15 s (see [HeadsetButtons]). */
    private fun headset(cmd: HeadsetButtons.Command) {
        val episode = controls?.isEpisode == true
        when (val action = HeadsetButtons.map(episode, skipsOnEpisodes(this), cmd)) {
            HeadsetButtons.Action.NEXT -> command("next") { next() }
            HeadsetButtons.Action.PREVIOUS -> command("previous") { previous() }
            HeadsetButtons.Action.SEEK_FORWARD, HeadsetButtons.Action.SEEK_BACK -> {
                val delta = if (action == HeadsetButtons.Action.SEEK_FORWARD) HeadsetButtons.SKIP_MS else -HeadsetButtons.SKIP_MS
                command(HeadsetButtons.logLine(cmd, episode, action)) { skipBy(delta) }
            }
            HeadsetButtons.Action.NONE -> Logbook.log("media session: " + HeadsetButtons.logLine(cmd, episode, action))
        }
    }

    private val callback = object : MediaSessionCompat.Callback() {
        override fun onPlay() = command("play") { play() }
        override fun onPrepare() { Logbook.log("media session: prepare") }
        override fun onPause() = command("pause", wake = false) { pause() }
        override fun onSkipToNext() = headset(HeadsetButtons.Command.NEXT)
        override fun onSkipToPrevious() = headset(HeadsetButtons.Command.PREVIOUS)
        override fun onFastForward() = headset(HeadsetButtons.Command.FAST_FORWARD)
        override fun onRewind() = headset(HeadsetButtons.Command.REWIND)
        override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
            // Skip forward / backward keys (some earbuds, cars) have no callback of their own.
            val event = androidx.core.content.IntentCompat.getParcelableExtra(mediaButtonEvent, Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java)
            val mapped = event?.let { HeadsetButtons.commandOf(it.keyCode) }
            if (event != null && mapped != null) {
                if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) headset(mapped)
                return true
            }
            return super.onMediaButtonEvent(mediaButtonEvent)
        }
        override fun onSeekTo(pos: Long) = command("seek", wake = false) { seekTo(pos) }
        override fun onStop() = command("stop", wake = false) { pause() }
        override fun onPlayFromMediaId(mediaId: String, extras: Bundle?) {
            // The "recent" item of the resumption root (see onGetRoot): play on where the last session stopped.
            if (mediaId == RESUME_ID) command("resume") { play() } else command("play $mediaId") { playFromMediaId(mediaId) }
        }
        // The car's own shuffle button (Android Auto greys it out without the action).
        override fun onSetShuffleMode(shuffleMode: Int) = command("shuffle mode $shuffleMode", wake = false) {
            setShuffle(shuffleMode != PlaybackStateCompat.SHUFFLE_MODE_NONE)
        }
        override fun onSkipToQueueItem(id: Long) = command("queue row $id") { skipToQueueItem(id) }
        override fun onPlayFromSearch(query: String, extras: Bundle?) = command("play from search") {
            // "Play music" with no words (Assistant, the car's voice button) is a plain play, not a search.
            if (query.isBlank()) play() else playFromSearch(query)
        }
        override fun onCustomAction(action: String, extras: Bundle?) {
            when (action) {
                ACTION_LIKE -> command("like", wake = false) { setLiked(!(current?.liked ?: false)) }
                ACTION_SHUFFLE -> command("shuffle", wake = false) { setShuffle(!(current?.shuffle ?: false)) }
            }
        }
    }

    private fun apply(raw: NowPlayingInfo) {
        if (raw.makesSound) handler.removeCallbacks(closeStop)
        // Every surface fed from here (notification, lock screen, car, Bluetooth) is large: the queue and
        // the lists hand over the 64/300 px id, whatever the caller did; also the key of the cover cache.
        val info = raw.coverUrl?.let { raw.copy(coverUrl = Covers.large(it)) } ?: raw
        // A bitmap recycled behind our back (issue #77: "cannot use a recycled source in createBitmap"
        // thrown by MediaMetadata.Builder.build) is dropped and fetched again, never handed to the session.
        if (cover?.isRecycled == true) { cover = null; lastCoverUrl = null }
        // Before the metadata: a cached cover is in it at once. A cover that failed (offline, Doze with the screen off, a 5xx) is asked again on the next
        // real state change: it used to stay bare until the next song.
        if (info.coverUrl != lastCoverUrl || (cover == null && !info.coverUrl.isNullOrBlank() && coverJob?.isActive != true)) {
            loadCover(info.coverUrl)
        }
        // The lyric line, in the session itself: the second line of the media controls while it is
        // sung, the line after it where a client draws a third one (see [LockLyrics]).
        val at = info.positionMs
        val lyric = LockLyrics.lineAt(info, at)
        val nextLyric = LockLyrics.nextAt(info, at)
        val second = LockLyrics.secondary(info, at)
        panelLine = lyric
        panelSetAt = SystemClock.elapsedRealtime()
        val metadata = fun(withArt: Boolean) = (MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, info.id)
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, info.title)
            // While a line is sung it is the second line (the panel, the lock screen, the watch, the
            // car all read this key); the artist stays beside it and returns the moment it pauses.
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, second)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ARTIST, info.artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, info.album)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, info.coverUrl)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, if (info.live) -1L else info.durationMs)
            .apply { if (lyric != null) putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, lyric) }
            .apply { if (nextLyric != null) putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_DESCRIPTION, getString(R.string.msp_lyrics_next, nextLyric)) }
            .apply {
                // Both keys: the lock screen, the shade, Bluetooth and the car do not read the same one.
                val art = cover.takeIf { withArt && info.coverUrl == lastCoverUrl && it?.isRecycled == false }
                putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art)
                putBitmap(MediaMetadataCompat.METADATA_KEY_ART, art)
            }
            .build())
        // The session keeps what it was given and replays it to every client that binds (the car, the
        // shade, Bluetooth): the same metadata again, with its bitmap, is a binder copy each time and
        // shows the same thing. Only what changes it is set again — a new lyric line included.
        val art = cover.takeIf { info.coverUrl == lastCoverUrl && it?.isRecycled == false }
        val key = listOf(info.id, info.title, second, info.album, info.coverUrl ?: "", if (info.live) "live" else info.durationMs.toString(),
            lyric ?: "", nextLyric ?: "", (art?.let { System.identityHashCode(it) } ?: 0).toString())
            .joinToString("\u0000")
        if (key != metadataKey) {
            metadataKey = key
            runCatching { session.setMetadata(metadata(true)) }.onFailure {
                android.util.Log.w("Myspoti", "session art rejected, metadata without it: $it")
                session.setMetadata(metadata(false))
            }
        }
        val state = when {
            info.buffering && info.playing -> PlaybackStateCompat.STATE_BUFFERING
            info.playing -> PlaybackStateCompat.STATE_PLAYING
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        session.setShuffleMode(if (info.shuffle) PlaybackStateCompat.SHUFFLE_MODE_ALL else PlaybackStateCompat.SHUFFLE_MODE_NONE)
        val lyricExtras = LockLyrics.extras(info, at)
        session.setPlaybackState(PlaybackStateCompat.Builder()
            .setActions(if (info.live) LIVE_ACTIONS else if (info.episode) ACTIONS or SKIP_ACTIONS else ACTIONS)
            .apply {
                if (info.live) return@apply
                // Like on the left of previous / play / next, shuffle on the right: five buttons, so
                // play / pause sits in the middle (lock screen, Samsung Now Bar, Android 13+ shade).
                addCustomAction(ACTION_LIKE, getString(if (info.liked) R.string.msp_unlike else R.string.msp_like),
                    if (info.liked) R.drawable.msp_ic_liked else R.drawable.msp_ic_like)
                addCustomAction(ACTION_SHUFFLE, getString(if (info.shuffle) R.string.msp_shuffle_off else R.string.msp_shuffle_on),
                    if (info.shuffle) R.drawable.msp_ic_shuffle_on else R.drawable.msp_ic_shuffle)
            }
            .setState(state, info.positionMs, if (info.playing && !info.buffering) 1f else 0f)
            .setActiveQueueItemId(QueueSync.activeRow(queue, activeQueueId, info.title, info.artist))
            // The line being sung and the next one, for a client that shows them itself (a watch
            // face, a third-party lock screen): the system's own panel reads the metadata above.
            .setExtras(if (lyricExtras.isEmpty()) null else Bundle().apply {
                lyricExtras.forEach { (name, value) -> putString(name, value) }
            })
            .build())
        // The live update's own clock, and the line it shows (see showLyrics). It also answers when
        // the line can next change (null: there is nothing to follow), which is when the tick wakes.
        lyricPositionMs = info.positionMs
        lyricPositionAt = SystemClock.elapsedRealtime()
        handler.removeCallbacks(lyricTick)
        showLyrics(info)?.let { handler.postDelayed(lyricTick, it) }
    }

    /**
     * Posts or brings up to date the lyric live update of Android 16+. It is a notification of its
     * own, so the media session and its controls stay exactly as they are; below Android 16, with
     * no synced lyrics, or with the setting off, nothing is posted.
     *
     * Answers how long until anything can change again (the next line's start, or the next time the
     * progress bar is posted), or null when there is nothing left to follow: the tick waits that long
     * instead of waking every second on a line that cannot have moved.
     */
    private fun showLyrics(info: NowPlayingInfo): Long? {
        if (Build.VERSION.SDK_INT < 36 || !info.liveLyrics || !info.playing || info.lyricLines.isEmpty() ||
            info.id.isBlank() || info.id == NowPlayingInfo.AD_ID
        ) {
            cancelLyrics()
            return null
        }
        if (lyricsDismissedFor == info.id) return null
        val manager = getSystemService(NotificationManager::class.java)
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled() || !manager.canPostPromotedNotifications()) {
            cancelLyrics()
            return null
        }
        val at = lyricPositionMs + (SystemClock.elapsedRealtime() - lyricPositionAt)
        val line = LiveLyrics.lineAt(info.lyricLines, at) ?: info.artist
        val now = SystemClock.elapsedRealtime()
        val changed = info.id != lyricShownFor || line != lyricShownLine
        if (changed || now - lyricPostedAt >= LYRIC_REPOST_MS) {
            val notification = runCatching { buildLyrics(info, line, at) }.getOrNull()
            // A build that failed is tried again at the next repost, not on the next tick.
            lyricPostedAt = now
            if (notification != null) {
                lyricShownFor = info.id
                lyricShownLine = line
                runCatching { NotificationManagerCompat.from(this).notify(LYRICS_NOTIFICATION_ID, notification) }
                    .onFailure { Logbook.logEvery("lyrics-live", 60_000, "live lyrics not posted: ${it.javaClass.simpleName} ${it.message?.take(80)}") }
            }
        }
        val nextLine = info.lyricLines.getOrNull(LiveLyrics.indexAt(info.lyricLines, at) + 1)?.startMs
        val toLine = nextLine?.let { (it - at).coerceAtLeast(LYRIC_MIN_TICK_MS) } ?: Long.MAX_VALUE
        val toRepost = (LYRIC_REPOST_MS - (SystemClock.elapsedRealtime() - lyricPostedAt)).coerceAtLeast(LYRIC_MIN_TICK_MS)
        return minOf(toLine, toRepost).coerceAtMost(LYRIC_MAX_TICK_MS)
    }

    private fun cancelLyrics() {
        if (lyricShownFor == null) return
        lyricShownFor = null
        lyricShownLine = null
        runCatching { NotificationManagerCompat.from(this).cancel(LYRICS_NOTIFICATION_ID) }
    }

    @android.annotation.TargetApi(36)
    private fun buildLyrics(info: NowPlayingInfo, line: String, atMs: Long): Notification {
        val style = Notification.ProgressStyle()
            .setProgress(LiveLyrics.progress(atMs, info.durationMs))
        // The line after this one, where the platform lets the bar say something: a point at the
        // moment it starts. The live update has one line of text (the one sung now), so the next
        // one is a tick on the bar, and the session's description carries it in full (see LockLyrics).
        LockLyrics.nextPoint(info, atMs)?.let { style.addProgressPoint(Notification.ProgressStyle.Point(it)) }
        val builder = Notification.Builder(this, LYRICS_CHANNEL_ID)
            .setSmallIcon(R.drawable.msp_ic_notification)
            .setContentTitle(info.title)
            .setContentText(line)
            .setSubText(info.artist)
            .setLargeIcon(cover)
            .setContentIntent(launchIntent())
            .setDeleteIntent(lyricsDismissIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setShortCriticalText(getString(R.string.msp_lyrics_chip))
            .setRequestPromotedOngoing(true)
            .addAction(lyricAction(if (info.playing) R.drawable.msp_ic_pause else R.drawable.msp_ic_play,
                if (info.playing) R.string.msp_pause else R.string.msp_play, PlaybackStateCompat.ACTION_PLAY_PAUSE))
            .addAction(lyricAction(R.drawable.msp_ic_next, R.string.msp_next, PlaybackStateCompat.ACTION_SKIP_TO_NEXT))
            .setStyle(style)
        return builder.build()
    }

    private fun lyricAction(icon: Int, label: Int, action: Long) = Notification.Action.Builder(
        Icon.createWithResource(this, icon), getString(label),
        MediaButtonReceiver.buildMediaButtonPendingIntent(this, action),
    ).build()

    private fun lyricsDismissIntent() = PendingIntent.getService(this, 92,
        Intent(this, PlaybackService::class.java).setAction(ACTION_LYRICS_DISMISSED),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** The pushed queue ([updateQueue]) to the session; the row now playing is marked in the playback state. */
    private fun applyQueue() {
        session.setQueueTitle(queueTitle)
        session.setQueue(queue.map { e ->
            MediaSessionCompat.QueueItem(MediaDescriptionCompat.Builder()
                .setTitle(e.title)
                .setSubtitle(e.artist)
                .setIconUri(e.iconUri?.let(Uri::parse))
                .build(), e.id)
        }.takeIf { it.isNotEmpty() })
        // Only the marked row changes: the rest of the state (and its position clock) stays as it was.
        // A row that is not the song shown is not marked (see QueueSync: Bluetooth holds its updates).
        val state = session.controller.playbackState ?: return
        val active = QueueSync.activeRow(queue, activeQueueId, current?.title, current?.artist)
        if (state.activeQueueItemId != active) {
            session.setPlaybackState(PlaybackStateCompat.Builder(state).setActiveQueueItemId(active).build())
        }
    }

    private fun loadCover(url: String?) {
        coverJob?.cancel()
        lastCoverUrl = url
        cover = url?.let { covers.get(it) }?.takeIf { !it.isRecycled }
        if (url.isNullOrBlank() || cover != null) return
        coverJob = scope.launch {
            // Retried with a growing pause: a failed load used to be forgotten.
            var attempt = 0
            while (true) {
                val bitmap = withContext(Dispatchers.IO) { fetchCover(url) }
                if (bitmap != null) {
                    covers.put(url, bitmap)
                    if (url == lastCoverUrl) {
                        cover = bitmap
                        current?.let { apply(it); show(it) }
                        val art = session.controller.metadata?.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART)
                        android.util.Log.d("Myspoti", "cover $url -> ${bitmap.width}x${bitmap.height}, session art ${art?.width}x${art?.height}")
                    }
                    return@launch
                }
                delay(COVER_RETRY_MS.getOrNull(attempt++) ?: break)
            }
            android.util.Log.w("Myspoti", "cover not loaded: $url")
        }
    }

    /** The cover as a bitmap of at most [COVER_MAX_PX], from a Spotify image id, a URL or a local content URI; null on failure. */
    private fun fetchCover(url: String): Bitmap? {
        // The same ids the app resolves for Glide (SpotifyImages.kt): profile and playlist items give them.
        val resolved = when {
            url.startsWith("spotify:image:") -> "https://i.scdn.co/image/" + url.removePrefix("spotify:image:")
            url.startsWith("spotify:mosaic:") -> "https://mosaic.scdn.co/640/" + url.removePrefix("spotify:mosaic:").split(':').joinToString("")
            else -> url
        }
        // An album cover comes in 64, 300 and 640 px under the same id: ask for the 640 one first
        // (the queue and the next song may only carry the small one), the given size is the fallback.
        val candidates = listOfNotNull(
            Covers.large(resolved).takeIf { it != resolved },
            resolved,
        ).distinct()
        val saveData = runCatching {
            connectivity?.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        }.getOrDefault(false)
        // A cover the screens already showed is on the phone: it needs no network, so Data Saver and
        // a lost connection leave it on the lock screen.
        for (candidate in candidates) {
            if (candidate.startsWith("http")) runCatching { cachedCover?.invoke(candidate) }.getOrNull()?.let { return it }
        }
        for (candidate in candidates) {
            if (candidate.startsWith("http") && saveData) continue
            val bytes = runCatching {
                if (candidate.startsWith("http")) {
                    http.newCall(Request.Builder().url(candidate).build()).execute().use { r ->
                        if (r.isSuccessful) r.body.byteStream().use { readCappedBytes(it, MAX_COVER_BYTES) }
                        else null.also { android.util.Log.w("Myspoti", "cover http ${r.code} $candidate") }
                    }
                } else contentResolver.openInputStream(Uri.parse(candidate))?.use { readCappedBytes(it, MAX_COVER_BYTES) }
            }.onFailure { android.util.Log.w("Myspoti", "cover $candidate: $it") }.getOrNull() ?: continue
            decode(bytes)?.let { return it }
        }
        return null
    }

    private fun readCappedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Never decodes more pixels than needed, never keeps more than [COVER_MAX_PX] a side. */
    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= COVER_MAX_PX) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= COVER_MAX_PX) return bitmap
        val scale = COVER_MAX_PX.toFloat() / longest
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true).also { if (it !== bitmap) bitmap.recycle() }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    /**
     * Leaves the foreground only after a real pause, never between two songs; the locks go with it
     * (see [show]).
     */
    private val leaveForeground = Runnable {
        if (current?.makesSound == true) return@Runnable
        holdLocks(false)
        if (foreground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            foreground = false
        }
    }

    private var cpuLock: android.os.PowerManager.WakeLock? = null
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    /**
     * Keeps the CPU awake while a song plays: with the screen off the page's timers stalled in
     * doze-like power saving. The timeout is only a
     * safety net against a lock leaked by a missed pause; every state refresh renews it.
     */
    @android.annotation.SuppressLint("WakelockTimeout")
    private fun holdLocks(on: Boolean) {
        runCatching {
            if (on) {
                val cpu = cpuLock ?: getSystemService(android.os.PowerManager::class.java)
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "Myspoti:playback")
                    .apply { setReferenceCounted(false) }.also { cpuLock = it }
                cpu.acquire(LOCK_TIMEOUT_MS)
                ScreenWatch.start(this)
            } else {
                ScreenWatch.stop(this)
                cpuLock?.takeIf { it.isHeld }?.release()
            }
        }
        if (!on) syncWifiLock(null)
    }

    private val connectivity by lazy(LazyThreadSafetyMode.NONE) {
        getSystemService(ConnectivityManager::class.java)
    }
    private var watchWifiRoute = false
    private var wantsWifi = false
    private val releaseWifi = Runnable {
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
    }
    private val refreshWifi = Runnable {
        // Read the default route after the callback, not the event's possibly lost network.
        // Re-check the policy as a pause or service shutdown can race with a queued callback.
        val onWifi = wantsWifi && runCatching {
            val manager = connectivity ?: return@runCatching false
            val network = manager.activeNetwork ?: return@runCatching false
            val caps = manager.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                network == manager.activeNetwork
        }.getOrDefault(false)
        handler.removeCallbacks(releaseWifi)
        runCatching {
            if (onWifi) {
                val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
                    android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                val wifi = wifiLock ?: applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
                    .createWifiLock(mode, "Myspoti:playback")
                    .apply { setReferenceCounted(false) }.also { wifiLock = it }
                if (!wifi.isHeld) wifi.acquire()
                handler.postDelayed(releaseWifi, LOCK_TIMEOUT_MS)
            } else {
                wifiLock?.takeIf { it.isHeld }?.release()
            }
        }
    }
    private val wifiRouteCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refreshSoon()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = refreshSoon()
        override fun onLost(network: Network) = refreshSoon()

        private fun refreshSoon() {
            if (!wantsWifi) return
            handler.removeCallbacks(refreshWifi)
            handler.post(refreshWifi)
        }
    }

    private fun syncWifiLock(info: NowPlayingInfo?) {
        wantsWifi = info?.wantsWifiProtection(playingRemote) == true
        if (wantsWifi && !watchWifiRoute) {
            watchWifiRoute = runCatching {
                val manager = connectivity ?: return@runCatching false
                manager.registerDefaultNetworkCallback(wifiRouteCallback, handler)
                true
            }.getOrDefault(false)
        } else if (!wantsWifi) {
            handler.removeCallbacks(refreshWifi)
            if (watchWifiRoute) {
                runCatching { connectivity?.unregisterNetworkCallback(wifiRouteCallback) }
                watchWifiRoute = false
            }
        }
        refreshWifi.run()
    }

    private fun show(info: NowPlayingInfo) {
        syncWifiLock(info)
        // A pushed position is not a new notification: what it shows (title, artist, album, the
        // button it offers, the cover) is unchanged, so the one on screen stays as it is.
        val key = notificationKey(info)
        val changed = key != shownKey
        val notification = if (changed || shownNotification == null) build(info).also { shownKey = key; shownNotification = it } else shownNotification!!
        if (info.makesSound) {
            holdLocks(true)
            handler.removeCallbacks(leaveForeground)
            startForegroundSafely(notification, post = changed)
        } else {
            // The player is briefly "paused" while it loads the next song. Leaving the
            // foreground then let Android freeze the app with the screen off, and playback
            // stopped after one song: the service stays a minute in the foreground. The CPU lock
            // stays for that minute too: in that gap the page has closed its audio stream, and a
            // CPU lock dropped right then left a phone with the screen off free to sleep before
            // the next song had loaded.
            if (foreground) {
                if (changed) runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
                handler.removeCallbacks(leaveForeground)
                handler.postDelayed(leaveForeground, PAUSE_GRACE_MS)
            } else {
                holdLocks(false)
                if (changed) runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
            }
        }
    }

    /** What the notification shows, without the position: the same key is the same notification on screen. */
    private fun notificationKey(info: NowPlayingInfo?) = listOf(
        info?.title ?: "", info?.artist ?: "", info?.album ?: "", (info?.playing == true).toString(),
        (info?.episode == true).toString(), (info?.live == true).toString(), (cover?.let { System.identityHashCode(it) } ?: 0).toString(),
    ).joinToString("\u0000")

    /** [always]: call startForeground() even when already in the foreground (a new foreground start). */
    private fun startForegroundSafely(notification: Notification, always: Boolean = false, post: Boolean = true) {
        if (foreground && !always) {
            if (post) runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
            return
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
            foreground = true
        }.onFailure { Logbook.logEvery("foreground-start", 10_000, "foreground not started: ${it.javaClass.simpleName} ${it.message?.take(80)}") }
    }

    private fun build(info: NowPlayingInfo?): Notification {
        val playing = info?.playing == true
        val episode = info?.episode == true
        val live = info?.live == true
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.msp_ic_notification)
            .setContentTitle(info?.title ?: "")
            .setContentText(info?.artist ?: "")
            .setSubText(info?.album)
            .setLargeIcon(cover)
            .setContentIntent(launchIntent())
            .setDeleteIntent(MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_STOP))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(playing)
            .apply {
                if (!live) addAction(if (episode) R.drawable.msp_ic_replay_15 else R.drawable.msp_ic_previous,
                    getString(if (episode) R.string.msp_back_15 else R.string.msp_previous),
                    MediaButtonReceiver.buildMediaButtonPendingIntent(this@PlaybackService,
                        if (episode) PlaybackStateCompat.ACTION_REWIND else PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS))
            }
            .addAction(if (playing) R.drawable.msp_ic_pause else R.drawable.msp_ic_play, getString(if (playing) R.string.msp_pause else R.string.msp_play),
                MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_PLAY_PAUSE))
            .apply {
                if (!live) addAction(if (episode) R.drawable.msp_ic_forward_15 else R.drawable.msp_ic_next,
                    getString(if (episode) R.string.msp_forward_15 else R.string.msp_next),
                    MediaButtonReceiver.buildMediaButtonPendingIntent(this@PlaybackService,
                        if (episode) PlaybackStateCompat.ACTION_FAST_FORWARD else PlaybackStateCompat.ACTION_SKIP_TO_NEXT))
            }
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).also {
                if (live) it.setShowActionsInCompactView(0) else it.setShowActionsInCompactView(0, 1, 2)
            })
            .build()
    }

    /** A tap on the notification or the lock screen's player: the full player, or the app where that is unknown. */
    private fun launchIntent(): PendingIntent? {
        val player = playerIntent?.invoke(this)
        val intent = player ?: packageManager.getLaunchIntentForPackage(packageName) ?: return null
        return PendingIntent.getActivity(this, if (player != null) 7 else 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, getString(R.string.msp_channel_playback), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            })
        }
        // The lyric live update's own channel: never at the minimum importance, which no promoted
        // notification may use.
        if (manager.getNotificationChannel(LYRICS_CHANNEL_ID) == null) {
            manager.createNotificationChannel(NotificationChannel(LYRICS_CHANNEL_ID, getString(R.string.msp_channel_lyrics), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            })
        }
    }

    /** Playback on a Connect device: the volume keys drive that device instead of the phone. */
    private fun setRemote(remote: Boolean, volume: Int) {
        if (playingRemote != remote) {
            playingRemote = remote
            syncWifiLock(current)
        }
        if (!remote) {
            session.setPlaybackToLocal(android.media.AudioManager.STREAM_MUSIC)
            return
        }
        session.setPlaybackToRemote(object : VolumeProviderCompat(VOLUME_CONTROL_ABSOLUTE, 100, volume) {
            override fun onSetVolumeTo(volume: Int) { currentVolume = volume; controls?.setRemoteVolume(volume) }
            override fun onAdjustVolume(direction: Int) {
                val v = (currentVolume + direction * 5).coerceIn(0, 100)
                currentVolume = v
                controls?.setRemoteVolume(v)
            }
        })
    }

    // Media browser (Android Auto).
    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? {
        // The service is exported (Android Auto requires it), but the library —
        // playlists, Liked Songs, search — is only for Auto, Assistant, Bluetooth,
        // Wear, System UI, other system apps and the app itself. Any other app
        // gets an empty root: it can still connect and use the session's
        // play/pause controls, but browsing and search return nothing.
        val packages = runCatching { packageManager.getPackagesForUid(clientUid)?.toList() }.getOrNull().orEmpty()
        if (clientPackageName != packageName && clientPackageName !in packages) return null
        if (clientPackageName != packageName) Logbook.log("media browser connected: $clientPackageName (browse: ${if (mayBrowse(clientPackageName)) "yes" else "no"})")
        if (!mayBrowse(clientPackageName)) {
            android.util.Log.w("Myspoti", "media browser: empty root for $clientPackageName")
            return BrowserRoot(EMPTY_ROOT_ID, null)
        }
        // Media resumption (Android Auto on a new connection, the system's resume card): the system asks
        // for the "recent" root, whose only item is what played last. Without it a reconnected car has
        // nothing to restart (#142).
        if (rootHints?.getBoolean(BrowserRoot.EXTRA_RECENT) == true) {
            return BrowserRoot(RECENT_ROOT_ID, Bundle().apply { putBoolean(BrowserRoot.EXTRA_RECENT, true) })
        }
        return BrowserRoot(ROOT_ID, Bundle().apply {
            putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
            // Without this the car ignores the list / grid hints of the folders (AutoBrowser).
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
        })
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        // A client may subscribe to any id, not only the root it was given:
        // check the caller here too.
        if (parentId == EMPTY_ROOT_ID || !callerMayBrowse()) return result.sendResult(mutableListOf())
        if (parentId == RECENT_ROOT_ID) return result.sendResult(recentItems())
        val lib = library ?: return result.sendResult(mutableListOf())
        result.detach()
        scope.launch {
            val outcome = runCatching { lib.children(this@PlaybackService, parentId).toMutableList() }
            val items = outcome.getOrNull()
            if (items == null) {
                // The library waits for the player itself; reaching here means it never came
                // up. MediaBrowserCompat has no error reply on API 26+ (sendError throws), so
                // an empty list is the only answer: the log names the cause of a cold start
                // that failed (#41), and the folder loads on the next browse.
                android.util.Log.w("Myspoti", "browse $parentId: ${outcome.exceptionOrNull()?.message}")
            }
            result.sendResult(items ?: mutableListOf())
        }
    }

    override fun onSearch(query: String, extras: Bundle?, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        if (!callerMayBrowse()) return result.sendResult(mutableListOf())
        val lib = library ?: return result.sendResult(mutableListOf())
        result.detach()
        scope.launch {
            val outcome = runCatching { lib.search(query).toMutableList() }
            val items = outcome.getOrNull()
            if (items == null) android.util.Log.w("Myspoti", "search: ${outcome.exceptionOrNull()?.message}")
            result.sendResult(items ?: mutableListOf())
        }
    }

    /** The song played last, as the one playable item of the resumption root: a tap plays on ([RESUME_ID]). */
    private fun recentItems(): MutableList<MediaBrowserCompat.MediaItem> {
        val info = current?.takeIf { it.title.isNotBlank() } ?: return mutableListOf()
        val icon = info.coverUrl?.takeIf { it.startsWith("http") }
        return mutableListOf(MediaBrowserCompat.MediaItem(MediaDescriptionCompat.Builder()
            .setMediaId(RESUME_ID).setTitle(info.title).setSubtitle(info.artist).setIconUri(icon?.let(Uri::parse))
            .build(), MediaBrowserCompat.MediaItem.FLAG_PLAYABLE))
    }

    /** The app itself, the listed browsers, and system apps may browse the library. */
    private fun mayBrowse(clientPackageName: String): Boolean {
        if (clientPackageName == packageName || clientPackageName in ALLOWED_BROWSERS) return true
        val flags = runCatching { packageManager.getApplicationInfo(clientPackageName, 0).flags }.getOrDefault(0)
        return (flags and ApplicationInfo.FLAG_SYSTEM) != 0
    }

    /** Whether the client behind the current onLoadChildren/onSearch call may browse. */
    private fun callerMayBrowse(): Boolean {
        val caller = runCatching { currentBrowserInfo }.getOrNull() ?: return false
        val packages = runCatching { packageManager.getPackagesForUid(caller.uid)?.toList() }.getOrNull().orEmpty()
        return caller.packageName in packages && mayBrowse(caller.packageName)
    }

    companion object {
        /** Time left to the pause's fade-out before the notification goes. */
        private const val CLOSE_STOP_MS = 800L
        private const val CLOSE_PREFS = "playback_service"
        private const val LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L
        private const val KEEP_PLAYING_KEY = "keep_playing_on_close"

        /** The music goes on when the app is closed from the recent apps (off: it stops). */
        fun keepsPlayingOnClose(context: Context): Boolean =
            context.getSharedPreferences(CLOSE_PREFS, Context.MODE_PRIVATE).getBoolean(KEEP_PLAYING_KEY, false)

        fun setKeepsPlayingOnClose(context: Context, on: Boolean) =
            context.getSharedPreferences(CLOSE_PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEEP_PLAYING_KEY, on).apply()

        private const val SKIP_KEY = "headset_skips_on_episodes"

        /** Earbud next / previous skip 15 s on a podcast episode (default); off: next / previous episode. */
        fun skipsOnEpisodes(context: Context): Boolean =
            context.getSharedPreferences(CLOSE_PREFS, Context.MODE_PRIVATE).getBoolean(SKIP_KEY, true)

        fun setSkipsOnEpisodes(context: Context, on: Boolean) =
            context.getSharedPreferences(CLOSE_PREFS, Context.MODE_PRIVATE).edit().putBoolean(SKIP_KEY, on).apply()

        const val ROOT_ID = "root"
        /** Root for callers that may control playback but not browse (see onGetRoot). */
        private const val EMPTY_ROOT_ID = "empty"
        /** Root asked for with EXTRA_RECENT: the last song, to resume it (see onGetRoot). */
        private const val RECENT_ROOT_ID = "recent"
        private const val RESUME_ID = "resume"
        private const val CHANNEL_ID = "playback"
        private const val LYRICS_CHANNEL_ID = "lyrics"
        private const val NOTIFICATION_ID = 1
        private const val LYRICS_NOTIFICATION_ID = 2
        private const val ACTION_LYRICS_DISMISSED = "app.myspoti.LYRICS_DISMISSED"
        /** The soonest the line is looked at again: a line changing right now is one wake-up. */
        private const val LYRIC_MIN_TICK_MS = 250L
        /** The latest, for a song whose lines ran out (a long instrumental or an outro): the progress bar goes on. */
        private const val LYRIC_MAX_TICK_MS = 60_000L
        /** How often it is posted again with no new line: the progress bar moves on without a flood of updates. */
        private const val LYRIC_REPOST_MS = 10_000L
        /** The soonest the session's own line is set again: a line shorter than this cannot be read. */
        private const val LYRIC_PANEL_MIN_MS = 750L
        private const val ACTION_LIKE = "like"
        private const val ACTION_SHUFFLE = "shuffle"
        /** Everything the car, the lock screen and the notification may ask for. */
        private val ACTIONS = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SEEK_TO or PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or
            PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH or PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM or
            PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE
        /** Added while an episode plays: the notification's 15 s buttons and the keys of the same name. */
        private val SKIP_ACTIONS = PlaybackStateCompat.ACTION_FAST_FORWARD or PlaybackStateCompat.ACTION_REWIND
        private val http get() = SharedHttp.base
        /** The largest side kept for artwork: what Android's media controls expect (640 is Spotify's biggest cover). */
        private const val COVER_MAX_PX = 640
        /** Maximum raw image bytes accepted when fetching notification/session artwork. */
        private const val MAX_COVER_BYTES = 10 * 1024 * 1024
        /** About four 640 px covers. */
        private const val COVER_CACHE_BYTES = 8 * 1024 * 1024
        /** Pause before each new try of a failed cover; after the last one the cover waits for the next state change. */
        private val COVER_RETRY_MS = longArrayOf(2_000L, 6_000L, 15_000L)

        @Volatile private var instance: PlaybackService? = null
        @Volatile private var current: NowPlayingInfo? = null
        /** The queue the car shows, kept like [current] until the session exists (see [updateQueue]). */
        @Volatile private var queue: List<QueueEntry> = emptyList()
        @Volatile private var queueTitle: String? = null
        @Volatile private var activeQueueId = MediaSessionCompat.QueueItem.UNKNOWN_ID.toLong()

        /** True while the service runs (its notification is up): the app may be in the background. */
        val isRunning: Boolean get() = instance != null

        /** What the service holds, for the screen off / on lines of the diagnostic ([ScreenWatch]). */
        internal fun statusLine(): String {
            val svc = instance
            val c = current
            val service = when { svc == null -> "none"; svc.foreground -> "foreground"; else -> "background" }
            return "service $service, cpu lock held=${svc?.cpuLock?.isHeld}, wifi lock held=${svc?.wifiLock?.isHeld}, " +
                "playing=${c?.playing} buffering=${c?.buffering}"
        }

        /** The position the notification was last given. */
        internal fun statusPosition(): Long = current?.positionMs ?: 0L

        private const val PAUSE_GRACE_MS = 60_000L
        /** A state that did not change is republished at most that often (see [update]). */
        private const val POSITION_REPUSH_MS = 10_000L

        /** Packages allowed to browse the library (see onGetRoot). */
        private val ALLOWED_BROWSERS = setOf(
            "com.google.android.projection.gearhead", // Android Auto (phone)
            "com.google.android.apps.automotive.templates.host", // Android Automotive OS
            "com.google.android.googlequicksearchbox", // Google Assistant
            "com.google.android.carassistant",
            "com.android.systemui",
            "com.android.bluetooth", // car stereos browsing over Bluetooth AVRCP
            "com.google.android.wearable.app", // Wear OS
            "com.android.car.media", // Android Automotive media center
        )

        /** Set once by the app. */
        @Volatile var controls: PlaybackControls? = null
        @Volatile var library: MediaLibrary? = null
        /** Set once by the app: opens the full player. */
        @Volatile var playerIntent: ((Context) -> Intent)? = null
        /** Set once by the app: a cover its image cache holds, never asked of the network. Called off the main thread. */
        @Volatile var cachedCover: ((String) -> Bitmap?)? = null

        /** Pushes the now-playing state; starts the service when playback starts. */
        fun update(context: Context, info: NowPlayingInfo) {
            val before = current
            current = info
            val svc = instance
            if (svc == null) {
                // Loading counts: Android gives the audio only to a player in the foreground, and a
                // song an extension is still resolving starts right after.
                if (info.makesSound) runCatching {
                    androidx.core.content.ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
                }.onFailure { Logbook.logEvery("service-start", 10_000, "service not started for playback: ${it.javaClass.simpleName} ${it.message?.take(80)}") }
                return
            }
            // The player reports several times per second (position, buffering): only a real
            // change reaches the session and the notification, the system extrapolates the
            // position in between (the known state is republished every POSITION_REPUSH_MS).
            if (before != null && before.sameAs(info) &&
                kotlin.math.abs(info.positionMs - before.positionMs) < POSITION_REPUSH_MS
            ) return
            svc.apply(info)
            svc.show(info)
            // Sound with no foreground service (bound by the car only, promotion refused): start it.
            if (info.makesSound && !svc.foreground) svc.ensureStarted()
        }

        /**
         * Pushes the queue the car shows: [items] in order, [activeId] the row now playing (none: null).
         * Call on the main thread and only when the queue changes, never with the position; an
         * unchanged queue is not sent again.
         */
        fun updateQueue(title: String?, items: List<QueueEntry>, activeId: Long?) {
            val active = activeId ?: MediaSessionCompat.QueueItem.UNKNOWN_ID.toLong()
            if (title == queueTitle && items == queue && active == activeQueueId) return
            queue = items
            queueTitle = title
            activeQueueId = active
            instance?.applyQueue()
        }

        /** Signed out: the notification and the media session go, nothing of the account stays. */
        fun end() {
            current = null
            queue = emptyList(); queueTitle = null; activeQueueId = MediaSessionCompat.QueueItem.UNKNOWN_ID.toLong()
            instance?.let { svc ->
                svc.applyQueue()
                svc.handler.removeCallbacksAndMessages(null)
                svc.holdLocks(false)
                svc.cancelLyrics()
                ServiceCompat.stopForeground(svc, ServiceCompat.STOP_FOREGROUND_REMOVE)
                svc.foreground = false
                svc.session.isActive = false
                svc.stopSelf()
            }
        }

        /** [remote] when a Connect device plays; [volume] 0..100. */
        fun setPlaybackDevice(remote: Boolean, volume: Int) { instance?.setRemote(remote, volume) }
    }
}
