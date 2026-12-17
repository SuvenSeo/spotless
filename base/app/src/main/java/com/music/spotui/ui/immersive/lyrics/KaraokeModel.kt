package com.music.spotui.ui.immersive.lyrics

import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.Lyrics

/** A word of a [KaraokeLine] and the stretch of the song it is sung over. */
data class KaraokeWord(val startMs: Long, val endMs: Long, val text: String)

/**
 * One line as the karaoke stage draws it: the whole line, its words, and whether those words
 * were timed by the source or spread across the line by us.
 *
 * [interpolated] is not a detail: a word-timed line follows the singer, an interpolated one only
 * follows the line and is divided between its words by how much text each holds. Both move, and
 * the stage draws them the same way, but a caller that wants to say where the timing came from
 * (the editor, the note under the stage) reads this flag.
 */
data class KaraokeLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<KaraokeWord>,
    /** Who sings it (1, 2…; 0 together), as the source says, or null when it does not. */
    val voice: Int?,
    val interpolated: Boolean,
) {
    /** Where each word sits in [text], walked so a repeated word keeps its own place. */
    val wordSpans: List<IntRange> by lazy(LazyThreadSafetyMode.NONE) {
        var offset = 0
        words.map { word ->
            val start = text.indexOf(word.text, offset).takeIf { it >= 0 } ?: offset
            val end = start + word.text.length
            offset = end
            start until end
        }
    }

    /**
     * How many characters of [text] have been sung at [positionMs]. Inside a word it moves with
     * that word's own span; the whitespace between two words fills over the pause before the
     * next one starts, so the highlight keeps creeping instead of resting on a letter.
     */
    fun sungCharsAt(positionMs: Long): Float {
        if (words.isEmpty()) return if (positionMs >= startMs) text.length.toFloat() else 0f
        if (positionMs <= words.first().startMs) return wordSpans.firstOrNull()?.first?.toFloat() ?: 0f
        words.forEachIndexed { index, word ->
            val span = wordSpans[index]
            if (positionMs < word.startMs) return span.first.toFloat()
            if (positionMs < word.endMs) {
                val held = (word.endMs - word.startMs).coerceAtLeast(1L)
                val through = (positionMs - word.startMs).toFloat() / held
                return span.first + through * (span.last - span.first + 1)
            }
            val next = words.getOrNull(index + 1)
            if (next != null && positionMs < next.startMs) {
                val gapEnd = wordSpans[index + 1].first
                val pause = (next.startMs - word.endMs).coerceAtLeast(1L)
                val through = (positionMs - word.endMs).toFloat() / pause
                return span.last + 1 + through * (gapEnd - span.last - 1)
            }
        }
        return text.length.toFloat()
    }

    /** How far through the line the singing has got, 0..1. */
    fun progressAt(positionMs: Long): Float = progressForSungChars(sungCharsAt(positionMs))

    /** The draw pass already samples the highlight; the progress bar must reuse the same sample. */
    internal fun progressForSungChars(sung: Float): Float =
        if (text.isEmpty()) 0f else (sung / text.length).coerceIn(0f, 1f)

    /** The last word to have started at [positionMs], or -1 before the first one. */
    fun activeWordAt(positionMs: Long): Int = words.indexOfLast { it.startMs <= positionMs }
}

/** The line being sung at [positionMs], or -1 before the first one. */
fun karaokeIndexAt(lines: List<KaraokeLine>, positionMs: Long): Int =
    lines.indexOfLast { it.startMs <= positionMs }

/**
 * Myspoti's lyrics as the karaoke stage needs them: one entry per sung line, each with timed
 * words that always exist.
 *
 * Where the source carries word timings they are kept as they came. Where it carries only line
 * timings the line's own span is split between its words by character weight (see
 * [interpolateWords]) and the line is marked [KaraokeLine.interpolated] — the stage moves word by
 * word either way, but only the first is the singer's timing. Unsynced lyrics have no stage.
 */
fun karaokeLines(lyrics: Lyrics, songEndMs: Long = 0L): List<KaraokeLine> {
    if (!lyrics.synced) return emptyList()
    val source = lyrics.lines
    val out = ArrayList<KaraokeLine>(source.size)
    source.forEachIndexed { index, line ->
        val text = line.text.trim()
        if (text.isEmpty()) return@forEachIndexed
        // Do not copy an entire suffix just to inspect the next distinct onset.
        var nextIndex = index + 1
        while (nextIndex < source.size && source[nextIndex].timeMs <= line.timeMs) nextIndex++
        val nextStart = source.getOrNull(nextIndex)?.timeMs
        val end = when {
            nextStart != null -> nextStart
            songEndMs > line.timeMs -> songEndMs
            else -> line.timeMs + estimatedSpanMs(text)
        }
        val words = line.words.orEmpty()
            .mapNotNull { word ->
                val wordText = word.text.trim()
                if (wordText.isEmpty()) null else word.copy(text = wordText)
            }
            .let { timed -> timedOf(timed, end) }
        out += when {
            words.isNotEmpty() -> KaraokeLine(
                startMs = line.timeMs,
                endMs = maxOf(end, words.last().endMs),
                text = text,
                words = words,
                voice = line.voice,
                interpolated = false,
            )
            else -> KaraokeLine(
                startMs = line.timeMs,
                endMs = end,
                text = text,
                words = interpolateWords(text, line.timeMs, end),
                voice = line.voice,
                interpolated = true,
            )
        }
    }
    return out
}

/** The source's words with each unknown end filled from the next word (or the line's end). */
private fun timedOf(words: List<com.music.spotui.data.entity.LyricWord>, lineEndMs: Long): List<KaraokeWord> =
    words.mapIndexed { index, word ->
        val next = words.getOrNull(index + 1)?.startMs ?: lineEndMs
        val end = if (word.endMs > word.startMs) word.endMs else maxOf(word.startMs + 1, minOf(next, word.startMs + UNKNOWN_WORD_MAX_MS))
        KaraokeWord(word.startMs, end, word.text)
    }

/**
 * Splits [startMs]..[endMs] between the words of [text] by character weight: a word takes the
 * share of the span that its letters are of the line's, plus one character for the breath after
 * it, so a long word is held longer than a short one. This is interpolation, not timing — the
 * stage says so through [KaraokeLine.interpolated].
 */
internal fun interpolateWords(text: String, startMs: Long, endMs: Long): List<KaraokeWord> {
    val tokens = text.trim().split(WHITESPACE).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return emptyList()
    val total = tokens.sumOf { it.length + 1 }.toFloat()
    var weight = 0
    val span = (endMs - startMs).coerceAtLeast(tokens.size.toLong())
    var cursor = startMs
    return tokens.mapIndexed { index, token ->
        weight += token.length + 1
        val end = if (index == tokens.lastIndex) endMs else startMs + (span * weight / total).toLong()
        val word = KaraokeWord(cursor, maxOf(end, cursor + 1), token)
        cursor = word.endMs
        word
    }
}

/** A line with no next line before it (the last of the song) lasts about this long. */
private const val MS_PER_CHAR = 170L
private const val MIN_LINE_MS = 1_200L
private const val UNKNOWN_WORD_MAX_MS = 700L

private fun estimatedSpanMs(text: String): Long = maxOf(MIN_LINE_MS, text.length * MS_PER_CHAR)

private val WHITESPACE = Regex("\\s+")
