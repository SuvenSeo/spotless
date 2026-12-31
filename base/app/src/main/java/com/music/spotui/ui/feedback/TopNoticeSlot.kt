/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.feedback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf

/** What can stand at the top of the screen, the least urgent first. */
internal enum class TopNotice { OFFLINE, PLAYER_BROKEN, RECOVERY }

/** One place at the top of the screen: the most urgent notice stands there, the others wait under it. */
internal object TopNoticeSlot {
    private val wanted = mutableStateListOf<TopNotice>()

    fun want(notice: TopNotice) { wanted += notice }
    fun drop(notice: TopNotice) { wanted -= notice }

    /** No other notice in place comes before [notice]. */
    fun free(notice: TopNotice): Boolean = wanted.none { it > notice }

    val empty: Boolean get() = wanted.isEmpty()
}

/** Whether [notice], which has something to say while [wanted], may show now. */
@Composable
internal fun topNoticeShown(notice: TopNotice, wanted: Boolean): Boolean {
    DisposableEffect(notice, wanted) {
        if (wanted) TopNoticeSlot.want(notice)
        onDispose { if (wanted) TopNoticeSlot.drop(notice) }
    }
    return wanted && TopNoticeSlot.free(notice)
}
