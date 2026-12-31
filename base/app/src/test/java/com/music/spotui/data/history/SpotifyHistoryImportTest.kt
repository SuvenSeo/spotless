package com.music.spotui.data.history

import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.ListenHistory.Listen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Reading Spotify's "Extended streaming history", and joining it to the record without counting a play twice. */
class SpotifyHistoryImportTest {
    @get:Rule val folder = TemporaryFolder()

    private val song = "spotify:track:4uLU6hMCjMI75M1A2tKUQC"

    private fun line(
        ts: String = "2021-03-04T18:30:00Z", ms: Long = 200_000, uri: String? = song, track: String? = "Song",
        artist: String = "Tyler, The Creator", private: Boolean = false, extra: String = "",
    ) = """{"ts":"$ts","username":"someone","platform":"Android OS 11 (Samsung)","ms_played":$ms,"conn_country":"LK",
        "ip_addr_decrypted":"203.0.113.9","user_agent_decrypted":"unknown","master_metadata_track_name":${track?.let { "\"$it\"" }},
        "master_metadata_album_artist_name":"$artist","master_metadata_album_album_name":"Album","spotify_track_uri":${uri?.let { "\"$it\"" }},
        "episode_name":null,"episode_show_name":null,"spotify_episode_uri":null,"reason_start":"clickrow","skipped":null,
        "offline":false,"incognito_mode":$private$extra}"""

    private fun read(text: String, reader: SpotifyHistoryReader = SpotifyHistoryReader()) =
        reader.apply { read(ByteArrayInputStream(text.toByteArray())) }

    private fun zip(vararg files: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z ->
            files.forEach { (name, text) -> z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
        }
    }.toByteArray()

    private fun own(endMs: Long, playedMs: Long = 200_000, key: String = song, title: String = "Song", artist: String = "Tyler, The Creator") =
        Listen(endMs, key, title, artist, "Album", "cover", playedMs, ListenHistory.Source.SPOTIFY, listOf(artist, "Guest"), durationMs = 210_000)

    private fun imported(endMs: Long, playedMs: Long = 200_000, key: String = song, title: String = "Song", artist: String = "Tyler, The Creator") =
        ImportedPlays.listen(endMs, playedMs, key, title, artist, "Album")

    // ── Reading ──

    @Test fun aPlayKeepsItsSongAndItsTimes() {
        val play = read("[${line()}]").plays.single()
        assertEquals(song, play.key)
        assertEquals("Song", play.title)
        assertEquals(listOf("Tyler, The Creator"), play.artists)
        assertEquals("Album", play.album)
        assertEquals(Instant.parse("2021-03-04T18:30:00Z").toEpochMilli(), play.endedAtMs)
        assertEquals(play.endedAtMs - 200_000, play.startedAtMs)
        assertTrue(play.imported)
        assertTrue(play.counted)
    }

    @Test fun whereAndOnWhatItPlayedIsNeverKept() {
        val file = File(folder.root, "listens.imported.tsv")
        ImportedPlays.write(file, read("[${line()}]").plays)
        val text = file.readText()
        for (secret in listOf("203.0.113.9", "LK", "Samsung", "someone", "unknown")) assertFalse("$secret was stored", text.contains(secret))
        assertEquals(6, text.trim().split('\t').size)
    }

    @Test fun onlyPlaysTheRecapWouldCountComeIn() {
        val reader = read("[${line(ms = 29_999)},${line(ms = 30_000, ts = "2021-03-04T19:00:00Z")},${line(private = true)}]")
        assertEquals(1, reader.plays.size)
        assertEquals(1, reader.short)
        assertEquals(1, reader.privateSession)
    }

