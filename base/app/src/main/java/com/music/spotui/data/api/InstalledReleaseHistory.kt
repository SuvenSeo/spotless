/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import android.content.Context
import app.myspoti.engine.BuildConfig

/** Version of this install, kept locally across upgrades. Old builds may never have recorded it. */
internal object InstalledReleaseHistory {
    private const val PREF = "spotless_release_history"
    private const val CURRENT = "observed_version"
    private const val PREVIOUS = "previous_version"

    fun observe(context: Context, running: String = BuildConfig.VERSION_NAME) {
        if (!ReleaseHistory.stable(running)) return
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val seen = (prefs.all[CURRENT] as? String)?.takeIf(ReleaseHistory::stable)
        if (seen == running) return
        val previous = seen?.takeIf { UpdateChecker.isNewer(running, it) }
        prefs.edit().putString(CURRENT, running).putString(PREVIOUS, previous).apply()
    }

    fun previous(context: Context, running: String = BuildConfig.VERSION_NAME): String? {
        val values = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).all
        if (values[CURRENT] != running) return null
        return (values[PREVIOUS] as? String)?.takeIf { ReleaseHistory.stable(it) && UpdateChecker.isNewer(running, it) }
    }
}
