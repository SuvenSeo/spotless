package com.music.spotui.data.scrobble

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.preferences.ScrobblePref
import com.music.spotui.di.Graph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Reports counted listens to Last.fm and ListenBrainz. A finished listen is written to a durable
 * queue first and sent from a background coroutine, so playback never waits on the network and a
 * phone that is offline catches up in the order the songs were played. Failures back off (30 s
 * doubling to 30 min) and a successful batch resets them; one listen is never sent twice.
 */
object Scrobbler {
    private const val TAG = "Scrobbler"
    private const val FIRST_BACKOFF_MS = 30_000L
    private const val MAX_BACKOFF_MS = 30 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flushLock = Mutex()

    @Volatile private var queue: ScrobbleQueue? = null
    @Volatile private var nextAttemptAt = 0L
    @Volatile private var backoffMs = 0L

    /** Bumped whenever the queue changes, so a settings screen showing pending counts redraws. */
    var revision by mutableLongStateOf(0L)
        private set

    private fun touched() { revision = revision + 1 }

    fun init(context: Context) {
        queue = ScrobbleQueue(File(context.filesDir, "scrobble_queue.jsonl"))
        // A queue left over from the last run goes out at once, not on the next song (nothing
        // happens here when no service is on: the flush checks that off the main thread).
        kick()
    }

    private fun enabled(): Set<ScrobbleService> = buildSet {
        if (ScrobblePref.lastFm && connectedLastFm()) add(ScrobbleService.LASTFM)
        if (ScrobblePref.listenBrainz && connectedListenBrainz()) add(ScrobbleService.LISTENBRAINZ)
    }

    fun connectedLastFm(): Boolean = ScrobbleSecrets.get(Graph.app, ScrobbleSecrets.LASTFM_SESSION) != null
    fun connectedListenBrainz(): Boolean = ScrobbleSecrets.get(Graph.app, ScrobbleSecrets.LISTENBRAINZ_TOKEN) != null

    fun lastFmUser(): String? = ScrobbleSecrets.get(Graph.app, ScrobbleSecrets.LASTFM_USER)
    fun listenBrainzUser(): String? = ScrobbleSecrets.get(Graph.app, ScrobbleSecrets.LISTENBRAINZ_USER)

    fun pending(service: ScrobbleService): Int = queue?.count(service) ?: 0
    fun pendingAll(): Int = queue?.all()?.size ?: 0

    /** A finished listen: queued when it counts, then sent in the background. Never on the caller's thread. */
    fun onListen(listen: ListenHistory.Listen) {
        if (queue == null) return
        scope.launch {
            if (enabled().isEmpty()) return@launch
            val entry = ScrobbleRule.of(listen) ?: return@launch
            if (queue?.add(entry) == true) { touched(); kick() }
        }
    }

    fun kick(delayMs: Long = 0L) {
        if (queue == null) return
        scope.launch {
            if (delayMs > 0) delay(delayMs)
            flush()
        }
    }

    /** Sends everything due now (the settings screen's "Send now"); a failure backs off as usual. */
    fun flushNow() { nextAttemptAt = 0L; backoffMs = 0L; kick() }

    private suspend fun flush() = flushLock.withLock {
        val q = queue ?: return@withLock
        val now = System.currentTimeMillis()
        if (now < nextAttemptAt) return@withLock
        val on = enabled()
        if (on.isEmpty()) return@withLock
        if (!ListenHistory.online(Graph.app)) { later(); return@withLock }
        try {
            if (ScrobbleService.LASTFM in on) sendLastFm(q)
            if (ScrobbleService.LISTENBRAINZ in on) sendListenBrainz(q)
        } finally {
            touched()
        }
    }

    private suspend fun sendLastFm(q: ScrobbleQueue) {
        val key = ScrobbleSecrets.get(Graph.app, ScrobbleSecrets.LASTFM_KEY) ?: return
        val secret = ScrobbleSecrets.get(Graph.app, ScrobbleSecrets.LASTFM_SECRET) ?: return
        val session = ScrobbleSecrets.get(Graph.app, ScrobbleSecrets.LASTFM_SESSION) ?: return
        while (true) {
            val pending = q.pending(ScrobbleService.LASTFM).take(LastFm.BATCH)
            if (pending.isEmpty()) return
            val answer = LastFm.scrobbleBatch(key, secret, session, pending)
            if (answer.isFailure) {
                app.myspoti.host.android.Logbook.log("scrobbling: Last.fm did not take ${pending.size} listens: ${answer.exceptionOrNull()?.message}")
                later()
                return
            }
            val outcome = answer.getOrThrow()
            val settledIds = outcome.settledIndices.mapNotNull { pending.getOrNull(it)?.id }
            if (settledIds.isNotEmpty()) q.markSent(settledIds, ScrobbleService.LASTFM, enabled())
            if (settledIds.size < pending.size) { later(); return }
            nextAttemptAt = 0L; backoffMs = 0L
        }
    }

