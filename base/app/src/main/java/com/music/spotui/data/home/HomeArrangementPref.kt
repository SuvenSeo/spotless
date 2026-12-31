/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.home

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.di.Graph

/** The saved [HomeArrangement], read by Home as state: a change shows the moment it is made. */
object HomeArrangementPref {
    private const val KEY = "home_arrangement"
    private fun prefs(context: Context) = context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    var current by mutableStateOf(read(Graph.app))
        private set

    // A damaged import (a value of another type) must not stop Home from opening.
    internal fun read(context: Context): HomeArrangement =
        HomeArrangement.decoded(prefs(context).all[KEY] as? String)

    fun set(context: Context, next: HomeArrangement) {
        if (next == current) return
        prefs(context).edit().apply { if (next.active) putString(KEY, next.encoded()) else remove(KEY) }.apply()
        current = next
    }
}
