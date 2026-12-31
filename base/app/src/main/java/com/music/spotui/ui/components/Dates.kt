package com.music.spotui.ui.components

import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The date shapes the lists print, built once. A formatter compiled inside a row's composition is a
 * regex parse and a pattern build per row per scroll pass; these are the same strings, made at the
 * one locale the app runs in.
 */
internal object Dates {
    val dayMonth: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()) }
    val dayMonthYear: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()) }
    val hourMinute: DateTimeFormatter by lazy { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }
}

/**
 * Dates and times as the phone itself writes them (its order, its month names, its 12 or 24 hour
 * clock), for the Immersive look. The patterns are kept until the phone's language changes.
 */
internal object PhoneDates {
    private val formats = java.util.concurrent.ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()

    private fun of(fields: String): DateTimeFormatter = Locale.getDefault().let { locale ->
        formats.getOrPut(fields to locale) {
            DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, fields), locale)
        }
    }

    /** "5 Dec" or "Dec 5"; with the year when it is not this one. */
    fun day(date: java.time.LocalDate): String =
        of(if (date.year == java.time.LocalDate.now().year) "dMMM" else "dMMMy").format(date)

    /** A release date as Spotify gives it ("2025-12-05", "2025-12" or "2025") in the phone's words; as it came when it is none of those. */
    fun release(iso: String): String = runCatching {
        when (iso.length) {
            10 -> of("dMMMy").format(java.time.LocalDate.parse(iso))
            7 -> of("MMMy").format(java.time.YearMonth.parse(iso))
            else -> iso
        }
    }.getOrDefault(iso)

    fun time(context: android.content.Context, atMs: Long): String =
        android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(atMs))

    /** [minutes] after midnight as a time of day. */
    fun clock(context: android.content.Context, minutes: Int): String {
        val day = 24 * 60
        val m = ((minutes % day) + day) % day
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, m / 60); set(java.util.Calendar.MINUTE, m % 60)
        }
        return android.text.format.DateFormat.getTimeFormat(context).format(cal.time)
    }

    /** "1 hr 5 min" in the phone's language. */
    fun duration(minutes: Long): String {
        val format = android.icu.text.MeasureFormat.getInstance(Locale.getDefault(), android.icu.text.MeasureFormat.FormatWidth.SHORT)
        val hour = android.icu.util.Measure(minutes / 60, android.icu.util.MeasureUnit.HOUR)
        val minute = android.icu.util.Measure(minutes % 60, android.icu.util.MeasureUnit.MINUTE)
        return if (minutes >= 60) format.formatMeasures(hour, minute) else format.formatMeasures(minute)
    }
}
