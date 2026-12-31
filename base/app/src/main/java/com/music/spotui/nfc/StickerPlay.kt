/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.nfc

import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.music.spotui.data.Connection
import com.music.spotui.data.api.Response
import com.music.spotui.data.entity.ContextPageModel
import com.music.spotui.data.offline.OfflineCollections
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.preferences.StrictLosslessPref
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.feedback.Feedback
import com.music.spotui.ui.immersive.screens.homeStartCandidates
import com.music.spotui.ui.screens.ContextViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Plays the album or playlist of a touched sticker, as the play button of its page does. */
object StickerPlay {
    /** The player may still be starting: the sticker can be what opened the app. */
    private const val READY_MS = 30_000L
    private const val READ_MS = 20_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var starting: Job? = null

    /** Called on the main thread, once per touch. [uri] comes from [NfcSticker.toPlay]. */
    fun start(uri: String) {
        // A phone resting on its sticker is found again each time it is unlocked: the album goes on where it is.
        if (SongPlayer.nowPlaying.value.contextUri == uri && Graph.currentSongState.playingState.value) return
        starting?.cancel()
        // Play, pause or another song asked for while this one is read: that is what was wanted last.
        val asked = SongPlayer.playbackIntentVersion
        starting = scope.launch {
            val offline = Connection.offline
            if (!offline && withTimeoutOrNull(READY_MS) { MyspotiRuntime.api.ready.first { it } } == null) {
                if (asked == SongPlayer.playbackIntentVersion) Feedback.error(Graph.app, R.string.outside_action_not_ready)
                return@launch
            }
            val page = withContext(Dispatchers.IO) { if (offline) OfflineCollections.offlinePage(uri) else read(uri) }
            if (asked != SongPlayer.playbackIntentVersion) return@launch
            val strict = StrictLosslessPref.onlyOn
            val songs = page?.let { list -> homeStartCandidates(list, offline) { OfflineStore.isPlayableDownload(it, strict) } }.orEmpty()
            if (page == null || songs.isEmpty()) {
                Feedback.error(Graph.app, if (offline) R.string.home_edition_offline else R.string.home_edition_unavailable)
                return@launch
            }
            ContextViewModel().play(page, if (Graph.currentSongState.shuffle.value) songs.random() else songs.first())
        }
    }

    /** The whole list as its page has it; the copy kept on the phone when Spotify does not answer. */
    private suspend fun read(uri: String): ContextPageModel? {
        val id = uri.substringAfterLast(':')
        val answer = withTimeoutOrNull(READ_MS) {
            try {
                val pages = if (uri.startsWith("spotify:album:")) Graph.api.getAlbumPage(id) else Graph.api.getPlaylistPage(id)
                pages.firstOrNull { it is Response.Error || it is Response.Success && it.data.complete }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        return (answer as? Response.Success)?.data?.takeIf { it.tracks.isNotEmpty() } ?: OfflineCollections.offlinePage(uri)
    }
}
