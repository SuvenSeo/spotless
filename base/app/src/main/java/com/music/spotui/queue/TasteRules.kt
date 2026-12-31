package com.music.spotui.queue

/** The taste tuner's rules: which suggestions stay, and in what order. On the phone, no guessing. */
object TasteRules {
    /** The slider's five stops, familiar to new; the middle one leaves the mix as it comes. */
    enum class Reach(val newShare: Float?) {
        FAMILIAR(0f), MOSTLY_FAMILIAR(0.25f), AS_IT_COMES(null), MOSTLY_NEW(0.75f), NEW(1f),
    }

    data class Settings(val on: Boolean = false, val reach: Reach = Reach.AS_IT_COMES, val offGenres: Set<String> = emptySet()) {
        /** Set, but changing nothing. */
        val idle: Boolean get() = !on || (reach == Reach.AS_IT_COMES && offGenres.isEmpty())
    }

    /** What the phone knows of a song. [genres] in lower case, empty when nothing says. */
    data class Fact(val familiar: Boolean, val genres: Set<String> = emptySet())

    /** Fewer than this many songs is no radio: the slider then gives way and the other side fills it up. */
    const val ENOUGH = 10
    /** What is coming is topped up by the player as it goes: fewer rows are enough there. */
    const val ENOUGH_COMING = 5

    /**
     * [songs] as the settings want them. A song of a genre switched off goes; one with no known genre stays,
     * since nothing says it does not fit. The slider then holds the share of new songs, dropping the
     * extra ones of the side there are too many of, each side keeping its own order.
     */
    fun <T> pick(songs: List<T>, settings: Settings, enough: Int = ENOUGH, fact: (T) -> Fact): List<T> {
        if (settings.idle) return songs
        val facts = songs.map { it to fact(it) }
        val kept = facts.filter { (_, f) -> f.genres.none { it in settings.offGenres } }
        val share = settings.reach.newShare ?: return kept.map { it.first }
        val new = kept.filter { !it.second.familiar }.map { it.first }
        val known = kept.filter { it.second.familiar }.map { it.first }
        val total = when (share) {
            0f -> known.size
            1f -> new.size
            else -> minOf(new.size / share, known.size / (1f - share)).toInt()
        }
        val takeNew = Math.round(total * share).coerceAtMost(new.size)
        val takeKnown = (total - takeNew).coerceAtMost(known.size)
        var a = takeNew
        var b = takeKnown
        val wanted = minOf(enough, kept.size)
        // The side asked for first, then the other, until there is enough to go on with.
        if (share >= 0.5f) { a = maxOf(a, minOf(new.size, wanted - b)); b = maxOf(b, minOf(known.size, wanted - a)) }
        else { b = maxOf(b, minOf(known.size, wanted - a)); a = maxOf(a, minOf(new.size, wanted - b)) }
        return spread(new.take(a), known.take(b))
    }

    /** Two lists laid evenly into one another. */
    private fun <T> spread(a: List<T>, b: List<T>): List<T> {
        val out = ArrayList<T>(a.size + b.size)
        var i = 0
        var j = 0
        while (i < a.size || j < b.size) {
            val takeA = j >= b.size || (i < a.size && (i + 1).toDouble() / a.size <= (j + 1).toDouble() / b.size)
            if (takeA) out += a[i++] else out += b[j++]
        }
        return out
    }

    /** The rows of [coming] the settings would not have, to be taken out where they stand. */
    fun <T> leaving(coming: List<T>, settings: Settings, fact: (T) -> Fact): List<T> {
        if (settings.idle) return emptyList()
        val kept = pick(coming, settings, ENOUGH_COMING, fact).toHashSet()
        return coming.filterNot { it in kept }
    }

    /** The genres worth a switch: those the songs in hand carry, most common first, and any switched off already. */
    fun switches(facts: List<Fact>, off: Set<String>, max: Int = 12): List<String> {
        val seen = facts.flatMap { it.genres }.groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
        return (off.sorted() + seen.filterNot { it in off }).take(maxOf(max, off.size))
    }
}
