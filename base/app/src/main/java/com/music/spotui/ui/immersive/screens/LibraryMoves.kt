/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.referentialEqualityPolicy
import com.music.spotui.ui.components.movePreview
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.music.spotui.ui.look.rememberFluidMotion
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import app.myspoti.engine.R
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.local.LibraryOrder

/** A drag is a preview until an actual drop. A cancelled gesture, a hold, or a move
 * back to the starting slot must not silently replace the user's sort with Custom. */
internal class LibraryMoves(
    entries: List<LibraryEntry>,
    private val level: String?,
    private val fixed: Int,
    private val persist: (String, List<String>) -> Unit = LibraryOrder::saveCustom,
) {
    private var saved = entries.distinctBy(LibraryOrder::key)
    val rows = mutableStateOf(saved, referentialEqualityPolicy())

    fun canMove(from: Int, to: Int): Boolean {
        val items = rows.value
        return level != null && from != to && from in fixed until items.size && to in fixed until items.size &&
            items[from].pinned == items[to].pinned
    }

    fun move(from: Int, to: Int): Boolean {
        if (!canMove(from, to)) return false
        rows.value = movePreview(rows.value, from, to)
        return true
    }

    fun finish(completed: Boolean): Boolean {
        if (!completed || level == null || rows.value == saved) {
            rows.value = saved
            return false
        }
        saved = rows.value.toList()
        rows.value = saved
        persist(level, saved.drop(fixed).map(LibraryOrder::key))
        return true
    }
}

/** A new filter, sort, folder or refresh cancels the old pointerInput, not a drop of stale rows. */
@Composable
internal fun rememberLibraryMoves(entries: List<LibraryEntry>, level: String?, pinned: Int): LibraryMoves {
    val fluid = rememberFluidMotion()
    val app = LocalContext.current.applicationContext
    return remember(entries, level, pinned, LibraryOrder.sort, fluid, app) {
        if (!fluid) LibraryMoves(entries, level, pinned)
        else LibraryMoves(entries, level, pinned) { at, keys ->
            showLocalUndo(app, R.string.fluid_library_moved, saveOrderWithUndo(at, keys))
        }
    }
}

@Composable
internal fun Modifier.libraryMoveActions(moves: LibraryMoves, index: Int, key: String, dragging: Boolean): Modifier {
    val earlier = stringResource(R.string.immersive_queue_move_earlier)
    val later = stringResource(R.string.immersive_queue_move_later)
    fun move(to: Int): Boolean {
        val item = moves.rows.value.getOrNull(index) ?: return false
        return LibraryOrder.key(item) == key && moves.move(index, to) && moves.finish(completed = true)
    }
    return semantics {
        customActions = if (dragging) emptyList() else buildList {
            if (moves.canMove(index, index - 1)) add(CustomAccessibilityAction(earlier) { move(index - 1) })
            if (moves.canMove(index, index + 1)) add(CustomAccessibilityAction(later) { move(index + 1) })
        }
    }
}
