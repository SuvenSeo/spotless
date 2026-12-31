/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.shortcuts

import com.music.spotui.data.local.ListenHistory
import java.util.Calendar
import java.util.TimeZone

/** "What I had on last night": the evening before the last morning, from six until five. */
internal object LastNight {
    private const val FROM_HOUR = 18
    private const val TO_HOUR = 5
    private const val MOST = 60
    private const val TRACK = "spotify:track:"

    /** The evening's first and last instant. Before five in the morning the night is still going: the one before it. */
    fun window(nowMs: Long, zone: TimeZone = TimeZone.getDefault()): LongRange {
        val end = Calendar.getInstance(zone).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, TO_HOUR); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis > nowMs) add(Calendar.DAY_OF_MONTH, -1)
        }
        val start = (end.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -1); set(Calendar.HOUR_OF_DAY, FROM_HOUR) }
        return start.timeInMillis until end.timeInMillis
    }

    /** The songs heard then, in the order they first played, each once. Episodes and phone files are left out. */
    fun songs(listens: List<ListenHistory.Listen>, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): List<ListenHistory.Listen> {
        val night = window(nowMs, zone)
        return listens.filter { it.startedAtMs in night && it.counted && it.episode != true && trackId(it) != null }
            .sortedBy { it.startedAtMs }.distinctBy { trackId(it) }.take(MOST)
    }

    fun trackId(listen: ListenHistory.Listen): String? =
        listen.key.takeIf { it.startsWith(TRACK) }?.removePrefix(TRACK)?.substringBefore('|')?.takeIf { it.length == 22 }
}
