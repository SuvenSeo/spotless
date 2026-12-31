package com.music.spotui.queue

import app.myspoti.engine.R
import app.myspoti.host.android.Logbook
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.api.Api
import com.music.spotui.data.api.LibraryEdits
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.di.Graph
import com.music.spotui.di.Haptics
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.QueueUndo
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.navigation.playlistRoute
import com.music.spotui.shortcuts.HomeShortcuts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the queue panel's tools do with the queue as a whole. */
object QueueTools {
    /** Spotify's ceiling for one request. */
    private const val CHUNK = 100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Rows of Spotify's queue without an id of their own can't be told apart: with one twice, a move could take the wrong copy. */
    private fun movable(rows: List<SongPlayer.QueueItem>): Boolean =
        rows.map { it.uid.ifBlank { it.uri } }.let { it.toSet().size == it.size }

    /** Only the songs added by hand change places; the list they were added to stays as it is. */
    fun shuffleAdded() {
        val rows = SongPlayer.engineQueue.value.queued
        if (rows.size < 2) return
        if (!movable(rows)) return Feedback.show(Graph.app, R.string.queue_shuffle_added_failed, Feedback.Kind.ERROR)
        arrange(QueueRules.dealt(rows))
        Haptics.toggle(true)
        QueueUndo.post(Graph.app.resources.getQuantityString(R.plurals.queue_shuffle_added_done, rows.size, rows.size)) {
            // The songs still there go back to the order they had; one that played meanwhile is gone.
            val left = SongPlayer.engineQueue.value.queued
            val order = rows.map { it.uid to it.uri }
            arrange(left.sortedBy { row -> order.indexOf(row.uid to row.uri).let { if (it < 0) Int.MAX_VALUE else it } })
        }
    }

    private fun arrange(target: List<SongPlayer.QueueItem>) {
        val now = SongPlayer.engineQueue.value
        val moves = QueueRules.moves(now.queued, target)
        if (moves.isEmpty()) return
        // The new order shows at once; Spotify's reports of the steps in between are held back until the last
        // move is done (see SongPlayer.showQueueOrder).
        SongPlayer.showQueueOrder(target, now.nextUp)
        moves.forEach { SongPlayer.reorder(it.item, it.anchor, it.after) }
    }

    /** The songs a playlist can hold: those added by hand, or with [everything] the one playing and all that is listed after it. */
    fun songs(everything: Boolean): List<SongsModel> {
        val q = SongPlayer.engineQueue.value
        return if (!everything) q.queued.map { it.song }
        else listOfNotNull(q.current ?: SongPlayer.djSong) + (q.queued + q.nextUp).map { it.song }
    }

    /** A new playlist on the account named [name], holding [songs] in their order. Only ever called from the listener's own tap on Save. */
    fun save(name: String, songs: List<SongsModel>) {
        val uris = QueueRules.playlistUris(songs)
        if (uris.isEmpty() || name.isBlank()) return
        val session = LibraryIndex.generation
        scope.launch {
            var added = 0
            val uri = withContext(Dispatchers.IO) {
                try {
                    val made = MyspotiRuntime.api.playlists.create(name.trim(), null)
                    for (chunk in uris.chunked(CHUNK)) {
                        if (session != LibraryIndex.generation) break
                        MyspotiRuntime.api.playlists.addTracks(made, chunk)
                        added += chunk.size
                    }
                    made
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Logbook.log("queue: saving it as a playlist failed after $added songs: ${error::class.simpleName}")
                    null
                }
            }
            if (session != LibraryIndex.generation) return@launch
            Api.HomeCache.libraryRoot = null
            LibraryEdits.reloadSoon()
            val res = Graph.app.resources
            when {
                uri != null -> Feedback.show(
                    Graph.app, res.getQuantityString(R.plurals.queue_saved, added, added, name.trim()), Feedback.Kind.SUCCESS,
                    Feedback.Action(Graph.app.getString(R.string.queue_saved_open)) { HomeShortcuts.pending.value = playlistRoute(uri.substringAfterLast(':'), name.trim()) },
                )
                added > 0 -> Feedback.show(Graph.app, Graph.app.getString(R.string.queue_saved_partly, added, uris.size), Feedback.Kind.ERROR, long = true)
                else -> Feedback.show(Graph.app, R.string.queue_save_failed, Feedback.Kind.ERROR, long = true)
            }
        }
    }
}
