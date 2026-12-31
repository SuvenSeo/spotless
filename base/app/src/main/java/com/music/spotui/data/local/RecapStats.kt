package com.music.spotui.data.local

import java.util.Calendar
import java.util.TimeZone

/** Which stretch of the record a recap sums: the month (or a month gone by), the year, or everything kept. */
enum class RecapPeriod { MONTH, YEAR, ALL }

/** The cards the reel tells, in the order it tells them; one with nothing behind it is absent. */
enum class RecapCard { MINUTES, TRACK, ARTIST, ALBUM, STREAK, MILESTONE, THROWBACK, CLOSING }

/**
 * A run of listening days, and the days the record was allowed to miss. A missed day is frozen —
 * bridged as if it had a listen — at most [freezesPerWindow] time in any rolling [windowDays] days,
 * so one quiet evening does not end a streak but a quiet week does.
 */
data class Streak(
    val longest: Int,
    val longestStartDay: Long?,
    val longestFreezes: Int,
    val current: Int,
    val currentFreezes: Int,
    val freezesPerWindow: Int = 1,
    val windowDays: Int = 7,
)

/** The day that took the most of a window: [dayMs] is its local midnight. */
data class BusiestDay(val dayMs: Long, val minutes: Long, val listens: Int, val top: ListenHistory.Ranked?)

/** What was playing on this day a month or a year ago. [monthsAgo] is 1 for last month, 12 for a year. */
data class Memory(val monthsAgo: Int, val dayMs: Long, val minutes: Long, val listens: Int, val top: ListenHistory.Ranked?)

/** The kinds of figure the milestones count; [YEARS] counts months since the record began. */
enum class MilestoneKind { MINUTES, LISTENS, ARTISTS, STREAK, YEARS }

/** A round number the record has reached ([achieved]) or is on its way to. */
data class Milestone(val kind: MilestoneKind, val value: Long, val achieved: Boolean)

/**
 * One window of the record — a month, a year, or everything kept on the phone — summed for the
 * recap, its dashboard and its reel.
 *
 * Pure: no clock but [build]'s nowMs, no storage, no Context, so the same listens make the same
 * figures anywhere and it is unit-tested on the JVM like [Yearly] and [ListenHistory.weekly].
 *
 * The streak is the one figure measured over the whole record rather than the window: a streak is
 * a habit, and a run that started before the window would otherwise read short.
 */
