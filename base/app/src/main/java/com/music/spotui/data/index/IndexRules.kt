package com.music.spotui.data.index

import com.music.spotui.data.entity.SongsModel

/**
 * The pure rules of the library index: how a rebuild folds into what is already known, how tags are
 * written, and which rows a filter keeps. Kept apart from [LibraryIndex] so they can be tested
 * without a file or a phone.
 */
object IndexRules {
    /** A tag is kept as typed, without its padding, at most [TAG_MAX] characters. */
    const val TAG_MAX = 24

    fun cleanTags(tags: List<String>): List<String> =
        tags.map { it.trim() }.filter { it.isNotEmpty() }.map { it.take(TAG_MAX) }.distinctBy { it.lowercase() }

    fun tagMatches(tag: String, wanted: String): Boolean = tag.equals(wanted.trim(), ignoreCase = true)

    fun hasTag(item: IndexedItem?, tag: String): Boolean =
        item != null && item.tags.any { tagMatches(it, tag) }

    /**
     * [current] with [incoming] folded in. [replacing] is the source [incoming] was read from
     * ("library", "liked", …): a row that source owned and no longer holds is forgotten, while a row
     * another source added stays ([IndexedItem.sources]). What the user put in stays too: their tags
     * and their "not AI" correction survive a row leaving the library, a play count or a timestamp
     * never goes back, and a downloaded mark is never lost by a rebuild that does not know about the
     * files. The AI guess is recomputed from the fresh metadata.
     */
    fun merge(
        current: Map<String, IndexedItem>,
        incoming: List<IndexedItem>,
        replacing: String? = null,
    ): Map<String, IndexedItem> {
        val fresh = incoming.associateBy { it.uri }
        val out = LinkedHashMap<String, IndexedItem>(current)
        for ((uri, old) in current) {
            // A row the source dropped is forgotten, unless the user tagged it, said what it is not,
            // or played it: what they did with it outlives the library entry.
            if (replacing != null && replacing in old.sources && uri !in fresh) {
                val remaining = old.sources - replacing
                // Also preserve years learned by builds before the album provenance marker existed.
                if (remaining.isEmpty() && old.tags.isEmpty() && !old.aiCleared && old.playCount == 0 && !old.downloaded && old.year == 0) {
                    out.remove(uri)
                } else out[uri] = old.copy(sources = remaining)
            }
        }
        for (new in incoming) {
            val old = out[new.uri]
            out[new.uri] = new.copy(
                sources = (old?.sources.orEmpty() + new.sources + listOfNotNull(replacing)).distinct(),
                tags = if (old != null) old.tags else cleanTags(new.tags),
                aiCleared = old?.aiCleared == true,
                playCount = maxOf(old?.playCount ?: 0, new.playCount),
                lastPlayed = maxOf(old?.lastPlayed ?: 0L, new.lastPlayed),
                downloaded = new.downloaded || old?.downloaded == true,
                genres = new.genres.ifEmpty { old?.genres.orEmpty() },
                year = new.year.takeIf { it > 0 } ?: old?.year ?: 0,
            )
        }
        return out
    }

    /** Every tag in use across [items], by their first spelling, alphabetically. */
    /** The genres the rows carry, once each, most common first: what a genre filter can offer. */
    fun allGenres(items: Collection<IndexedItem>): List<String> = items
        .flatMap { it.genres }
        .groupingBy { it.lowercase() }
        .eachCount()
        .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .map { it.key }

    fun allTags(items: Collection<IndexedItem>): List<String> =
        items.flatMap { it.tags }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

    /** The release year to sort by: 0 (unknown) always last, in either direction. */
    fun yearOf(item: IndexedItem?): Int = item?.year ?: 0

    fun playsOf(item: IndexedItem?): Int = item?.playCount ?: 0
}

/**
 * What narrows a track list beyond its search text: one tag, the AI guess, or explicit content.
 * The "hide" switches are the app-wide preferences; a row is kept unless one of them says no.
 */
data class TrackFilter(
    val tag: String? = null,
    /** Genres kept, as Spotify names them ("dance pop"); empty keeps every genre. */
    val genres: Set<String> = emptySet(),
    /** Only the rows [AiSuspect] guesses at. */
    val aiGuessOnly: Boolean = false,
    val hideAiGuess: Boolean = false,
    val hideExplicit: Boolean = false,
) {
    val isOff: Boolean get() = tag == null && genres.isEmpty() && !aiGuessOnly && !hideAiGuess && !hideExplicit

    fun keeps(song: SongsModel, item: IndexedItem?): Boolean {
        if (hideExplicit && song.explicit) return false
        val guess = item?.guessedAi == true
        if (hideAiGuess && guess) return false
        if (aiGuessOnly && !guess) return false
        if (tag != null && !IndexRules.hasTag(item, tag)) return false
        // A genre filter holds a row when it carries any of the picked genres; a row the index has
        // not read a genre for is kept, because the index learns genres per artist as pages are read
        // and dropping the unknown ones would empty a list the user has just opened.
        if (genres.isNotEmpty() && item != null && item.genres.isNotEmpty() &&
            item.genres.none { it.lowercase() in genres }
        ) return false
        return true
    }

    companion object { val NONE = TrackFilter() }
}
