package com.music.spotui.audio.karaoke

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt

/**
 * A line as the scorer sees it: when it is sung and where its words begin. Deliberately its own
 * small type rather than the stage's [com.music.spotui.ui.immersive.lyrics.KaraokeLine], so the
 * scoring runs on the JVM with no Android or Compose anywhere near it.
 */
data class ScoreLine(
    val startMs: Long,
    val endMs: Long,
    val wordStarts: List<Long>,
    /** The word times were spread across the line by the app, not timed by the source. */
    val interpolated: Boolean,
)

/** What a sung line came to. */
enum class LineGrade { GOOD, CLOSE, MISSED }

/**
 * One line's result. [complete] is false while the line is still being sung: the stage shows a
 * live verdict that settles when its window closes.
 */
data class LineScore(
    val index: Int,
    val rhythm: Int,
    val pitch: Int,
    val total: Int,
    val grade: LineGrade,
    val complete: Boolean,
)

/** The twelve pitch-class names, from C. */
internal val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

/** The key a take was sung in: a tonic pitch class (0 = C) and whether it was minor. */
data class SongKey(val tonic: Int, val minor: Boolean) {
    val noteName: String get() = NOTE_NAMES[tonic]
}

/** Everything the strip and the end card show: the running song score and how the lines came out. */
data class SongScore(
    val total: Int,
    val rhythm: Int,
    val pitch: Int,
    val lines: Int,
    val good: Int,
    val close: Int,
    val missed: Int,
    val key: SongKey?,
) {
    val sung: Boolean get() = lines > 0
}

/**
 * Scores a karaoke take against what the app can actually know.
 *
 * Myspoti has no score for the song — no notes, no melody, nothing but word timings — so a score
 * against "the right notes" would be invented. What is measurable is consistency, and that is what
 * this scores:
 *
 * - **Pitch** is how much of the line was sung at all (coverage), how much of it sat near a note
 *   of the key the take itself is in (intonation), and how steady the held notes were, frame to
 *   frame (steadiness). The key is inferred from the singer's own frames (Krumhansl–Kessler), so
 *   the pitch score says "you held a steady, in-tune pitch in the key you were singing", not "you
 *   sang the record's melody".
 * - **Rhythm** is the share of the line's word entries the singer was sounding at, within
 *   [RHYTHM_TOLERANCE_MS] of each word's timing — the app knows those times, so this one is real.
 *
 * Frames arrive at the mic's pace (25 a second); everything is taken from the song's clock, so a
 * seek mid-line simply loses that line's frames rather than shifting the rest.
 */
class KaraokeScorer(private val lines: List<ScoreLine>) {
    private class Frame(val positionMs: Long, val hz: Double?, val clarity: Double)

    private val frames = ArrayList<Frame>()
    private var lastPositionMs = 0L
    private var ordered = true

    /** One consistent, read-only result for all the UI on a scoring tick. */
    data class Summary(val verdicts: Map<Int, LineScore>, val song: SongScore, val active: LineScore?)


    /** Whether anything has been heard at all, so the UI can tell "not yet" from "scored". */
    @Synchronized
    fun heard(): Boolean = frames.isNotEmpty()

    /** Frames are only kept inside the song, and only the newest [MAX_FRAMES] of them. */
    @Synchronized
    fun add(positionMs: Long, hz: Double?, clarity: Double) {
        if (lines.isEmpty()) return
        val from = lines.first().startMs - LEAD_MS
        val to = lines.last().endMs + TAIL_MS * 4
        if (positionMs < from || positionMs > to) return
        val voiced = hz != null && hz > 0.0 && hz.isFinite() && clarity >= VOICED_CLARITY
        if (positionMs < lastPositionMs) ordered = false
        frames += Frame(positionMs, if (voiced) hz else null, clarity.coerceIn(0.0, 1.0))
        lastPositionMs = positionMs
        if (frames.size > MAX_FRAMES) frames.subList(0, frames.size - MAX_FRAMES).clear()
    }