data class RecapStats(
    val period: RecapPeriod,
    val year: Int,
    /** The month, 1..12, for [RecapPeriod.MONTH]; null otherwise. */
    val month: Int?,
    val startMs: Long,
    val endMs: Long,
    /** The window holds today, so its figures are still growing. */
    val inProgress: Boolean,
    val listens: Int,
    val minutes: Long,
    /** Calendar days of the window that heard at least one listen. */
    val days: Int,
    val uniqueTracks: Int,
    val uniqueArtists: Int,
    val topTracks: List<ListenHistory.Ranked>,
    val topArtists: List<ListenHistory.Ranked>,
    val topAlbums: List<ListenHistory.Ranked>,
    /** Minutes per hour of the day, [0] being midnight to 01:00. */
    val hours: List<Long>,
    val busiestDay: BusiestDay?,
    val streak: Streak,
    val memories: List<Memory>,
    /** The highest round number the record has reached, and the next one ahead. */
    val milestone: Milestone?,
    val nextMilestone: Milestone?,
    /** Minutes per source, off the rows rather than the folded plays (a pause does not change where a listen came from). */
    val bySource: Map<ListenHistory.Source, Long>,
    /** Listens started with no network: they are here, and Spotify's own stats never saw them. */
    val offlineListens: Int,
    /** Listens from a record written before the network flag existed; an import never says, and is not counted here. */
    val unknownNetwork: Int,
    val firstListenMs: Long?,
    val allMinutes: Long,
    val allListens: Int,
    val cards: List<RecapCard>,
) {
    companion object {
        private const val HOURS = 24
        private const val TOP = 10

        /** The round numbers the milestones count, smallest first, one ladder per kind. */
        private val LADDERS: Map<MilestoneKind, LongArray> = mapOf(
            MilestoneKind.MINUTES to longArrayOf(600, 3_000, 10_000, 25_000, 50_000, 100_000, 250_000, 500_000),
            MilestoneKind.LISTENS to longArrayOf(100, 500, 2_500, 10_000, 50_000),
            MilestoneKind.ARTISTS to longArrayOf(50, 200, 1_000, 5_000),
            MilestoneKind.STREAK to longArrayOf(7, 14, 30, 100, 365),
            MilestoneKind.YEARS to longArrayOf(12, 24, 36, 60, 120),
        )

        /** Which milestone makes the better card when two are reached at once. */
        private val CARD_ORDER = listOf(
            MilestoneKind.MINUTES, MilestoneKind.STREAK, MilestoneKind.LISTENS, MilestoneKind.ARTISTS, MilestoneKind.YEARS,
        )

        /**
         * The window [period] around [nowMs]; [monthOffset] steps back whole months for
         * [RecapPeriod.MONTH] (0 is the month being lived, -1 the one before).
         */
        fun build(
            listens: List<ListenHistory.Listen>,
            period: RecapPeriod,
            nowMs: Long,
            monthOffset: Int = 0,
            zone: TimeZone = TimeZone.getDefault(),
        ): RecapStats {
            val local = Local(zone)
            val (startMs, endMs) = local.window(period, nowMs, monthOffset)
            val rows = listens.filter { it.atMs >= startMs && it.atMs < endMs && it.atMs <= nowMs }
            val plays = Yearly.merge(rows)
            val allDays = listens.filter { it.atMs <= nowMs }.map { local.dayNumber(it.atMs) }
            val today = local.dayNumber(nowMs)
            val streak = StreakRules.of(allDays, if (local.contains(nowMs, startMs, endMs)) today else null)
            val allMinutes = listens.sumOf { it.playedMs } / 60_000
            val artists = weightedArtists(plays)
            val memories = memories(listens, nowMs, local)
            val ladder = Ladders(
                minutes = allMinutes,
                listens = listens.size.toLong(),
                artists = allArtists(listens).size.toLong(),
                streak = streak.longest.toLong(),
                months = listens.minOfOrNull { it.atMs }?.let { local.monthsBetween(it, nowMs) } ?: 0L,
            )
            return RecapStats(
                period = period,
                year = local.yearOf(if (period == RecapPeriod.MONTH) startMs else nowMs),
                month = if (period == RecapPeriod.MONTH) local.monthOf(startMs) else null,
                startMs = startMs,
                endMs = endMs,
                inProgress = endMs > nowMs,
                listens = plays.size,
                minutes = plays.sumOf { it.playedMs } / 60_000,
                days = plays.map { local.dayNumber(it.atMs) }.toSet().size,
                uniqueTracks = plays.map { it.key }.toSet().size,
                uniqueArtists = allArtists(plays).size,
                topTracks = topTracks(plays),
                topArtists = artists,
                topAlbums = topAlbums(plays),
                hours = hours(plays, local),
                busiestDay = busiestDay(plays, local),
                streak = streak,
                memories = memories,
                milestone = ladder.best(),
                nextMilestone = ladder.next(),
                bySource = rows.groupBy { it.source }.mapValues { (_, l) -> l.sumOf { it.playedMs } / 60_000 },
                offlineListens = rows.count { it.online == false },
                unknownNetwork = rows.count { it.online == null && !it.imported },
                firstListenMs = listens.minOfOrNull { it.atMs },
                allMinutes = allMinutes,
                allListens = listens.size,
                cards = buildList {
                    add(RecapCard.MINUTES)
                    if (plays.isNotEmpty()) add(RecapCard.TRACK)
                    if (plays.isNotEmpty()) add(RecapCard.ARTIST)
                    if (plays.isNotEmpty()) add(RecapCard.ALBUM)
                    if (streak.longest >= 2) add(RecapCard.STREAK)
                    if (ladder.best() != null) add(RecapCard.MILESTONE)
                    if (memories.isNotEmpty()) add(RecapCard.THROWBACK)
                    add(RecapCard.CLOSING)
                },
            )
        }

        /** The songs played most in [plays], the minutes they took, ties by minutes then name. */
        private fun topTracks(plays: List<ListenHistory.Listen>): List<ListenHistory.Ranked> = plays
            .groupBy { it.key }
            .map { (_, l) ->
                ListenHistory.Ranked(l.first().title, l.first().artist, l.first().cover, l.size, l.sumOf { it.playedMs } / 60_000)
            }
            .sortedWith(compareByDescending<ListenHistory.Ranked> { it.count }.thenByDescending { it.minutes }.thenBy { it.name })
            .take(TOP)

        /** The albums played most, by plays then minutes (an album has one name, so no id is needed). */
        private fun topAlbums(plays: List<ListenHistory.Listen>): List<ListenHistory.Ranked> = plays
            .filter { it.album.isNotBlank() }
            .groupBy { it.album }
            .map { (_, l) ->
                ListenHistory.Ranked(l.first().album, l.first().artist, l.first().cover, l.size, l.sumOf { it.playedMs } / 60_000)
            }
            .sortedWith(compareByDescending<ListenHistory.Ranked> { it.count }.thenByDescending { it.minutes }.thenBy { it.name })
            .take(TOP)

        /**
         * The artists as [Yearly] ranks them: the line's first artist counts the listen whole and
         * each feature [Yearly.FEATURE_WEIGHT] of it, so a guest slot is not a discography.
         */
        private fun weightedArtists(plays: List<ListenHistory.Listen>): List<ListenHistory.Ranked> {
            val weight = HashMap<String, Double>()
            val minutes = HashMap<String, Long>()
            val cover = HashMap<String, String>()
            for (p in plays) {
                val names = allArtistsOf(p)
                names.forEachIndexed { i, name ->
                    weight[name] = (weight[name] ?: 0.0) + if (i == 0) 1.0 else Yearly.FEATURE_WEIGHT
                    minutes[name] = (minutes[name] ?: 0L) + p.playedMs
                    if (cover[name] == null) cover[name] = p.cover
                }
            }
            return weight.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, Double>> { it.value }
                        .thenByDescending { minutes[it.key] ?: 0L }
                        .thenBy { it.key },
                )
                .take(TOP)
                .map {
                    ListenHistory.Ranked(it.key, "", cover[it.key] ?: "", Math.round(it.value).toInt(), (minutes[it.key] ?: 0L) / 60_000)
                }
        }

        private fun allArtistsOf(p: ListenHistory.Listen): List<String> =
            p.artists.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(p.artist.trim()) }.filter { it.isNotBlank() }.distinct()

        private fun allArtists(listens: List<ListenHistory.Listen>): Set<String> =
            listens.flatMap { allArtistsOf(it) }.toSet()

        private fun hours(plays: List<ListenHistory.Listen>, local: Local): List<Long> {
            val ms = LongArray(HOURS)
            for (p in plays) ms[local.hour(p.atMs)] += p.playedMs
            return ms.map { it / 60_000 }
        }

        /** The day with the most minutes on it; the earliest day wins a tie. */
        private fun busiestDay(plays: List<ListenHistory.Listen>, local: Local): BusiestDay? = plays
            .groupBy { local.dayNumber(it.atMs) }
            .map { (day, l) -> Triple(day, l, l.sumOf { it.playedMs }) }
            .sortedWith(compareByDescending<Triple<Long, List<ListenHistory.Listen>, Long>> { it.third }.thenBy { it.first })
            .firstOrNull()
            ?.let { (day, l, _) ->
                val top = l.groupBy { it.key }
                    .map { (_, t) -> ListenHistory.Ranked(t.first().title, t.first().artist, t.first().cover, t.size, t.sumOf { it.playedMs } / 60_000) }
                    .sortedWith(compareByDescending<ListenHistory.Ranked> { it.count }.thenByDescending { it.minutes }.thenBy { it.name })
                    .firstOrNull()
                BusiestDay(local.midnight(l.first().atMs), l.sumOf { it.playedMs } / 60_000, l.size, top)
            }

        /** What was playing on this day a month ago and a year ago; a quiet day leaves no memory. */
        private fun memories(listens: List<ListenHistory.Listen>, nowMs: Long, local: Local): List<Memory> =
            listOf(1, 12).mapNotNull { monthsAgo ->
                val dayMs = local.monthsBefore(nowMs, monthsAgo)
                val onDay = listens.filter { local.dayNumber(it.atMs) == local.dayNumber(dayMs) }
                if (onDay.isEmpty()) return@mapNotNull null
                val top = onDay.groupBy { it.key }
                    .map { (_, t) -> ListenHistory.Ranked(t.first().title, t.first().artist, t.first().cover, t.size, t.sumOf { it.playedMs } / 60_000) }
                    .sortedWith(compareByDescending<ListenHistory.Ranked> { it.count }.thenByDescending { it.minutes }.thenBy { it.name })
                    .firstOrNull()
                Memory(monthsAgo, local.midnight(dayMs), onDay.sumOf { it.playedMs } / 60_000, onDay.size, top)
            }

        /** Every ladder's standing, and which milestone makes the card. */
        private class Ladders(minutes: Long, listens: Long, artists: Long, streak: Long, months: Long) {
            private val values = mapOf(
                MilestoneKind.MINUTES to minutes,
                MilestoneKind.LISTENS to listens,
                MilestoneKind.ARTISTS to artists,
                MilestoneKind.STREAK to streak,
                MilestoneKind.YEARS to months,
            )

            /** Each kind's highest step reached, or null when none is. */
            private val reached: Map<MilestoneKind, Milestone> = values.mapNotNull { (kind, v) ->
                LADDERS.getValue(kind).lastOrNull { it <= v }?.let { kind to Milestone(kind, it, true) }
            }.toMap()

            fun best(): Milestone? = CARD_ORDER.mapNotNull { reached[it] }.maxByOrNull { step(it) }

            /** The nearest step still ahead, across kinds, by how far up its own ladder it is. */
            fun next(): Milestone? = values.flatMap { (kind, v) ->
                LADDERS.getValue(kind).firstOrNull { it > v }?.let { listOf(Milestone(kind, it, false)) } ?: emptyList()
            }.minByOrNull { step(it) }

            private fun step(m: Milestone): Int = LADDERS.getValue(m.kind).indexOf(m.value)
        }

        /** A month's day in a zone: midnight, day numbers, hours, with DST left to Calendar. */
        private class Local(private val zone: TimeZone) {
            private val cal: Calendar = Calendar.getInstance(zone)

            fun window(period: RecapPeriod, nowMs: Long, monthOffset: Int): Pair<Long, Long> = when (period) {
                RecapPeriod.MONTH -> {
                    val start = cal.run {
                        timeInMillis = nowMs
                        add(Calendar.MONTH, monthOffset.coerceAtMost(0))
                        set(Calendar.DAY_OF_MONTH, 1)
                        midnight()
                    }
                    start to cal.run { timeInMillis = start; add(Calendar.MONTH, 1); timeInMillis }
                }
                RecapPeriod.YEAR -> {
                    val start = cal.run {
                        timeInMillis = nowMs
                        set(Calendar.DAY_OF_YEAR, 1)
                        midnight()
                    }
                    start to cal.run { timeInMillis = start; add(Calendar.YEAR, 1); timeInMillis }
                }
                RecapPeriod.ALL -> Long.MIN_VALUE to Long.MAX_VALUE
            }

            fun contains(ms: Long, startMs: Long, endMs: Long) = ms >= startMs && ms < endMs

            /** The local midnight of the day [ms] falls on. */
            fun midnight(ms: Long): Long = cal.run {
                timeInMillis = ms
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                timeInMillis
            }

            private fun Calendar.midnight(): Long = run {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                timeInMillis
            }

            /** The same day of the month [monthsAgo] months back, on a month too short for it its last day. */
            fun monthsBefore(ms: Long, monthsAgo: Int): Long = cal.run {
                timeInMillis = midnight(ms)
                add(Calendar.MONTH, -monthsAgo)
                timeInMillis
            }

            /** Whole months from [fromMs] to [toMs], a day short of the month's own day not counting yet. */
            fun monthsBetween(fromMs: Long, toMs: Long): Long {
                val then = cal.run { timeInMillis = fromMs; get(Calendar.YEAR) * 12 + get(Calendar.MONTH) }
                val now = cal.run { timeInMillis = toMs; get(Calendar.YEAR) * 12 + get(Calendar.MONTH) }
                return (now - then).toLong()
            }

            fun dayNumber(ms: Long): Long = cal.run {
                timeInMillis = ms
                civilDay(get(Calendar.YEAR), get(Calendar.MONTH) + 1, get(Calendar.DAY_OF_MONTH))
            }

            fun yearOf(ms: Long): Int = cal.run { timeInMillis = ms; get(Calendar.YEAR) }

            fun monthOf(ms: Long): Int = cal.run { timeInMillis = ms; get(Calendar.MONTH) + 1 }

            fun hour(ms: Long): Int = cal.run { timeInMillis = ms; get(Calendar.HOUR_OF_DAY) }
        }
    }
}

