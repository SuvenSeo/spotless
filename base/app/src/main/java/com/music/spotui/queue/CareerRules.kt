package com.music.spotui.queue

/** One release of an artist's career, in the order it came out. */
@kotlinx.serialization.Serializable
data class CareerAlbum(
    val id: String,
    val name: String,
    /** "1997", "1997-05" or "1997-05-21", as Spotify gives it. */
    val date: String,
    val cover: String = "",
    val songs: Int = 0,
    val type: String = "",
) {
    val uri: String get() = "spotify:album:$id"
    val year: String get() = date.take(4)
}

/** Which releases a career walk plays, and how far it has been heard. Kept plain so it is tested as it is. */
object CareerRules {
    /** Words that say a release is another edition of an album rather than an album of its own. */
    private val EDITION = Regex(
        "\\b(deluxe|expanded|extended|remaster(ed)?|re-?issue|re-?release|anniversary|edition|version|bonus|mono|stereo|special|collector'?s|" +
            "legacy|super|complete|explicit|clean|remix(ed)?|mix|digital|disc|disk|box ?set|original recording|\\d{4}|\\d+(st|nd|rd|th))\\b",
        RegexOption.IGNORE_CASE,
    )
    /** "(Taylor's Version)" is an album recorded again, not another pressing of the first. */
    private val OWN_VERSION = Regex("\\w['’]s version\\b", RegexOption.IGNORE_CASE)
    private val BRACKETS = Regex("\\s*[(\\[{]([^)\\]}]*)[)\\]}]")
    /** " - Remastered 2011", ": Deluxe Edition". */
    private val TAIL = Regex("\\s*[-–—:/]\\s*([^-–—:/]*)$")
    private val NOT_WORDS = Regex("[^\\p{L}\\p{N}]+")

    /** Marks a release of old songs in another form: never a step of the walk, even with no original beside it. */
    private val COPIES = Regex("\\b(karaoke|commentary|track by track)\\b", RegexOption.IGNORE_CASE)

    private fun edition(words: String): Boolean = EDITION.containsMatchIn(words) && !OWN_VERSION.containsMatchIn(words)

    /** The album's own name: "Kid A (Special Edition) - Remastered" → "kid a". */
    fun baseTitle(name: String): String {
        var out = BRACKETS.replace(name) { m -> if (edition(m.groupValues[1])) "" else m.value }
        while (true) {
            val tail = TAIL.find(out) ?: break
            val said = tail.groupValues[1]
            // A year alone is a name ("Live: 1975"), a year with an edition word is not.
            if (!edition(said) || said.trim().toIntOrNull() != null) break
            if (out.substring(0, tail.range.first).isBlank()) break
            out = out.substring(0, tail.range.first)
        }
        return NOT_WORDS.replace(out.lowercase(), " ").trim().ifBlank { NOT_WORDS.replace(name.lowercase(), " ").trim() }
    }

    /** The name says it is another edition. */
    fun isEdition(name: String): Boolean = baseTitle(name) != NOT_WORDS.replace(name.lowercase(), " ").trim()

    /** Sorts as time: a year alone comes before the dated releases of that year. */
    private fun sortDate(a: CareerAlbum): String = a.date.ifBlank { "9999" }

    /**
     * The walk, first album to last: albums only (singles and EPs with [singles]; compilations never), one
     * release for each name. Of several editions the plain one is kept, then the one that came out first;
     * it stands at the earliest date any of them has, so a 2011 remaster on its own does not move a
     * 1975 album when Spotify lists both.
     */
    fun walk(releases: List<CareerAlbum>, singles: Boolean = false): List<CareerAlbum> = releases
        .filter { it.id.isNotBlank() && it.name.isNotBlank() }
        .filter { a ->
            when (a.type.lowercase()) {
                "compilation" -> false
                "single", "ep" -> singles
                else -> true
            }
        }
        .filterNot { COPIES.containsMatchIn(it.name) }
        .distinctBy { it.id }
        .groupBy { baseTitle(it.name) }
        .map { (_, same) ->
            val best = same.minWith(compareBy<CareerAlbum> { isEdition(it.name) }.thenBy { sortDate(it) }.thenBy { it.songs })
            val first = same.minByOrNull(::sortDate) ?: best
            if (first.date.isNotBlank() && first.date < best.date) best.copy(date = first.date) else best
        }
        .sortedWith(compareBy<CareerAlbum> { sortDate(it) }.thenBy { it.name.lowercase() })

    /** The share of an album that must have been heard for its square to fill. */
    const val HEARD_SHARE = 0.8

    /** How much of an album has been heard, 0..1. [songs] unknown counts what was heard as nothing certain. */
    fun share(heard: Int, songs: Int): Float = if (songs <= 0) 0f else (heard.toFloat() / songs).coerceIn(0f, 1f)

    fun isHeard(heard: Int, songs: Int): Boolean = songs > 0 && heard >= Math.ceil(songs * HEARD_SHARE)

    /** A play kept on the phone, as far as the walk cares. */
    data class Play(val title: String, val album: String, val artists: List<String>, val contextUri: String)

    /**
     * The song titles of [album] by [artist] the phone has heard before the walk, one each: plays
     * from the album's own page, or of a song that names the album (any edition of it) and the artist.
     */
    fun heardBefore(album: CareerAlbum, artist: String, plays: List<Play>): Set<String> {
        val base = baseTitle(album.name)
        return plays.filter { p ->
            p.contextUri == album.uri || (baseTitle(p.album) == base && p.artists.any { it.trim().equals(artist.trim(), ignoreCase = true) })
        }.mapTo(HashSet()) { songTitle(it.title) }
    }

    /** One spelling for a song whichever edition it was heard on. */
    fun songTitle(title: String): String = baseTitle(title)

    /** The next album to play after [doneId]: the first one after it not heard yet, else simply the one after; null at the end. */
    fun next(walk: List<CareerAlbum>, doneId: String, heard: (CareerAlbum) -> Boolean, skipHeard: Boolean): CareerAlbum? {
        val at = walk.indexOfFirst { it.id == doneId }
        val rest = walk.drop(at + 1)
        return if (skipHeard) rest.firstOrNull { !heard(it) } else rest.firstOrNull()
    }
}
