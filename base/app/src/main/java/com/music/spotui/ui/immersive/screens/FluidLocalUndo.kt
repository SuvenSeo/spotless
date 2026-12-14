/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.content.Context
import androidx.annotation.StringRes
import app.myspoti.engine.R
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.local.LibraryOrder
import com.music.spotui.ui.feedback.Feedback

/** A local, single-use reversal. Never replay a stale snapshot over a new edit or another profile. */
internal class LocalUndo(
    private val unchanged: () -> Boolean,
    private val restore: () -> Unit,
    private val session: () -> Long? = { LibraryIndex.session ?: -LibraryIndex.generation },
) {
    private val owner = session()
    private var used = false

    /** Called on the UI thread, like the original edit. */
    fun tryRestore(): Boolean {
        if (used) return false
        used = true
        if (owner != session() || !unchanged()) return false
        restore()
        return true
    }
}

/** Before a move the sort might not even be Custom. Keep the saved order too, not a
 * filtered screen snapshot: it can contain currently unavailable rows and pinned items. */
internal fun saveOrderWithUndo(level: String, keys: List<String>): LocalUndo {
    val before = LibraryOrder.custom(level)
    val sort = LibraryOrder.sort
    LibraryOrder.saveCustom(level, keys)
    val change = LibraryOrder.version
    return LocalUndo(
        unchanged = { LibraryOrder.version == change && LibraryOrder.custom(level) == keys },
        restore = {
            LibraryOrder.saveCustom(level, before)
            if (sort != LibraryOrder.Sort.CUSTOM) LibraryOrder.choose(sort)
        },
    )
}

/** Use the existing accessible glass card, never a second competing overlay.
 * No account write is deferred, reissued or undone here. */
internal fun showLocalUndo(app: Context, @StringRes message: Int, undo: LocalUndo) {
    Feedback.show(
        app, message,
        action = Feedback.Action(app.getString(R.string.undo)) {
            if (!undo.tryRestore()) Feedback.show(app, R.string.fluid_undo_expired)
        },
    )
}
