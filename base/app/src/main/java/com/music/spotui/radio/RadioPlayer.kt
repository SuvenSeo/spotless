package com.music.spotui.radio

import android.content.Context
import android.content.Intent
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Starts a Live Radio station by handing it to [LocalPlayer] as a one-item "queue" (no duration,
 * no next/previous, no crossfade). From there it is simply a Local Files track as far as the
 * rest of the app is concerned — [LocalPlayer] already feeds the mini player, the full player,
 * the notification and the lock screen, and already pauses/resumes Spotify. No separate player,
 * session or notification exists here, so removing this file removes the feature cleanly.
 */
object RadioPlayer {
    /** Only the immutable request travels to IO. All selection changes stay on Main. */
    private val selection = RadioSelection()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** The station's own metadata being followed (see [follow]); cancelled when it stops or another station starts. */
    private var metadata: Job? = null

    /** The stations whose address was looked up again this session: one lookup each, ever (see [claimRelocation]). */
    private val relocated: MutableSet<Long> =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Long, Boolean>())

    /** The station [LocalPlayer] is on (playing or paused) — null once anything else plays, or nothing does. */
    fun current(): RadioStation? {
        val station = selection.current?.station ?: return null
        return station.takeIf { LocalPlayer.current()?.let { it.isRadio && it.id == stableId(station) } == true }
    }

    /**
     * Starts [station]: LocalPlayer.play pauses Spotify / whatever else was playing on its own.
     *
     * A tap that cannot start the station leaves the app as it was and says why in the log, rather
     * than taking the process down from a callback no caller could have caught: a station is an
     * outside address, and the one thing a play path must never do with one is crash.
     */
    fun play(station: RadioStation): Boolean {
        // A favorite saved before a stream was checked, say: never handed to a player that would fail on it.
        if (!RadioBrowserApi.playable(station.streamUrl)) {
            app.myspoti.host.android.Logbook.log("radio: ${station.name} refused: not a playable stream")
            unavailable(station)
            return false
        }
        runCatching {
            selection.select(station)
            LocalPlayer.play(
                listOf(track(station)), 0,
                context = Graph.app.getString(app.myspoti.engine.R.string.live_radio_title), contextUri = "",
            )
            follow()
        }.onFailure {
            selection.select(null)
            metadata?.cancel(); metadata = null
            app.myspoti.host.android.Logbook.log("radio: ${station.name} did not start: ${it::class.simpleName}: ${it.message}")
            app.myspoti.host.android.Logbook.log(it.stackTraceToString().lineSequence().take(6).joinToString(" | "))
            unavailable(station)
            return false
        }
        scope.launch(Dispatchers.IO) { runCatching { RadioBrowserApi.reportClick(station.stationUuid) } }
        return true
    }

    private fun unavailable(station: RadioStation) {
        com.music.spotui.ui.feedback.Feedback.show(
            Graph.app,
            Graph.app.getString(app.myspoti.engine.R.string.song_unavailable, station.name),
            kind = com.music.spotui.ui.feedback.Feedback.Kind.ERROR,
        )
    }

    /** Leaves radio: only actually stops LocalPlayer if it is still on the station (not, say, a song since played). */
    fun stop() {
        metadata?.cancel(); metadata = null
        if (LocalPlayer.current()?.isRadio == true) LocalPlayer.stop()
        selection.select(null)
    }

    /**
     * Follows what the station says it plays (see [IcyMetadata]) for as long as it is the station
     * playing, so the player card, the notification and the lock screen show the song instead of
     * the station's name for good. Asked every [METADATA_EVERY_MS]: a station may have moved to a
     * new address meanwhile, and the one it is read from is then the new one.
     */
    private fun follow() {
        metadata?.cancel()
        metadata = scope.launch {
            while (true) {
                // ExoPlayer getters are main-thread-only, just like writes.
                val station = current() ?: return@launch
                if (LocalPlayer.playWhenReady()) {
                    // Only the blocking network read belongs on IO.
                    val now = withContext(Dispatchers.IO) { IcyMetadata.poll(station.streamUrl) }
                    val active = current() ?: return@launch
                    // Ignore a result for an old address or a station paused during the read.
                    if (now != null && active == station && LocalPlayer.playWhenReady()) {
                        LocalPlayer.radioNowPlaying(now.title, now.artist.ifBlank { station.name })
                    }
                }
                delay(METADATA_EVERY_MS)
            }
        }
    }

    /**
     * Whether the station with [stationId] may still have its address looked up this session: true
     * the first time it is asked, false after (a station whose address keeps failing is not chased).
     */
    fun claimRelocation(stationId: Long): Boolean = relocated.add(stationId)

    /** Capture on Main before a delayed reconnect or a directory lookup. */
    internal fun requestFor(stationId: Long): RadioSelection.Request? =
        selection.current?.takeIf { stableId(it.station) == stationId }

    /** The metadata loop follows the new address only once the player accepts this response. */
    internal fun acceptMove(request: RadioSelection.Request, station: RadioStation): Boolean =
        selection.move(request, station)

    /**
     * Shares the station playing as plain text, its name and homepage: not as a Spotify Code (its
     * image is drawn by Spotify's server, which would be sent the station), and never the stream
     * address itself.
     */
    fun share(context: Context) {
        val station = current() ?: return
        val homepage = station.homepage.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        val text = listOfNotNull(station.name, homepage).joinToString("\n")
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, context.getString(app.myspoti.engine.R.string.action_share_label)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The synthetic song id LocalPlayer/SongPlayer show [station] under, to match against Graph.currentSongState. */
    fun songIdFor(station: RadioStation): Int = ("local:" + stableId(station)).hashCode() and 0x7fffffff

    private fun track(station: RadioStation) = LocalTrack(
        id = stableId(station), uri = android.net.Uri.parse(station.streamUrl),
        title = station.name, artist = station.tags.firstOrNull()?.ifBlank { null } ?: station.country,
        album = Graph.app.getString(app.myspoti.engine.R.string.live_radio_title), durationMs = 0L,
        artUri = station.favicon.takeIf { it.isNotBlank() }?.let(android.net.Uri::parse)
            ?: android.net.Uri.parse("android.resource://${Graph.app.packageName}/drawable/live_radio_cover"),
        isRadio = true,
    )

    /**
     * Below -2^32: out of the range MediaStore hands out (always >= 0) and of the downloads' own
     * negative ids (OfflineStore.localIdOf, -1 to -2^31), so it is never taken for either.
     */
    private fun stableId(station: RadioStation) = -(1L shl 32) - (station.stationUuid.hashCode().toLong() and 0x7fffffffL)

    /** How often a station's metadata is asked: a fresh, short connection each time (see IcyMetadata). */
    private const val METADATA_EVERY_MS = 15_000L
}
