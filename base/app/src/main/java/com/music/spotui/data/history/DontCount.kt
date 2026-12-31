/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.history

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.spotui.di.Graph
import kotlinx.coroutines.delay
import java.util.Calendar
import java.util.TimeZone

/** A stretch of time whose plays are not counted, [fromMs] up to [toMs]. */
internal data class QuietSpan(val fromMs: Long, val toMs: Long)

/** The rules of "Don't count this", apart from the phone so they are tested on the JVM. */
internal object DontCountRules {
    /** On and off again within this is a slip of the finger, not a wish: the song playing still counts. */
    const val SLIP_MS = 10_000L
    /** The hour "until tomorrow" ends at: a party that runs past midnight is still tonight. */
    private const val MORNING_HOUR = 6
    private const val HOUR_MS = 3_600_000L
    /** Enough for years of evenings; the oldest go first. */
    private const val KEPT = 500

    /**
     * Whether any part of a play from [startMs] to [endMs] was inside a span. A play that was
     * already going when the switch came on is out too: it is the one the person wanted out.
     */
    fun covers(spans: List<QuietSpan>, startMs: Long, endMs: Long): Boolean =
        spans.any { startMs < it.toMs && endMs > it.fromMs }

    /** The next six in the morning that is at least an hour away. */
    fun tomorrow(nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(zone).run {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, MORNING_HOUR); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (timeInMillis < nowMs + HOUR_MS) add(Calendar.DAY_OF_MONTH, 1)
        timeInMillis
    }

    /** [spans] with one more, unless it was a slip. */
    fun close(spans: List<QuietSpan>, fromMs: Long, toMs: Long): List<QuietSpan> =
        if (toMs - fromMs < SLIP_MS) spans else (spans + QuietSpan(fromMs, toMs)).takeLast(KEPT)

    fun encode(spans: List<QuietSpan>): String = spans.joinToString(",") { "${it.fromMs}-${it.toMs}" }

    fun decode(text: String): List<QuietSpan> = text.split(',').mapNotNull { part ->
        val from = part.substringBefore('-').toLongOrNull() ?: return@mapNotNull null
        val to = part.substringAfter('-', "").toLongOrNull() ?: return@mapNotNull null
        QuietSpan(from, to).takeIf { to > from }
    }
}

/**
 * "Don't count this": while it is on, what plays stays out of the listening record and is not
 * scrobbled, and so out of recap, streaks, the DJ's lines and everything else read from them.
 * It can end by itself. Spotify is not told and still sees the plays, and the switch says so.
 *
 * The times it was on are kept on the phone, so importing Spotify's own history later does not
 * bring those plays back.
 */
object DontCount {
    private const val PREF = "dont_count"
    private const val SINCE = "since"
    private const val UNTIL = "until"
    private const val SPANS = "spans"

    /** On since [sinceMs]; [untilMs] is when it ends by itself, null when only the person ends it. */
    data class On(val sinceMs: Long, val untilMs: Long?)

    /** Null only where there is no app behind the screens (a preview): the switch is simply off there. */
    private fun prefs(): SharedPreferences? = runCatching { Graph.app.getSharedPreferences(PREF, Context.MODE_PRIVATE) }.getOrNull()

    private var spans: List<QuietSpan> = DontCountRules.decode(prefs()?.getString(SPANS, "").orEmpty())

    /** What the switch was left at; read through [now], which knows when its time is up. */
    private var state by mutableStateOf(kept())

    private fun kept(): On? {
        val p = prefs() ?: return null
        val since = p.getLong(SINCE, 0L).takeIf { it > 0L } ?: return null
        return On(since, p.getLong(UNTIL, 0L).takeIf { it > 0L })
    }

    /** On right now, or null. A switch whose time has run out is put away here. */
    @Synchronized fun now(nowMs: Long = System.currentTimeMillis()): On? {
        val on = state ?: return null
        val until = on.untilMs
        if (until != null && nowMs >= until) { end(until); return null }
        return on
    }

    /** Turns it on, or changes when it ends. Null [untilMs]: until it is turned off by hand. */
    @Synchronized fun turnOn(untilMs: Long?, nowMs: Long = System.currentTimeMillis()) {
        val since = now(nowMs)?.sinceMs ?: nowMs
        state = On(since, untilMs)
        prefs()?.edit()?.putLong(SINCE, since)?.putLong(UNTIL, untilMs ?: 0L)?.apply()
    }

    @Synchronized fun turnOff(nowMs: Long = System.currentTimeMillis()) {
        if (now(nowMs) != null) end(nowMs)
    }

    private fun end(atMs: Long) {
        val on = state ?: return
        spans = DontCountRules.close(spans, on.sinceMs, atMs)
        state = null
        prefs()?.edit()?.remove(SINCE)?.remove(UNTIL)?.putString(SPANS, DontCountRules.encode(spans))?.apply()
    }

    /** Whether a play from [startMs] to [endMs] met the switch while it was on. */
    @Synchronized fun covers(startMs: Long, endMs: Long): Boolean {
        val on = now()
        val all = if (on == null) spans else spans + QuietSpan(on.sinceMs, on.untilMs ?: Long.MAX_VALUE)
        return DontCountRules.covers(all, startMs, endMs)
    }

    /** What the screens show: the switch now, redrawn when it changes and when its time is up. */
    @Composable fun shown(): On? {
        val on = state
        val until = on?.untilMs
        LaunchedEffect(until) {
            if (until == null) return@LaunchedEffect
            // A long wait is taken in steps: the phone's clock can be set while it sleeps.
            while (now() != null) delay((until - System.currentTimeMillis()).coerceIn(250L, 30_000L))
        }
        return on?.takeIf { until == null || System.currentTimeMillis() < until }
    }
}
