/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.run

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.di.LocalPlayer
import com.music.spotui.di.SongPlayer
import app.myspoti.host.android.Logbook
import app.myspoti.host.android.MyspotiRuntime
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * A live run: the steps are read from the phone's step detector, and shortly before a song ends the
 * song whose beat is closest to them is put next. It only chooses songs. Nothing is sped up or slowed
 * down, and a song with no known tempo is never chosen.
 *
 * The sensor is read while the app is on screen or music plays (the playback service keeps the app
 * alive then). It stops by itself after [IDLE_MS] without a step. Main thread only.
 */
object LiveRun {
    /** The next song is lined up this long before the end: early enough for a crossfade or AutoMix. */
    private const val LINE_UP_MS = 45_000L
    /** A song the queue playing now can't hold is started by itself, this close to the end. */
    private const val HAND_OVER_MS = 900L
    private const val TICK_MS = 500L
    private const val START_MS = 15_000L
    private const val IDLE_MS = 10 * 60_000L
    private const val TRACK = "spotify:track:"

    var on by mutableStateOf(false)
        private set
    /** Steps per minute, null while standing still or not known yet. */
    var cadence by mutableStateOf<Int?>(null)
        private set
    /** The song lined up after the one playing. */
    var upNext by mutableStateOf<RunSong?>(null)
        private set
    /** The last look found no song for this pace: what was playing goes on. */
    var noMatch by mutableStateOf(false)
        private set

    private var tracker = CadenceTracker()
    private var songs: List<RunSong> = emptyList()
    private val played = ArrayDeque<String>()
    private var loop: Job? = null
    private var startedAt = 0L
    private var began = false
    /** The song playing when the next one was lined up, so it is done once per song. */
    private var linedUpDuring: String? = null
    /** The next song belongs to the other player: started at the end instead of queued. */
    private var handOver: RunSong? = null
    private var shown: String? = null
    /** The song just asked to play, until the player says so or it has had long enough. */
    private var starting: String? = null
    private var startingUntil = 0L

    private fun manager(context: Context): SensorManager? = context.applicationContext.getSystemService(SensorManager::class.java)

    private fun sensor(context: Context): Sensor? = manager(context)?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)

    fun supported(context: Context): Boolean = sensor(context) != null

    fun allowed(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val now = SystemClock.elapsedRealtime()
            // A few phones stamp their events on another clock.
            val at = (event.timestamp / 1_000_000L).takeIf { it in (now - 5_000L)..now } ?: now
            tracker.step(at)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** Starts reading steps and choosing among [pool]. False: no step detector, or no permission. */
    fun start(context: Context, pool: List<RunSong>): Boolean {
        if (on) return true
        val sensor = sensor(context)?.takeIf { allowed(context) } ?: return false
        tracker = CadenceTracker()
        val listening = runCatching {
            manager(context)?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, Handler(Looper.getMainLooper()))
        }.getOrNull() == true
        if (!listening) return false
        songs = pool
        played.clear()
        began = false; linedUpDuring = null; handOver = null; shown = null; starting = null
        upNext = null; noMatch = false; cadence = null
        startedAt = SystemClock.elapsedRealtime()
        on = true
        loop = MyspotiRuntime.scope.launch {
            while (isActive) {
                tick()
                delay(TICK_MS)
            }
        }
        return true
    }

    /** The songs changed while running (a tempo tapped in or removed). */
    fun update(pool: List<RunSong>) { songs = pool }

    fun stop() {
        if (!on) return
        on = false
        runCatching { manager(Graph.app)?.unregisterListener(listener) }
        cadence = null; upNext = null; noMatch = false; handOver = null
        loop?.cancel()
        loop = null
    }

    /** Leaves the song playing for the best one for the pace now. */
    fun skipToMatch() {
        val pace = cadence ?: return
        val song = choose(pace) ?: return
        startNow(song)
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        if (now - (tracker.lastStepMs ?: startedAt) > IDLE_MS) {
            Logbook.log("live run: stopped, no steps for ten minutes")
            stop()
            return
        }
        cadence = tracker.cadence(now)
        val current = TempoLibrary.playingKey()
        if (current != null && current != shown) {
            shown = current
            // Played by the run or by hand, it is not chosen again soon.
            played.remove(current)
            played.addLast(current)
            linedUpDuring = null
            handOver = null
            upNext = null
        }
        // The song before is still reported while a new one loads: nothing is chosen over it.
        if (starting != null && (current == starting || now > startingUntil)) starting = null
        if (starting != null) return
        val pace = cadence ?: return
        if (!began) {
            choose(pace)?.let { began = true; startNow(it) }
            return
        }
        if (current == null || !SongPlayer.isPlaying()) return
        val length = SongPlayer.getDuration()
        if (length <= 0L) return
        val left = length - SongPlayer.getCurrentPosition()
        // The sleep timer ends the music with this song: nothing is started after it.
        handOver?.let { if (left <= HAND_OVER_MS && SongPlayer.sleepEndsAt.value != -1L) startNow(it); return }
        if (left <= LINE_UP_MS && linedUpDuring != current) {
            linedUpDuring = current
            choose(pace)?.let { lineUp(it, current) }
        }
    }

    private fun choose(pace: Int): RunSong? = RunPicker.pick(pace, songs, played.toList()).also { noMatch = it == null }

    /** Next in the queue that plays now; a song that queue can't hold waits for the end of this one. */
    private fun lineUp(song: RunSong, during: String) {
        upNext = song
        val file = TempoLibrary.file(song.key)
        if (file != null) {
            if (!LocalPlayer.active.value || !LocalPlayer.enqueue(file, next = true)) handOver = song
            return
        }
        // Spotify's queue, or the local player's when an extension has the song.
        SongPlayer.queueSongs(listOf(songOf(song)), next = true) { added ->
            if (added == 0 && on && linedUpDuring == during) handOver = song
        }
    }

    private fun startNow(song: RunSong) {
        handOver = null
        upNext = null
        val file = TempoLibrary.file(song.key)
        if (file != null) LocalPlayer.play(listOf(file), 0, context = Graph.app.getString(app.myspoti.engine.R.string.outside_run_title))
        else SongPlayer.playSong(song.key, songs = listOf(songOf(song)), alone = true)
        starting = song.key
        startingUntil = SystemClock.elapsedRealtime() + START_MS
        played.remove(song.key)
        played.addLast(song.key)
    }

    private fun songOf(song: RunSong) = SongsModel(
        id = 0, title = song.title, album = "", singer = song.artist, coverUri = "", url = song.key,
        spotifyTrackId = song.key.removePrefix(TRACK),
    )
}
