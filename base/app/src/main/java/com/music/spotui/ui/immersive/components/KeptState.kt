/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel

/** Holds what a page has read for as long as the page is on the back stack. */
class PageKeep : ViewModel() {
    private val kept = HashMap<String, Any>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(key: String, create: () -> T): T = kept.getOrPut(key, create) as T
}

/**
 * Something the page built once and finds again when Back returns to it. `remember` starts over
 * there: a page that then shows its placeholder rows for a moment has a list too short for the
 * place it was left at, so it opens at its top and the cover has no row to go back to.
 */
@Composable
internal fun <T : Any> rememberKept(key: String, create: () -> T): T {
    val keep: PageKeep = viewModel(key = "page-keep")
    return remember(keep, key) { keep.get(key, create) }
}

/**
 * The last thing worked out off the main thread, handed back only for the very same inputs: a list
 * or a map has to be the same object, anything else has to be equal. Main thread only.
 */
internal class KeptWork<T : Any> {
    private var inputs: List<Any?>? = null
    private var result: T? = null

    fun put(result: T, vararg from: Any?) {
        inputs = from.toList()
        this.result = result
    }

    fun take(vararg from: Any?): T? {
        val made = inputs ?: return null
        if (made.size != from.size) return null
        for (i in from.indices) {
            val a = made[i]
            val b = from[i]
            val same = a === b || (a !is Collection<*> && a !is Map<*, *> && a == b)
            if (!same) return null
        }
        return result
    }
}
