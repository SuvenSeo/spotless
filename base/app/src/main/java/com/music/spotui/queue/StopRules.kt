package com.music.spotui.queue

/** An album as a song names it: by id when Spotify gave one, else by name. */
data class AlbumKey(val id: String, val name: String) {
    val known: Boolean get() = id.isNotBlank() || name.isNotBlank()

    fun same(other: AlbumKey): Boolean =
        if (id.isNotBlank() && other.id.isNotBlank()) id == other.id
        else name.isNotBlank() && name.trim().equals(other.name.trim(), ignoreCase = true)
}

/** Where "stop after this album" and "stop after N songs" end the music. Kept plain so it is tested as it is. */
object StopRules {
    /** What was asked for: [songs] still to finish (the one playing counted), or the end of [album]. */
    data class Goal(val songs: Int = 0, val album: AlbumKey? = null, val albumName: String = "", val contextUri: String = "")

    /** The song playing, as far as the rules care. [queued]: one the listener added by hand; [suggested]: autoplay picked it. */
    data class Now(
        val uri: String,
        val album: AlbumKey,
        val contextUri: String = "",
        val queued: Boolean = false,
        val suggested: Boolean = false,
    )

    enum class Verdict {
        /** Nothing to do yet. */
        WAIT,
        /** This song is the last: the music stops at its end. */
        LAST,
        /** The goal was passed before it could be seen: the music stops now. */
        STOP,
        /** Something else was put on: the goal is dropped, the music goes on. */
        DROP,
    }

    /** A new song plays: one less to go. */
    fun moved(goal: Goal): Goal = if (goal.songs > 0) goal.copy(songs = goal.songs - 1) else goal

    fun songs(goal: Goal): Verdict = when {
        goal.songs <= 0 -> Verdict.STOP
        goal.songs == 1 -> Verdict.LAST
        else -> Verdict.WAIT
    }

    /**
     * [next]: the album of the song the list goes on with, null when the queue does not say (the page
     * is still being read); [queuedLeft]: songs added by hand still to come before it.
     */
    fun album(goal: Goal, now: Now, next: AlbumKey?, queuedLeft: Boolean): Verdict {
        val album = goal.album ?: return Verdict.DROP
        if (now.queued) return Verdict.WAIT
        if (!album.same(now.album)) {
            // Autoplay, or the same list, moved on to another album: it is over. Another list was picked: not ours.
            return if (now.suggested || now.contextUri == goal.contextUri) Verdict.STOP else Verdict.DROP
        }
        if (queuedLeft || next == null || !next.known) return Verdict.WAIT
        return if (album.same(next)) Verdict.WAIT else Verdict.LAST
    }
}