    @Synchronized
    fun reset() {
        frames.clear()
        ordered = true
        lastPositionMs = 0L
    }

    // The microphone only takes this lock to append a sample. Copy the references once and
    // do the expensive work on the caller's worker, without blocking the next audio read.
    private fun snapshot() = synchronized(this) { Take(frames.toList(), ordered) }

    fun scoreLine(index: Int, nowMs: Long): LineScore? = snapshot().score(index, nowMs)
    fun lineAt(nowMs: Long): LineScore? = snapshot().active(nowMs)
    fun scores(nowMs: Long): List<LineScore> = snapshot().completed(nowMs)
    fun song(nowMs: Long): SongScore = summary(nowMs).song
    fun key(): SongKey? = snapshot().key

    fun summary(nowMs: Long): Summary {
        val take = snapshot()
        val done = take.completed(nowMs)
        val verdicts = done.associateBy { it.index }
        val activeIndex = lines.indexOfLast { it.startMs <= nowMs }
        val active = verdicts[activeIndex] ?: take.score(activeIndex, nowMs)
        val song = if (done.isEmpty()) SongScore(0, 0, 0, 0, 0, 0, 0, null) else SongScore(
            total = (done.sumOf { it.total }.toDouble() / done.size).roundToInt(),
            rhythm = (done.sumOf { it.rhythm }.toDouble() / done.size).roundToInt(),
            pitch = (done.sumOf { it.pitch }.toDouble() / done.size).roundToInt(),
            lines = done.size,
            good = done.count { it.grade == LineGrade.GOOD },
            close = done.count { it.grade == LineGrade.CLOSE },
            missed = done.count { it.grade == LineGrade.MISSED },
            key = take.key,
        )
        return Summary(verdicts, song, active)
    }

    private inner class Take(private val samples: List<Frame>, private val ordered: Boolean) {
        // A take's key is shared by all its lines. Recompute only once per snapshot.
        val key by lazy(LazyThreadSafetyMode.NONE) { inferKey(samples) }

        /** Lower/upper bound, including every sample when a stalled clock repeats a timestamp. */
        private fun bound(time: Long, after: Boolean): Int {
            var lo = 0
            var hi = samples.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                val at = samples[mid].positionMs
                if (at < time || (after && at == time)) lo = mid + 1 else hi = mid
            }
            return lo
        }

        private fun window(from: Long, to: Long): List<Frame> {
            if (from > to) return emptyList()
            // A backward seek can leave earlier timestamps at the end. Preserve the take's
            // actual singing order for steadiness, even across that seek.
            if (!ordered) return samples.filter { it.positionMs in from..to }
            return samples.subList(bound(from, false), bound(to, true))
        }

        fun completed(nowMs: Long): List<LineScore> = buildList {
            for (i in lines.indices) if (nowMs > effectiveEnd(lines[i])) {
                score(i, nowMs, requireHeard = true)?.let { add(it) }
            }
        }

        fun active(nowMs: Long) = score(lines.indexOfLast { it.startMs <= nowMs }, nowMs)

