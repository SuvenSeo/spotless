package com.music.spotui.widget

import kotlinx.serialization.json.Json

/**
 * What the queue widget showed last, kept on disk: the launcher asks a widget to draw again long
 * after the app's own state is gone (a cold start, a reboot, a launcher redraw), and the card has
 * to say the same thing then. Written with every push, read by all three widgets (see [WidgetKit.saved]).
 */
@kotlinx.serialization.Serializable
data class WidgetSnapshot(
    val title: String = "",
    val artist: String = "",
    val cover: String? = null,
    val playing: Boolean = false,
    val upNext: List<Song> = emptyList(),
) {
    @kotlinx.serialization.Serializable
    data class Song(val title: String, val artist: String, val cover: String? = null)

    /** The card this snapshot draws. */
    fun content() = QueueWidgetContent.of(title, artist, cover, playing, upNext.map { it.toContent() })

    /** This card, with the queue's peek capped: the preferences stay small whatever the queue is. */
    fun withContent(content: QueueWidgetContent) = WidgetSnapshot(
        title = content.title,
        artist = content.artist,
        cover = content.coverUrl,
        playing = content.playing,
        upNext = content.upNext.take(QueueWidgetContent.PEEK).map { Song(it.title, it.artist, it.coverUrl) },
    )

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** The saved card, or null when nothing was saved or the file is not one (a downgrade, a bad write). */
        fun decode(raw: String?): WidgetSnapshot? {
            if (raw.isNullOrBlank()) return null
            return runCatching { json.decodeFromString(serializer(), raw) }.getOrNull()
        }
    }
}

private fun WidgetSnapshot.Song.toContent() = QueueWidgetContent.Song(title, artist, cover)
