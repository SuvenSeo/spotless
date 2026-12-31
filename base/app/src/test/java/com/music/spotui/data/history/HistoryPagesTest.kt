package com.music.spotui.data.history

import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.ListenHistory.Listen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** Receipts, lost favourites and the trip soundtrack, worked out from the listening record. */
class HistoryPagesTest {
    private val zone = TimeZone.getTimeZone("Asia/Colombo")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0) =
        Calendar.getInstance(zone).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    private fun play(
        startMs: Long, title: String = "Song", artist: String = "A", album: String = "Album", minutes: Long = 4,
        artists: List<String> = listOf(artist), key: String = "spotify:track:$title", cover: String = "", imported: Boolean = false,
    ) = Listen(startMs + minutes * 60_000, key, title, artist, album, cover, minutes * 60_000, ListenHistory.Source.SPOTIFY, artists, imported = imported)

    private val now = at(2026, 12, 31)

    // ── Receipts ──

    @Test fun aSongsReceiptCountsItsPlaysMonthByMonth() {
        val r = Receipts.of(listOf(
            play(at(2026, 9, 30, 23, 58)), play(at(2026, 11, 2)), play(at(2026, 11, 2, 18), imported = true), play(at(2026, 11, 3), title = "Other"),
        ), ReceiptSubject(ReceiptKind.SONG, "Song", "A", "Song"), now, zone)!!
        assertEquals(3, r.plays)
        assertEquals(12, r.minutes)
        assertEquals(at(2026, 9, 30, 23, 58), r.firstMs)
        assertEquals(listOf(at(2026, 9, 1, 0), at(2026, 10, 1, 0), at(2026, 11, 1, 0), at(2026, 12, 1, 0)), r.months.map { it.startMs })
        assertEquals(listOf(1, 0, 2, 0), r.months.map { it.plays })
        assertTrue(r.withImported)
        assertTrue(r.songs.isEmpty())
    }

    @Test fun aMonthThatStartsAtOneDoesNotHideTheMonthsAfterIt() {
        // Paraguay put its clocks forward at midnight on 1 October 2017.
        val west = TimeZone.getTimeZone("America/Asuncion")
        fun there(m: Int) = Calendar.getInstance(west).apply { clear(); set(2017, m - 1, 5, 12, 0) }.timeInMillis
        val r = Receipts.of(listOf(play(there(10)), play(there(11))), ReceiptSubject(ReceiptKind.SONG, "Song", "A"), there(12), west)!!
        assertEquals(listOf(1, 1, 0), r.months.map { it.plays })
    }

    @Test fun aPauseIsStillOnePlay() {
        val start = at(2026, 11, 2)
        val r = Receipts.of(listOf(play(start, minutes = 2), play(start + 3 * 60_000, minutes = 2)),
            ReceiptSubject(ReceiptKind.SONG, "Song", "A"), now, zone)!!
        assertEquals(1, r.plays)
        assertEquals(4, r.minutes)
    }

    @Test fun aDownloadOfTheSongIsTheSongAndACoverByAnotherArtistIsNot() {
        val listens = listOf(
            play(at(2026, 11, 2)), play(at(2026, 11, 3), title = "song", key = "local:3"),
            play(at(2026, 11, 4), artist = "Someone else", key = "spotify:track:x"),
        )
        assertEquals(2, Receipts.of(listens, ReceiptSubject(ReceiptKind.SONG, "Song", "A, B"), now, zone)!!.plays)
    }

    @Test fun anArtistsReceiptHoldsTheirFeaturesAndSongs() {
        val listens = listOf(
            play(at(2026, 11, 2)), play(at(2026, 11, 3)), play(at(2026, 11, 4), title = "Guest spot", artist = "B, A", artists = listOf("B", "A")),
            play(at(2026, 11, 5), title = "Not theirs", artist = "B"),
        )
        val r = Receipts.of(listens, ReceiptSubject(ReceiptKind.ARTIST, "a"), now, zone)!!
        assertEquals(3, r.plays)
        assertEquals(listOf("Song" to 2, "Guest spot" to 1), r.songs.map { it.name to it.count })
    }

    @Test fun anAlbumIsItsNameAndItsArtist() {
        val listens = listOf(
            play(at(2026, 11, 2), album = "Greatest Hits"), play(at(2026, 11, 3), album = "Greatest Hits", artist = "B", title = "Other"),
        )
        assertEquals(1, Receipts.of(listens, ReceiptSubject(ReceiptKind.ALBUM, "Greatest Hits", "A"), now, zone)!!.plays)
        assertNull(Receipts.of(listens, ReceiptSubject(ReceiptKind.ALBUM, "Nothing", "A"), now, zone))
    }

    // ── Lost favourites ──

    private fun loved(title: String, times: Int, last: Long, key: String = "spotify:track:$title") =
        (0 until times).map { play(last - it * 86_400_000L, title = title, key = key) }

    @Test fun aLostFavouriteWasLovedAndLeft() {
        val listens = loved("Loved", 12, at(2025, 6, 1)) + loved("Long gone", 12, at(2022, 6, 1)) +
            loved("Still here", 30, at(2026, 11, 1)) + loved("Came by", LostFavourites.MIN_PLAYS - 1, at(2024, 1, 1)) +
            loved("From a file", 20, at(2024, 1, 1), key = "local:9") + loved("Hidden", 20, at(2024, 1, 1))
        val lost = LostFavourites.of(listens, now, zone) { it == "Hidden" }
        assertEquals(listOf("Long gone", "Loved"), lost.map { it.listen.title })
        assertEquals(12, lost.first().plays)
    }

    @Test fun aSongWrittenDownUnderTwoNamesIsOneCard() {
        val listens = loved("Song", 12, at(2025, 6, 1), key = "spotify:track:x") + loved("Lied", 9, at(2023, 6, 1), key = "spotify:track:x")
        assertEquals(1, LostFavourites.of(listens, now, zone).size)
    }

    @Test fun sixMonthsIsTheLine() {
        assertTrue(LostFavourites.of(loved("Song", 8, at(2026, 6, 29)), now, zone).isNotEmpty())
        assertFalse(LostFavourites.of(loved("Song", 8, at(2026, 7, 2)), now, zone).isNotEmpty())
    }

    @Test fun onePlayYesterdayBringsItBack() {
        assertTrue(LostFavourites.of(loved("Song", 20, at(2024, 1, 1)) + play(at(2026, 12, 30)), now, zone).isEmpty())
    }

    // ── Trip soundtrack ──

    @Test fun aTripIsItsOwnDaysInTheOrderTheyPlayed() {
        val listens = listOf(
            play(at(2026, 8, 2, 23, 50), title = "Before"), play(at(2026, 8, 3, 0, 5), title = "First"),
            play(at(2026, 8, 4), title = "Second"), play(at(2026, 8, 5), title = "First"),
            play(at(2026, 8, 5, 23, 59), title = "Last night"), play(at(2026, 8, 6, 0, 1), title = "After"),
        )
        val trip = TripSoundtrack.of(listens, at(2026, 8, 3, 0), at(2026, 8, 6, 0))
        assertEquals(listOf("First", "Second", "Last night"), trip.songs.map { it.listen.title })
        assertEquals(listOf(2, 1, 1), trip.songs.map { it.plays })
        assertEquals(16, trip.minutes)
        assertEquals(3, trip.heard)
    }

    @Test fun aLongTripKeepsWhatItPlayedMost() {
        val start = at(2026, 8, 3, 0)
        val once = (0 until TripSoundtrack.MAX + 5).map { play(start + it * 600_000L, title = "s$it") }
        val again = play(start + 40L * 86_400_000L, title = "s${TripSoundtrack.MAX + 4}")
        val trip = TripSoundtrack.of(once + again, start, at(2026, 12, 1, 0))
        assertEquals(TripSoundtrack.MAX, trip.songs.size)
        assertEquals(TripSoundtrack.MAX + 5, trip.heard)
        assertEquals("s${TripSoundtrack.MAX + 4}", trip.songs.last().listen.title)
    }

    @Test fun thePickersDayIsTheLocalDay() {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, 7, 3) }.timeInMillis
        assertEquals(at(2026, 8, 3, 0), TripSoundtrack.localDay(utc, zone = zone))
        assertEquals(at(2026, 8, 4, 0), TripSoundtrack.localDay(utc, 1, zone))
        val west = TimeZone.getTimeZone("America/Los_Angeles")
        val there = Calendar.getInstance(west).apply { clear(); set(2026, 7, 3) }.timeInMillis
        assertEquals(there, TripSoundtrack.localDay(utc, zone = west))
    }
}