    @Test fun aPodcastIsAnEpisodeAndALineWithoutANameIsNothing() {
        val episode = line(uri = null, track = null).replace("\"episode_name\":null", "\"episode_name\":\"Part 1\"")
            .replace("\"episode_show_name\":null", "\"episode_show_name\":\"The Show\"")
            .replace("\"spotify_episode_uri\":null", "\"spotify_episode_uri\":\"spotify:episode:5uLU6hMCjMI75M1A2tKUQC\"")
        val plays = read("[$episode,${line(uri = null, track = null)},${line(ts = "not a date")}]").plays
        assertEquals(listOf("Part 1"), plays.map { it.title })
        assertEquals(true, plays.single().episode)
        assertEquals("The Show", plays.single().artist)
        assertEquals(false, read("[${line()}]").plays.single().episode)
    }

    @Test fun fieldsSpotifyAddsLaterAreSteppedOver() {
        assertEquals(1, read("[${line(extra = ",\"new_thing\":{\"a\":[1,2,{\"b\":null}]}")}]").plays.size)
    }

    @Test fun theZipIsReadWithoutUnpackingItAndOnlyItsAudioFiles() {
        val reader = SpotifyHistoryReader()
        reader.read(ByteArrayInputStream(zip(
            "Spotify Extended Streaming History/ReadMeFirst.pdf" to "%PDF",
            "Spotify Extended Streaming History/Streaming_History_Audio_2019-2021_0.json" to "[${line()}]",
            "Spotify Extended Streaming History/Streaming_History_Audio_2021_1.json" to "[${line(ts = "2021-06-01T08:00:00Z")}]",
            "Spotify Extended Streaming History/Streaming_History_Video_2019.json" to "[${line(ts = "2021-07-01T08:00:00Z")}]",
        )))
        assertEquals(2, reader.files)
        assertEquals(2, reader.plays.size)
        assertEquals(0, reader.broken)
    }

    @Test fun theShortHistoryIsRecognised() {
        val short = """[{"endTime":"2021-03-04 18:30","artistName":"A","trackName":"Song","msPlayed":200000}]"""
        assertTrue(read(short).run { shortKind && files == 0 && plays.isEmpty() })
        val zipped = SpotifyHistoryReader().apply { read(ByteArrayInputStream(zip("MyData/StreamingHistory_music_0.json" to short))) }
        assertTrue(zipped.shortKind && zipped.files == 0)
    }

    @Test fun aFileThatBreaksOffKeepsWhatCameBeforeAndSaysSo() {
        val reader = read("[${line()},{\"ts\":\"2021-03")
        assertEquals(1, reader.plays.size)
        assertEquals(1, reader.broken)
        assertEquals(1, read("not json at all").broken)
        assertEquals(0, read("[]").run { files + broken })
    }

    @Test fun aZipCutShortKeepsWhatCameBeforeAndSaysSo() {
        val whole = zip(
            "Streaming_History_Audio_2019_0.json" to "[${line()}]",
            "Streaming_History_Audio_2021_1.json" to "[${(0 until 400).joinToString(",") { line(ts = Instant.ofEpochSecond(1_622_534_400L + it * 977L).toString(), ms = 30_000L + it * 7_919L) }}]",
        )
        val reader = SpotifyHistoryReader().apply { read(ByteArrayInputStream(whole.copyOf(whole.size / 2))) }
        assertTrue(reader.plays.isNotEmpty())
        assertTrue(reader.broken > 0)
    }

    @Test fun playsMadeWhileDontCountThisWasOnStayOut() {
        val end = Instant.parse("2021-03-04T18:30:00Z").toEpochMilli()
        val spans = listOf(QuietSpan(end - 100_000, end + 5_000))
        val reader = SpotifyHistoryReader(notCounted = { from, to -> DontCountRules.covers(spans, from, to) })
        read("[${line()},${line(ts = "2021-03-04T19:30:00Z")}]", reader)
        assertEquals(1, reader.plays.size)
        assertEquals(1, reader.paused)
    }

    // ── The file on the phone ──

    @Test fun whatIsWrittenIsWhatIsReadBack() {
        val file = File(folder.root, "a/listens.imported.tsv")
        val plays = listOf(imported(1_000_000, title = "Tab\tand\nline"), imported(2_000_000, key = "spotify:episode:5uLU6hMCjMI75M1A2tKUQC"))
        ImportedPlays.write(file, plays)
        file.appendText("a broken line\n1\t2\n")
        val back = ImportedPlays.read(file)
        assertEquals(listOf("Tab and line", "Song"), back.map { it.title })
        assertEquals(plays.map { it.atMs to it.playedMs }, back.map { it.atMs to it.playedMs })
        assertEquals(listOf(false, true), back.map { it.episode })
        assertTrue(back.all { it.imported })
        assertTrue(ImportedPlays.read(File(folder.root, "none")).isEmpty())
    }

    // ── Counting once ──

    @Test fun theSameFileTwiceAddsNothing() {
        val plays = listOf(imported(1_000_000), imported(5_000_000))
        assertEquals(plays, HistoryFold.distinct(plays + plays))
        // The longer of two lines for one play is the play.
        assertEquals(200_000L, HistoryFold.distinct(listOf(imported(1_000_000, 90_000), imported(1_000_000))).single().playedMs)
    }

    @Test fun aPlayBothRecordsHaveIsCountedOnceAndOursIsKept() {
        val ours = own(10_000_000)
        // Spotify's clock is a few seconds off.
        val merged = HistoryFold.merge(listOf(ours), listOf(imported(10_004_000), imported(90_000_000)))
        assertEquals(2, merged.size)
        assertSame(ours, merged.first())
        assertTrue(merged.last().imported)
    }

    @Test fun theSameSongUnderAnotherSpotifyIdIsStillTheSamePlay() {
        val merged = HistoryFold.merge(
            listOf(own(10_000_000, key = "local:12")), listOf(imported(10_000_000, title = "SONG ")),
        )
        assertEquals(1, merged.size)
    }

    @Test fun anotherSongAtThatMomentAndTheSameSongLaterBothStay() {
        val merged = HistoryFold.merge(listOf(own(10_000_000)), listOf(
            imported(10_000_000, key = "spotify:track:6uLU6hMCjMI75M1A2tKUQC", title = "Other"),
            imported(10_600_000),
        ))
        assertEquals(3, merged.size)
    }

    @Test fun aPauseInOursAndASongOnRepeatAreNotCountedAgain() {
        // Ours cut one play in two at a pause; Spotify's file has it as one line ending with the second part.
        val paused = HistoryFold.merge(listOf(own(1_000_000, 80_000), own(1_500_000, 120_000)), listOf(imported(1_500_000)))
        assertEquals(2, paused.size)
        // Ours holds a song on repeat as one long line; Spotify's has a line for each time round.
        val repeat = HistoryFold.merge(listOf(own(10_000_000, 600_000)), listOf(imported(9_600_000), imported(9_800_000), imported(10_000_000)))
        assertEquals(1, repeat.size)
    }

    @Test fun aSkipOfOursDoesNotHideAPlay() {
        assertEquals(2, HistoryFold.merge(listOf(own(1_000_000, 10_000)), listOf(imported(1_000_000))).size)
    }

    @Test fun theRecordStaysInOrderAndLearnsCoversAndCredits() {
        val merged = HistoryFold.merge(
            listOf(own(10_000_000)),
            listOf(
                imported(500_000),
                imported(700_000, key = "spotify:track:6uLU6hMCjMI75M1A2tKUQC", title = "Other"),
                imported(900_000, key = "spotify:track:7uLU6hMCjMI75M1A2tKUQC", title = "Third", artist = "Someone"),
            ),
            cover = { id -> "found".takeIf { id.startsWith("7") } },
        )
        assertEquals(listOf(500_000L, 700_000L, 900_000L, 10_000_000L), merged.map { it.atMs })
        assertEquals(listOf("Tyler, The Creator", "Guest"), merged[0].artists)
        assertEquals(210_000L, merged[0].durationMs)
        assertEquals("cover", merged[1].cover)
        assertEquals("found", merged[2].cover)
        assertNull(merged[2].durationMs)
    }

    @Test fun withNothingImportedTheRecordIsUntouched() {
        val ours = listOf(own(5_000_000), own(1_000_000))
        assertSame(ours, HistoryFold.merge(ours, emptyList()))
    }
}
