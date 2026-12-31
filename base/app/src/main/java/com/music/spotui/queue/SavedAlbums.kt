package com.music.spotui.queue

import app.myspoti.api.LibraryFilter
import app.myspoti.api.MediaKind
import app.myspoti.api.best
import app.myspoti.engine.R
import app.myspoti.host.android.Logbook
import app.myspoti.host.android.MyspotiRuntime
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.data.Connection
import com.music.spotui.data.api.Api
import com.music.spotui.data.offline.OfflineCollections
import com.music.spotui.di.Graph
import com.music.spotui.ui.feedback.Feedback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The albums saved in the library, for shuffle by album. */
object SavedAlbums {
    private const val PAGE = 50
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** The albums are being read before the first one plays. */
    var reading by mutableStateOf(false)
        private set

    /** Reads the saved albums and plays them in a random order, each whole. */
    fun shuffle() {
        if (reading) return
        reading = true
        val asked = PlaybackFollow.Asked()
        val owner = QueueStore.owner()
        scope.launch {
            try {
                val offline = Connection.offline
                val albums = withContext(Dispatchers.IO) { if (offline) downloaded() else saved() }
                // Another account, or something else put on meanwhile: a late answer does not play over it.
                if (owner != QueueStore.owner() || asked.overtaken()) return@launch
                when {
                    albums == null -> Feedback.error(Graph.app, R.string.queue_albums_failed) { shuffle() }
                    albums.isEmpty() -> Feedback.show(Graph.app, if (offline) R.string.queue_albums_none_offline else R.string.queue_albums_none, long = true)
                    else -> AlbumRun.shuffle(albums)
                }
            } finally { reading = false }
        }
    }

    /** Every album of the library, all its pages; null when Spotify does not answer and nothing is kept. */
    private suspend fun saved(): List<RunAlbum>? = try {
        val out = ArrayList<RunAlbum>()
        var offset: Int? = 0
        while (offset != null) {
            val page = MyspotiRuntime.api.library.items(filter = LibraryFilter.ALBUMS, offset = offset, limit = PAGE)
            page.items.filter { it.kind == MediaKind.ALBUM }.mapTo(out) {
                RunAlbum(it.uri.substringAfterLast(':'), it.name, it.subtitle.orEmpty(), it.images.best(300)?.url.orEmpty())
            }
            offset = page.nextOffset
        }
        out.distinctBy { it.id }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Logbook.log("albums: the saved albums could not be read: ${error::class.simpleName}")
        Api.HomeCache.libraryRoot?.filter { it.uri.startsWith("spotify:album:") }
            ?.map { RunAlbum(it.spotifyId, it.name, it.artists, it.coverUri) }?.takeIf { it.isNotEmpty() }
    }

    /** Offline: only the albums downloaded whole can be played whole. */
    private fun downloaded(): List<RunAlbum> = OfflineCollections.collections.values
        .filter { it.type == "album" && it.trackIds.isNotEmpty() }
        .map { RunAlbum(it.uri.substringAfterLast(':'), it.name) }
}
