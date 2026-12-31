package com.music.spotui.queue

/** How albums follow one another: shuffle by album and the career walk. Kept plain so it is tested as it is. */
object AlbumRunRules {
    data class Now(
        val trackId: String,
        val contextUri: String,
        /** A song the listener added by hand: the album waits for it. */
        val queued: Boolean,
        /** Autoplay or a song radio went on by itself. */
        val suggested: Boolean,
    )

    enum class Step { WAIT, PLAYING, ALBUM_OVER, LEFT }

    /**
     * What the song playing means for the album [albumUri]. [landed]: the album was heard playing since it
     * was started; before that, what the player still reports is of the list left behind.
     */
    fun step(albumUri: String, now: Now, landed: Boolean, waitedOut: Boolean): Step = when {
        now.queued -> Step.WAIT
        now.contextUri == albumUri && !now.suggested -> Step.PLAYING
        !landed -> if (waitedOut) Step.LEFT else Step.WAIT
        now.suggested -> Step.ALBUM_OVER
        else -> Step.LEFT
    }

    /** The album's last song is about to end with nothing of the listener's queue in between: the next album starts. */
    fun atEnd(
        isLast: Boolean, positionMs: Long, durationMs: Long, marginMs: Long,
        playing: Boolean, queuedLeft: Boolean, repeatsSong: Boolean, stopsHere: Boolean,
    ): Boolean = isLast && playing && !queuedLeft && !repeatsSong && !stopsHere && ending(positionMs, durationMs, marginMs)

    /** The song is in its last moments. */
    fun ending(positionMs: Long, durationMs: Long, marginMs: Long): Boolean = durationMs > 0 && positionMs >= durationMs - marginMs

    /**
     * Something that took a moment to read may no longer start: the listener acted since ([acted]) and has put
     * something else on ([moved]) or stopped the music. A seek or a play of the same song is neither.
     */
    fun overtaken(acted: Boolean, moved: Boolean, wasWanted: Boolean, wanted: Boolean): Boolean = acted && (moved || (wasWanted && !wanted))

    /** [albums] dealt in a new order; [notFirst] (the album just heard) does not come up first when there is a choice. */
    fun <T> deal(albums: List<T>, notFirst: T? = null, random: kotlin.random.Random = kotlin.random.Random.Default): List<T> {
        val out = albums.distinct().shuffled(random)
        return if (out.size > 1 && notFirst != null && out.first() == notFirst) out.drop(1) + out.first() else out
    }
}
