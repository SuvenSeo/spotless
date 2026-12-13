package com.music.spotui.di

import android.widget.Toast
import app.myspoti.engine.R
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.api.Response
import com.music.spotui.ui.components.QueueUndo
import com.music.spotui.ui.screens.TrackOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Play next" / "Add to queue" on a playlist, an album or Liked Songs. The songs are the whole
 * list (a big playlist that has not finished loading is read to its end first), in the order the
 * list is played in (the user's sort for it), and [SongPlayer.queueSongs] sends each to the queue
 * that can play it. Runs in the app's own scope: closing the menu does not cancel it.
 *
 * Like the single-song action, nothing is started when nothing plays: Spotify keeps the queued
 * songs for the next play.
 */
object CollectionQueue {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val READ_MS = 120_000L

    /** [known]: the page on screen; used as it is when complete, else the list is read from [uri]. */
    fun queue(uri: String, next: Boolean, known: ContextPageModel? = null) {
        val app = Graph.app
        scope.launch {
            val shown = known?.takeIf { it.complete }
            if (shown == null) withContext(Dispatchers.Main) { com.music.spotui.ui.feedback.Feedback.show(app, R.string.add_collection_reading) }
            val songs = shown?.tracks ?: read(uri)
            val list = songs?.let { TrackOrder.load(app, uri).apply(it) }.orEmpty()
            if (list.isEmpty()) {
                withContext(Dispatchers.Main) { com.music.spotui.ui.feedback.Feedback.show(app, if (songs == null) R.string.page_load_failed else R.string.queue_list_none) }
                return@launch
            }
            SongPlayer.queueSongs(list, next) { count ->
                val text = if (count == 0) app.getString(R.string.queue_list_none)
                    else app.resources.getQuantityString(if (next) R.plurals.queue_list_next else R.plurals.queue_list_added, count, count)
                com.music.spotui.ui.feedback.Feedback.show(app, text)
            }
        }
    }

    /**
     * Left swipe in a queue page: [item] to the front of the queue, the song this one plays next.
     * The move is the one a drag to the top of the queue makes — [SongPlayer.reorder] before the
     * queue's first row for a row already queued, [SongPlayer.moveToQueueFront] for one still in
     * "next from". Shown at once through [SongPlayer.showQueueOrder]: Spotify reports a move late
     * and in steps, and the row would appear back where it was before it landed.
     */
    fun playNext(item: SongPlayer.QueueItem) {
        val shown = SongPlayer.engineQueue.value
        val seat = shown.queued.indexOf(item)
        // Already next to play: the row does not travel (see QueueRowSwipe).
        if (seat == 0) return
        val move: () -> Unit
        val undo: () -> Unit
        if (seat > 0) {
            val target = shown.queued.firstOrNull { it != item } ?: return
            val before = shown.queued[seat - 1]
            move = { SongPlayer.reorder(item, target, after = false) }
            undo = { SongPlayer.reorder(item, before, after = true) }
        } else {
            move = { SongPlayer.moveToQueueFront(item) }
            // Spotify has no move from the queue back into the context: the Undo takes the row out of
            // the queue again, and the engine lists it once more in "Next from", at its own place.
            undo = { SongPlayer.removeFromQueue(item) }
        }
        move()
        SongPlayer.showQueueOrder(listOf(item) + shown.queued.filterNot { it == item }, shown.nextUp.filterNot { it == item })
        QueueUndo.post(Graph.app.getString(R.string.queue_swipe_playing_next), undo)
    }

    /** Right swipe in a queue page: [item] out of the queue, with the one Undo that puts it back. */
    fun remove(item: SongPlayer.QueueItem, before: SongPlayer.QueueItem?) {
        if (item.provider == SongPlayer.LOCAL) {
            val undo = SongPlayer.removeLocalForUndo(item) ?: return
            QueueUndo.post(Graph.app.getString(R.string.queue_swipe_removed), undo)
            return
        }
        SongPlayer.removeFromQueue(item)
        QueueUndo.post(Graph.app.getString(R.string.queue_swipe_removed)) { restore(item, before) }
    }

    /**
     * A removed row back where it was: added again, then placed before the queued row it ran ahead
     * of. Only the queue takes a song back by position — a "Next from" row comes back in the queue,
     * not in the context it came from, so it is restored from [before] alone when it had one.
     */
    private fun restore(item: SongPlayer.QueueItem, before: SongPlayer.QueueItem?) {
        SongPlayer.queueSongs(listOf(item.song), next = false) { }
        before?.let { SongPlayer.reorder(item, it, after = false) }
    }

    /** "Clear queue", once the confirmation is answered: the queued rows go, and the one Undo brings them back in order. */
    fun clearQueue() {
        val cleared = SongPlayer.engineQueue.value.queued
        if (cleared.isEmpty()) return
        SongPlayer.clearQueue()
        QueueUndo.post(Graph.app.getString(R.string.queue_swipe_cleared)) {
            SongPlayer.queueSongs(cleared.map { it.song }, next = false) { }
        }
    }

    /** Every song of the playlist, album or Liked Songs [uri]; null when it cannot be read. */
    private suspend fun read(uri: String): List<SongsModel>? {
        val api = Graph.api
        val id = uri.substringAfterLast(':')
        val flow = when {
            uri.startsWith("spotify:album:") -> api.getAlbumPage(id)
            uri == "spotify:collection:tracks" -> api.getLikedPage()
            uri.startsWith("spotify:playlist:") -> api.getPlaylistPage(id)
            else -> return null
        }
        val last = withTimeoutOrNull(READ_MS) { flow.first { it is Response.Error || (it is Response.Success && it.data.complete) } }
        return (last as? Response.Success)?.data?.tracks
    }
}
