/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.history

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.myspoti.host.android.Logbook
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.local.ListenHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.FilterInputStream
import java.io.InputStream

/**
 * Imports Spotify's "Extended streaming history" from the files the person picked. It runs apart
 * from the page that started it, so leaving the page does not stop it, and only one runs at a
 * time. The files are read where they are: nothing is copied, unpacked or uploaded.
 */
object HistoryImporter {
    enum class Problem { NOT_HISTORY, SHORT_HISTORY, UNREADABLE, NOT_SAVED }

    sealed interface State {
        data object Idle : State
        /** [fraction] of the files read, null while their size is not known. */
        data class Reading(val fraction: Float?, val plays: Int) : State
        data object Joining : State
        data class Done(
            val added: Int, val alreadyHere: Int, val short: Int, val privateSession: Int, val paused: Int,
            /** A file broke off part of the way: what was read of it is in. */
            val incomplete: Boolean,
        ) : State
        data class Failed(val problem: Problem) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    /** Goes up when plays were joined or taken out, so a page showing the record reads it again. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    val running: Boolean get() = job?.isActive == true

    @Synchronized fun start(context: Context, files: List<Uri>) {
        if (running || files.isEmpty()) return
        val app = context.applicationContext
        val account = LibraryIndex.ownerKey
        _state.value = State.Reading(null, 0)
        job = scope.launch {
            _state.value = try {
                readAndJoin(app, files, account)
            } catch (e: CancellationException) {
                _state.value = State.Idle
                throw e
            } catch (e: Exception) {
                Logbook.log("history import stopped: ${e.javaClass.simpleName}")
                State.Failed(Problem.UNREADABLE)
            } catch (e: OutOfMemoryError) {
                Logbook.log("history import stopped: out of memory")
                State.Failed(Problem.UNREADABLE)
            }
        }
    }

    /** Stops a running import. Nothing was joined yet: the record is as it was. */
    @Synchronized fun cancel() { job?.cancel() }

    /** The page has shown how it went. */
    fun seen() { if (!running) _state.value = State.Idle }

    private fun CoroutineScope.readAndJoin(app: Context, files: List<Uri>, account: String?): State {
        // The record must be the signed-in account's own, or the plays would join someone else's.
        if (account == null || ListenHistory.account() != account) return State.Failed(Problem.NOT_SAVED)
        val sizes = files.map { size(app, it) }
        val total = if (sizes.any { it == null }) 0L else sizes.sumOf { it ?: 0L }
        var read = 0L
        var plays = 0
        fun show() {
            ensureActive()
            _state.value = State.Reading(if (total > 0L) (read.toFloat() / total).coerceIn(0f, 1f) else null, plays)
        }
        val reader = SpotifyHistoryReader(DontCount::covers) { plays = it; show() }
        for (file in files) {
            ensureActive()
            val stream = runCatching { app.contentResolver.openInputStream(file) }.getOrNull()
                ?: return State.Failed(Problem.UNREADABLE)
            stream.use { input -> reader.read(Counting(input) { read += it }.buffered(BUFFER)) }
        }
        if (reader.files == 0 && reader.plays.isEmpty()) return State.Failed(
            when {
                reader.shortKind -> Problem.SHORT_HISTORY
                else -> Problem.NOT_HISTORY
            },
        )
        ensureActive()
        _state.value = State.Joining
        val joined = ListenHistory.addImported(account, reader.plays) ?: return State.Failed(Problem.NOT_SAVED)
        changed()
        scope.launch { HistoryCovers.findMostPlayed() }
        return State.Done(
            added = joined.added, alreadyHere = joined.alreadyHere, short = reader.short,
            privateSession = reader.privateSession, paused = reader.paused, incomplete = reader.broken > 0,
        )
    }

    /** Takes the imported plays out again; false when the record is another account's by now or the file would not go. */
    fun remove(done: (Boolean) -> Unit) {
        val account = LibraryIndex.ownerKey
        scope.launch {
            val ok = !running && account != null && ListenHistory.removeImported(account)
            if (ok) changed()
            kotlinx.coroutines.withContext(Dispatchers.Main) { done(ok) }
        }
    }

    private fun changed() {
        // Ask, Smart Downloads and the library's "most played" read their counts from the index.
        LibraryIndex.refreshListening()
        _changes.value++
    }

    private fun size(context: Context, uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            val column = c.getColumnIndex(OpenableColumns.SIZE)
            if (column >= 0 && c.moveToFirst() && !c.isNull(column)) c.getLong(column).takeIf { it > 0L } else null
        }
    }.getOrNull()

    private const val BUFFER = 64 * 1024

    /** Counts the bytes as they are read, for the progress bar. */
    private class Counting(input: InputStream, private val onRead: (Int) -> Unit) : FilterInputStream(input) {
        override fun read(): Int = super.read().also { if (it >= 0) onRead(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) onRead(it) }
        override fun markSupported(): Boolean = false
    }
}
