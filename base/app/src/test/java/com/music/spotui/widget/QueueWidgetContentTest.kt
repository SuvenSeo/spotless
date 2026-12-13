package com.music.spotui.widget

import com.music.spotui.widget.QueueWidgetContent.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueWidgetContentTest {

    private fun song(title: String, artist: String = "Artist") = Song(title, artist, "spotify:image:$title")

    @Test fun theSongPlayingIsTheCardOnTop() {
        val card = QueueWidgetContent.of("  Nightcall ", " Kavinsky ", "spotify:image:abc", playing = true, queue = emptyList())
        assertEquals("Nightcall", card.title)
        assertEquals("Kavinsky", card.artist)
        assertFalse(card.idle)
        assertTrue(card.playing)
    }

    @Test fun nothingPlayingIsTheIdleCard() {
        val card = QueueWidgetContent.of("", "", null, playing = true, queue = listOf(song("A"), song("B")))
        assertTrue(card.idle)
        assertFalse(card.playing)
        // An idle card peeks at nothing, whatever is left in the queue.
        assertTrue(card.rows.isEmpty())
        assertFalse(card.showsUpNext)
    }

    @Test fun aLongQueueStopsAtTwoEligibleRows() {
        val rows = sequence {
            for (title in listOf("Now", "", "One", "One", "Two")) yield(song(title))
            error("The widget traversed the unused tail of the queue")
        }
        val card = QueueWidgetContent.of("Now", "Artist", null, true, rows.asIterable())
        assertEquals(listOf("One", "Two"), card.rows.map { it.title })
    }

    @Test fun thePeekIsTheNextTwoSongs() {
        val queue = listOf(song("One"), song("Two"), song("Three"), song("Four"))
        assertEquals(listOf("Two", "Three"), QueueWidgetContent.peek(song("One"), queue).map { it.title })
    }

    @Test fun theSongPlayingAtTheQueuesHeadIsNotUpNext() {
        // The page's queue still starts at the song that just started.
        val queue = listOf(song("Now"), song("Next"))
        assertEquals(listOf("Next"), QueueWidgetContent.peek(song("Now"), queue).map { it.title })
        assertEquals(listOf("Next"), QueueWidgetContent.peek(song("now"), queue).map { it.title })
    }

    @Test fun aRepeatOfTheSongPlayingLaterStays() {
        // Only the head is the song on top: the same song queued again further down does play again.
        val queue = listOf(song("Now"), song("Other"), song("Now"))
        assertEquals(listOf("Other", "Now"), QueueWidgetContent.peek(song("Now"), queue).map { it.title })
    }

    @Test fun aSongListedTwiceInARowShowsOnce() {
        val queue = listOf(song("One"), song("Two"), song("Two"), song("Three"))
        assertEquals(listOf("Two", "Three"), QueueWidgetContent.peek(song("One"), queue).map { it.title })
    }

    @Test fun blankRowsAreNotSongs() {
        val queue = listOf(song("  "), song("Two", ""), song("Three"))
        val peek = QueueWidgetContent.peek(null, queue)
        assertEquals(listOf("Two", "Three"), peek.map { it.title })
    }

    @Test fun anEmptyQueuePeeksAtNothing() {
        val card = QueueWidgetContent.of("Now", "Artist", null, playing = true, queue = emptyList())
        assertTrue(card.rows.isEmpty())
        assertFalse(card.showsUpNext)
    }

    @Test fun oneSongQueuedDrawsTheLabelAndOneRow() {
        val card = QueueWidgetContent.of("Now", "Artist", null, playing = false, queue = listOf(song("Now"), song("Next")))
        assertTrue(card.showsUpNext)
        assertEquals(listOf("Next"), card.rows.map { it.title })
    }

    @Test fun twoSongsQueuedDrawBothRows() {
        val card = QueueWidgetContent.of("Now", "Artist", null, playing = true, queue = listOf(song("A"), song("B")))
        assertEquals(listOf("A", "B"), card.rows.map { it.title })
    }
}
