/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.pages

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateMapOf
import app.myspoti.engine.R
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.offline.OfflineCollections
import com.music.spotui.ui.feedback.Feedback

/**
 * Downloads swiped away: hidden at once, their files deleted only once the Undo has gone. Getting a
 * file back means downloading it again, so a slip of the thumb must not cost it. If the app is
 * closed meanwhile the file simply stays. Main thread only.
 */
internal object DownloadRemovals {
    /** A little longer than the card with the Undo stays up (see Feedback.Message.showMs). */
    private const val DELETE_AFTER_MS = 6_500L

    private val main = Handler(Looper.getMainLooper())
    private val waiting = HashMap<String, Runnable>()

    /** Swiped away, not deleted yet: the lists leave these out. */
    val hidden = mutableStateMapOf<String, Boolean>()

    /** False when a downloaded list still holds the song: it stays, and the message names the list. */
    fun remove(context: Context, trackId: String): Boolean {
        val app = context.applicationContext
        if (OfflineCollections.collections.values.any { trackId in it.trackIds }) {
            OfflineCollections.removeSong(trackId)
            Feedback.show(app, OfflineCollections.keptMessage(app, trackId))
            return false
        }
        waiting.remove(trackId)?.let(main::removeCallbacks)
        // Another account's downloads may be in place by the time this runs.
        val account = LibraryIndex.generation
        hidden[trackId] = true
        val delete = Runnable {
            waiting.remove(trackId)
            if (account == LibraryIndex.generation) OfflineCollections.removeSong(trackId)
            hidden.remove(trackId)
        }
        waiting[trackId] = delete
        main.postDelayed(delete, DELETE_AFTER_MS)
        Feedback.show(
            app, app.getString(R.string.toast_undownload),
            action = Feedback.Action(app.getString(R.string.undo)) {
                waiting.remove(trackId)?.let(main::removeCallbacks)
                hidden.remove(trackId)
            },
        )
        return true
    }
}