/**
 * Runs of listening days in [days], counting a missed day as bridged at most [freezesPerWindow]
 * time in any rolling [windowDays]: one quiet evening is forgiven, a quiet week is not.
 */
object StreakRules {
    const val FREEZES_PER_WINDOW = 1
    const val WINDOW_DAYS = 7

    /**
     * [today] is the day being lived, or null when the window does not hold it — then the streak
     * that reaches today has no meaning and is 0. Today itself is still open, so a record with no
     * listen on it yet keeps the streak that ended yesterday.
     */
    fun of(
        days: List<Long>,
        today: Long?,
        freezesPerWindow: Int = FREEZES_PER_WINDOW,
        windowDays: Int = WINDOW_DAYS,
    ): Streak {
        val sorted = days.filter { today == null || it <= today }.distinct().sorted()
        if (sorted.isEmpty()) return Streak(0, null, 0, 0, 0, freezesPerWindow, windowDays)
        val longest = longest(sorted, freezesPerWindow, windowDays)
        val current = today?.let { current(sorted, it, freezesPerWindow, windowDays) } ?: Current(0, 0)
        return Streak(longest.length, longest.start, longest.freezes, current.length, current.freezes, freezesPerWindow, windowDays)
    }

    private class Run(val length: Int, val start: Long?, val freezes: Int)
    private class Current(val length: Int, val freezes: Int)