    private suspend fun sendListenBrainz(q: ScrobbleQueue) {
        val token = ScrobbleSecrets.get(Graph.app, ScrobbleSecrets.LISTENBRAINZ_TOKEN) ?: return
        while (true) {
            val pending = q.pending(ScrobbleService.LISTENBRAINZ).take(ListenBrainz.BATCH)
            if (pending.isEmpty()) return
            val answer = ListenBrainz.submit(token, pending)
            if (answer.isFailure) {
                app.myspoti.host.android.Logbook.log("scrobbling: ListenBrainz did not take ${pending.size} listens: ${answer.exceptionOrNull()?.message}")
                later()
                return
            }
            q.markSent(pending.map { it.id }, ScrobbleService.LISTENBRAINZ, enabled())
            nextAttemptAt = 0L; backoffMs = 0L
        }
    }

    /** The next try, further away each time: no service is hammered while it is down or offline. */
    private fun later() {
        backoffMs = if (backoffMs <= 0L) FIRST_BACKOFF_MS else (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
        nextAttemptAt = System.currentTimeMillis() + backoffMs
        kick(backoffMs)
    }

    // ── Connecting ──

    /** Asks Last.fm for a token and returns the page the user approves the app on. */
    suspend fun startLastFmAuth(context: Context, apiKey: String, secret: String): Result<String> = runCatching {
        if (apiKey.isBlank() || secret.isBlank()) error("Last.fm needs an API key and shared secret")
        val token = LastFm.requestToken(apiKey, secret).getOrThrow()
        ScrobbleSecrets.put(context, ScrobbleSecrets.LASTFM_KEY, apiKey)
        ScrobbleSecrets.put(context, ScrobbleSecrets.LASTFM_SECRET, secret)
        ScrobbleSecrets.put(context, ScrobbleSecrets.LASTFM_TOKEN, token)
        LastFm.authUrl(apiKey)
    }

    /** The browser came back with [token]: exchanges it for the session key both scrobbles use. */
    suspend fun completeLastFmAuth(context: Context, token: String): Result<String> = runCatching {
        val key = ScrobbleSecrets.get(context, ScrobbleSecrets.LASTFM_KEY) ?: error("Last.fm is not set up")
        val secret = ScrobbleSecrets.get(context, ScrobbleSecrets.LASTFM_SECRET) ?: error("Last.fm is not set up")
        val session = LastFm.session(key, secret, token).getOrThrow()
        ScrobbleSecrets.put(context, ScrobbleSecrets.LASTFM_SESSION, session.key)
        ScrobbleSecrets.put(context, ScrobbleSecrets.LASTFM_USER, session.user)
        ScrobbleSecrets.remove(context, ScrobbleSecrets.LASTFM_TOKEN)
        ScrobblePref.setLastFm(context, true)
        flushNow()
        session.user
    }

    fun disconnectLastFm(context: Context) {
        ScrobblePref.setLastFm(context, false)
        ScrobbleSecrets.remove(context, ScrobbleSecrets.LASTFM_SESSION, ScrobbleSecrets.LASTFM_USER, ScrobbleSecrets.LASTFM_TOKEN)
        touched()
    }

    suspend fun connectListenBrainz(context: Context, token: String): Result<String> = runCatching {
        if (token.isBlank()) error("A ListenBrainz user token is needed")
        val user = ListenBrainz.whoami(token).getOrThrow()
        ScrobbleSecrets.put(context, ScrobbleSecrets.LISTENBRAINZ_TOKEN, token)
        ScrobbleSecrets.put(context, ScrobbleSecrets.LISTENBRAINZ_USER, user)
        ScrobblePref.setListenBrainz(context, true)
        flushNow()
        user
    }

    fun disconnectListenBrainz(context: Context) {
        ScrobblePref.setListenBrainz(context, false)
        ScrobbleSecrets.remove(context, ScrobbleSecrets.LISTENBRAINZ_TOKEN, ScrobbleSecrets.LISTENBRAINZ_USER)
        touched()
    }
}
