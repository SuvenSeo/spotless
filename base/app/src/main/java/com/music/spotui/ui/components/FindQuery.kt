package com.music.spotui.ui.components

import java.text.Normalizer
import java.util.Locale

private val MARKS = Regex("""\p{M}+""")
private val SPACES = Regex("""\s+""")

/**
 * Titles and names folded once (lower case, no accents) and kept: a playlist search folds each
 * row's fields on every key typed. The patterns were compiled again for every field of every row
 * and held the main thread over a second a key on a big playlist (reported: typing in the search
 * froze the player until the app crashed).
 */
private const val FOLDED_KEEP = 20_000
private val folded = object : LinkedHashMap<String, String>(1024, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > FOLDED_KEEP
}
private fun fold(s: String): String = if (s.isEmpty()) s else synchronized(folded) {
    folded.getOrPut(s) { Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT) }
}

/** [s] as the find fields compare it: lower case, no accents. */
internal fun foldForFind(s: String): String = fold(s)

/**
 * "Find in…" match: every word appears in one field, ignoring case and accents.
 * Compile the query once before filtering a list, not once per track.
 */
internal class FindQuery private constructor(private val words: List<String>) {
    val isEmpty: Boolean get() = words.isEmpty()

    fun matches(vararg fields: String): Boolean = matchesFields(fields)

    internal fun matchesFields(fields: Array<out String>): Boolean =
        words.all { w -> fields.any { fold(it).contains(w) } }

    companion object {
        fun compile(query: String) = FindQuery(fold(query).split(SPACES).filter { it.isNotEmpty() })
    }
}

fun matchesFind(query: String, vararg fields: String): Boolean =
    FindQuery.compile(query).matchesFields(fields)