        fun score(index: Int, nowMs: Long, requireHeard: Boolean = false): LineScore? {
            val line = lines.getOrNull(index) ?: return null
            val end = effectiveEnd(line)
            val complete = nowMs > end
            val inLine = window(line.startMs - LEAD_MS, end)
            if (!complete && inLine.size < LIVE_FRAMES) return null
            if (requireHeard && inLine.isEmpty()) return null
            val voiced = inLine.count { it.hz != null }
            val rhythm = if (voiced == 0) 0 else rhythmOf(inLine, line)
            val pitch = if (voiced == 0) 0 else pitchOf(inLine, line, key)
            val weight = if (line.interpolated) INTERPOLATED_RHYTHM_WEIGHT else RHYTHM_WEIGHT
            val total = ((1 - weight) * pitch + weight * rhythm).roundToInt()
            val grade = when {
                voiced < MIN_VOICED_FRAMES -> LineGrade.MISSED
                total >= GOOD_AT -> LineGrade.GOOD
                total >= CLOSE_AT -> LineGrade.CLOSE
                else -> LineGrade.MISSED
            }
            return LineScore(index, rhythm, pitch, total, grade, complete)
        }
    }

    /** The position of the last frame heard, for the UI's clock when nothing else is moving. */
    @Synchronized
    fun lastPosition(): Long = lastPositionMs

    /**
     * The key the take is in, from the pitch classes sung so far, correlated against
     * Krumhansl–Kessler's major and minor profiles. Null until [KEY_MIN_FRAMES] of pitch have
     * arrived; a take too short to have a key is pitched chromatically instead.
     */
    private fun inferKey(samples: List<Frame>): SongKey? {
        val histogram = DoubleArray(12)
        var count = 0
        for (f in samples) {
            val hz = f.hz ?: continue
            count++
            histogram[pitchClass(hz)] += f.clarity.coerceAtLeast(0.1)
        }
        if (count < KEY_MIN_FRAMES) return null
        var best = SongKey(0, false)
        var bestScore = Double.NEGATIVE_INFINITY
        for (minor in booleanArrayOf(false, true)) {
            val profile = if (minor) MINOR_PROFILE else MAJOR_PROFILE
            for (tonic in 0 until 12) {
                var score = 0.0
                for (step in 0 until 12) score += histogram[(tonic + step) % 12] * profile[step]
                if (score > bestScore) {
                    bestScore = score
                    best = SongKey(tonic, minor)
                }
            }
        }
        return best
    }

    /**
     * How well the words of [line] were hit: the share of its word entries the singer was sounding
     * within [RHYTHM_TOLERANCE_MS] of. A legato singer who holds through a word still counts as
     * sounding at it — this scores coming in with the words, not articulation.
     */
    private fun rhythmOf(inLine: List<Frame>, line: ScoreLine): Int {
        val starts = line.wordStarts
        if (starts.isEmpty()) return 0
        val hit = starts.count { start ->
            inLine.any { it.hz != null && abs(it.positionMs - start) <= RHYTHM_TOLERANCE_MS }
        }
        return (100.0 * hit / starts.size).roundToInt()
    }

    /**
     * 0..100 from three parts: how much of the line was sung, how near a note of [key] those
     * frames sat, and how little the pitch jumped between neighbouring frames. Only the line's own
     * singing window counts, so the note before a line is not blamed on it.
     */
    private fun pitchOf(inLine: List<Frame>, line: ScoreLine, key: SongKey?): Int {
        val from = line.wordStarts.minOrNull()?.let { it - RHYTHM_TOLERANCE_MS } ?: line.startMs
        val to = line.wordStarts.maxOrNull()?.let { it + WORD_TAIL_MS } ?: effectiveEnd(line)
        var count = 0
        val sungVoiced = inLine.filter {
            if (it.positionMs in from..to) { count++; it.hz != null } else false
        }
        // Sound only during the lead-in or tail is not a note in the singing window.
        // Averaging an empty list here produces NaN and crashes on roundToInt().
        if (sungVoiced.isEmpty()) return 0
        val coverage = sungVoiced.size.toDouble() / count
        val scale = if (key == null) CHROMATIC else scaleOf(key)
        val intonation = sungVoiced.sumOf { f ->
            1.0 - (centsToScale(f.hz!!, scale, key?.tonic ?: 0) / IN_KEY_CENTS).coerceIn(0.0, 1.0)
        } / sungVoiced.size

        val steps = ArrayList<Double>(sungVoiced.size)
        for (i in 1 until sungVoiced.size) {
            if (sungVoiced[i].positionMs - sungVoiced[i - 1].positionMs <= STEP_GAP_MS) {
                steps += abs(1200.0 * log2(sungVoiced[i].hz!! / sungVoiced[i - 1].hz!!))
            }
        }
        val steady = if (steps.size < 2) {
            if (sungVoiced.size >= 3) 0.8 else 0.5
        } else {
            1.0 - (median(steps) / STEADY_CENTS).coerceIn(0.0, 1.0)
        }
        return (100 * (COVERAGE_WEIGHT * coverage + INTONATION_WEIGHT * intonation + STEADY_WEIGHT * steady)).roundToInt()
    }

    private fun effectiveEnd(line: ScoreLine): Long = minOf(line.endMs, line.startMs + MAX_LINE_MS)

    /** Cents from [hz] to the nearest note of [scale], counting from the tonic [tonic]. */
    private fun centsToScale(hz: Double, scale: List<Int>, tonic: Int): Double {
        val midi = 69 + 12 * log2(hz / 440.0)
        val nearest = midi.roundToInt()
        val nearestClass = floorMod(nearest, 12)
        var best = Double.MAX_VALUE
        for (step in scale) {
            // The instance of this pitch class nearest the sung one, at most half an octave away.
            val offset = floorMod(floorMod(tonic + step, 12) - nearestClass + 6, 12) - 6
            val distance = abs(midi - (nearest + offset))
            if (distance < best) best = distance
        }
        return best * 100
    }

    private fun scaleOf(key: SongKey): List<Int> = if (key.minor) MINOR_SCALE else MAJOR_SCALE

    private fun pitchClass(hz: Double): Int = floorMod((69 + 12 * log2(hz / 440.0)).roundToInt(), 12)

    private fun floorMod(value: Int, mod: Int): Int = ((value % mod) + mod) % mod

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2 else sorted[mid]
    }

    private companion object {
        /** A frame at or above this clarity is a voice; below it is breath or the room. */
        const val VOICED_CLARITY = 0.5

        /** Frames of a line before a live verdict can be shown. */
        const val LIVE_FRAMES = 5

        /** Fewer voiced frames than this in a line is not singing. */
        const val MIN_VOICED_FRAMES = 3

        /** A word counts as hit when the singer is sounding this close to its start. */
        const val RHYTHM_TOLERANCE_MS = 180

        /** How long a line is assumed to last when its end is not known (the last line's tail). */
        const val MAX_LINE_MS = 15_000L
        const val LEAD_MS = 600L
        const val TAIL_MS = 600L
        const val WORD_TAIL_MS = 400L

        /** Frames closer together than this are compared for steadiness. */
        const val STEP_GAP_MS = 120L

        /** Deviation from the key's notes that still counts fully: an untrained ear sits inside it. */
        const val IN_KEY_CENTS = 60.0

        /** Frame-to-frame movement that means "wobbling" rather than a held note. */
        const val STEADY_CENTS = 150.0

        const val COVERAGE_WEIGHT = 0.4
        const val INTONATION_WEIGHT = 0.35
        const val STEADY_WEIGHT = 0.25

        /** A line with word timing from the source leans on rhythm harder than an interpolated one. */
        const val RHYTHM_WEIGHT = 0.4
        const val INTERPOLATED_RHYTHM_WEIGHT = 0.3

        const val GOOD_AT = 78
        const val CLOSE_AT = 55

        /** Frames of pitch before a key can be called: 1.6 s of singing. */
        const val KEY_MIN_FRAMES = 40

        /** Half an hour of frames; far more than a song, and a bound on memory. */
        const val MAX_FRAMES = 40_000

        val MAJOR_SCALE = listOf(0, 2, 4, 5, 7, 9, 11)
        val MINOR_SCALE = listOf(0, 2, 3, 5, 7, 8, 10)
        val CHROMATIC = (0 until 12).toList()

        /** Krumhansl–Kessler's probe-tone ratings (C major and C minor). */
        val MAJOR_PROFILE = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
        val MINOR_PROFILE = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)
    }
}