    private fun longest(sorted: List<Long>, perWindow: Int, windowDays: Int): Run {
        var best = Run(0, null, 0)
        var start = sorted[0]
        var length = 1
        var freezes = 0
        val frozen = ArrayDeque<Long>()
        for (i in 1 until sorted.size) {
            val day = sorted[i]
            val prev = sorted[i - 1]
            if (day == prev + 1) {
                length++
            } else {
                var d = prev + 1
                while (d < day && canFreeze(frozen, d, perWindow, windowDays)) {
                    frozen.addLast(d)
                    freezes++
                    d++
                }
                if (d == day) {
                    length += (day - prev).toInt()
                } else {
                    start = day
                    length = 1
                    freezes = 0
                    frozen.clear()
                }
            }
            if (length > best.length) best = Run(length, start, freezes)
        }
        return best
    }

    private fun current(sorted: List<Long>, today: Long, perWindow: Int, windowDays: Int): Current {
        val days = sorted.toHashSet()
        val frozen = HashSet<Long>()
        var d = today
        var length = 0
        if (d !in days) d--
        while (d >= sorted[0]) {
            if (d in days) {
                length++
                d--
            } else if (length > 0 && frozen.count { it > d && it <= d + windowDays - 1 } < perWindow) {
                // A frozen day is part of the run by definition, so it counts like a listened one.
                frozen.add(d)
                length++
                d--
            } else {
                break
            }
        }
        return Current(length, frozen.size)
    }

    private fun canFreeze(frozen: ArrayDeque<Long>, day: Long, perWindow: Int, windowDays: Int): Boolean {
        while (frozen.isNotEmpty() && frozen.first() <= day - windowDays) frozen.removeFirst()
        return frozen.count { it >= day - windowDays + 1 } < perWindow
    }
}
