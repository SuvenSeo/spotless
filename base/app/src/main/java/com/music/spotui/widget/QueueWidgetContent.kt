package com.music.spotui.widget

/**
 * What the queue widget (4x2) draws: the song playing with its artwork, the transport, and the two
 * songs after it. Pure, so what it shows — and which songs it shows — is tested without a launcher.
 */
data class QueueWidgetContent(
    val title: String,
    val artist: String,
    val coverUrl: String?,
    val playing: Boolean,
    val upNext: List<Song>,
) {
    /** One song of the peek, or of what plays: its two lines and the artwork beside them. */
    data class Song(val title: String, val artist: String, val coverUrl: String?) {
        /** What a row says when the artist is missing, and blank songs are not rows. */
        val blank: Boolean get() = title.isBlank()
    }

    /** Nothing plays and nothing is queued: the widget says so rather than showing an empty card. */
    val idle: Boolean get() = title.isBlank()

    /** The rows under "Up next": none while idle, so the card keeps its size and says one thing. */
    val rows: List<Song> get() = if (idle) emptyList() else upNext

    val showsUpNext: Boolean get() = rows.isNotEmpty()

    companion object {
        /** The songs the widget peeks at: the next two. */
        const val PEEK = 2

        fun of(title: String, artist: String, coverUrl: String?, playing: Boolean, queue: Iterable<Song>): QueueWidgetContent {
            val now = Song(title.trim(), artist.trim(), coverUrl?.takeIf { it.isNotBlank() })
            // Without a title the card is idle whatever the queue says: nothing plays, so nothing is next.
            return QueueWidgetContent(now.title, now.artist, now.coverUrl, playing && !now.blank,
                if (now.blank) emptyList() else peek(now, queue))
        }

        /**
         * The songs after the one playing, from the queue as the page gives it. That queue starts at
         * the current song and may still hold it before the skip settles, so it is dropped; a blank
         * row is not a song; a song listed twice in a row (a loop, a page still catching up) is
         * shown once; and [count] at most, in the order they will play.
         */
        fun peek(now: Song?, queue: Iterable<Song>, count: Int = PEEK): List<Song> {
            if (count <= 0) return emptyList()
            val out = mutableListOf<Song>()
            var head = true
            for (row in queue) {
                if (row.blank) continue
                // The current song at the head of the queue is the song on top, not one "up next".
                if (head && now != null && sameSong(row, now)) continue
                head = false
                if (out.lastOrNull()?.let { sameSong(it, row) } == true) continue
                out += row
                if (out.size == count) break
            }
            return out
        }

        /** The same song twice: the page's own titles carry no ids, and its case can shift. */
        private fun sameSong(a: Song, b: Song) =
            a.title.trim().equals(b.title.trim(), ignoreCase = true) && a.artist.trim().equals(b.artist.trim(), ignoreCase = true)
    }
}
