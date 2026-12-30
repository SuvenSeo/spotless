package com.music.spotui.data.offline

import com.music.spotui.data.preferences.DownloadQuality
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The downloads' furniture: what they take, what a sweep may drop, and what survives a restore. */
class OfflineFurnitureTest {
    private fun root(): File = Files.createTempDirectory("offline-furniture").toFile().also {
        File(it, "audio").mkdirs(); File(it, "covers").mkdirs(); File(it, "lyrics").mkdirs()
    }

    private fun track(id: String, bytes: Long = 2_000_000, file: String = "$id.flac", at: Long = 1_000) = OfflineTrack(
        trackId = id, title = id, artist = "artist", album = "album", albumId = "", durationMs = 200_000,
        coverUrl = "", file = file, cover = "", source = "test", verified = true, bytes = bytes, addedAt = at,
    )

    private fun file(root: File, name: String, bytes: Int = 2_000_000): String {
        File(root, "audio/$name").writeBytes(ByteArray(bytes))
        return name
    }

    // ── Accounting ──

    @Test fun aCdDownloadIsSizedFromTheSong() {
        // 200 s at ~125 kB/s, plus the cover's share.
        val size = OfflineAccounting.cost(200_000, DownloadQuality.CD)
        assertEquals(200 * 125_000L + OfflineAccounting.PER_SONG_OVERHEAD, size)
    }

    @Test fun aHiResDownloadIsSizedLargerThanACdOne() {
        assertTrue(OfflineAccounting.cost(200_000, DownloadQuality.HI_RES) >
            OfflineAccounting.cost(200_000, DownloadQuality.CD))
    }

    @Test fun theSmallestQualityCountsTheFlacAndTheAacItBecomes() {
        val seconds = 200L
        val expected = seconds * 125_000L + seconds * (AacTranscoder.BITRATE / 8) + OfflineAccounting.PER_SONG_OVERHEAD
        assertEquals(expected, OfflineAccounting.cost(200_000, DownloadQuality.SMALL))
    }

    @Test fun aSongWithoutALengthIsCountedAtFourMinutes() {
        assertEquals(OfflineAccounting.cost(240_000, DownloadQuality.CD), OfflineAccounting.cost(0, DownloadQuality.CD))
    }

    @Test fun aSizeTheSourceReportedIsNotCalledAnEstimate() {
        val reported = OfflineAccounting.cost(200_000, DownloadQuality.CD, reportedBytes = 30_000_000)
        assertFalse(reported.estimated)
        assertEquals(30_000_000 + OfflineAccounting.PER_SONG_OVERHEAD, reported.bytes)
    }

    @Test fun noReportedSizeIsAnEstimateOfTheLength() {
        val estimated = OfflineAccounting.cost(200_000, DownloadQuality.CD, reportedBytes = null)
        assertTrue(estimated.estimated)
        assertEquals(OfflineAccounting.cost(200_000, DownloadQuality.CD), estimated.bytes)
        // A report of a few bytes says nothing about the song.
        assertTrue(OfflineAccounting.cost(200_000, DownloadQuality.CD, reportedBytes = 12).estimated)
    }

    @Test fun theRingStopsAtAFullCircle() {
        assertEquals(0.5f, OfflineAccounting.ringFraction(500, 1000))
        assertEquals(1f, OfflineAccounting.ringFraction(2000, 1000))
        assertEquals(0f, OfflineAccounting.ringFraction(500, 0))
    }

    @Test fun theBudgetHasAFloorAndNeverFallsBelowWhatIsDownloaded() {
        assertEquals(OfflineAccounting.HARD_FLOOR_MB, OfflineAccounting.settle(1, 0))
        assertEquals(0, OfflineAccounting.settle(0, 9_000L * 1024 * 1024))
        // 3 GB downloaded: a 1 GB budget has to follow the library up, a 2 GB one is kept.
        val used = 3L * 1024 * 1024 * 1024
        assertEquals(3072, OfflineAccounting.settle(1024, used))
        assertEquals(3072, OfflineAccounting.settle(2048, used))
    }

    @Test fun aListIsSizedByItsSongs() {
        assertEquals(6_000_000, OfflineAccounting.size(listOf(track("a"), track("b"), track("c"))))
    }

    // ── Pruning ──

    private fun item(key: String, bytes: Long, at: Long) = CachedItem(key, bytes, at)

    @Test fun aCacheWithinItsBudgetIsLeftAlone() {
        val plan = CachePrune.plan(listOf(item("a", 100, 1), item("b", 100, 2)), 1000, emptySet())
        assertTrue(plan.evict.isEmpty())
        assertEquals(200, plan.keptBytes)
    }

    @Test fun aCacheOverItsBudgetDropsTheLeastRecentlyUsedFirst() {
        val plan = CachePrune.plan(
            listOf(item("old", 400, 1), item("mid", 400, 2), item("new", 400, 3)), 900, emptySet(),
        )
        assertEquals(listOf("old"), plan.evict)
        assertEquals(400, plan.freed)
        assertEquals(800, plan.keptBytes)
    }

    @Test fun aSweepStopsAsSoonAsItFits() {
        val plan = CachePrune.plan(
            listOf(item("a", 300, 1), item("b", 300, 2), item("c", 300, 3), item("d", 300, 4)), 600, emptySet(),
        )
        assertEquals(listOf("a", "b"), plan.evict)
        assertEquals(600, plan.keptBytes)
    }

    @Test fun thePlayingAndNextSongsAreNeverDropped() {
        // "current" is the oldest here: the protected set wins over the order.
        val plan = CachePrune.plan(
            listOf(item("current", 500, 1), item("next", 500, 2), item("stale", 500, 3)), 600, setOf("current", "next"),
        )
        assertEquals(listOf("stale"), plan.evict)
        // Over the budget with only protected items left: nothing is taken, the excess is reported.
        val full = CachePrune.plan(
            listOf(item("current", 900, 1), item("next", 900, 2), item("stale", 100, 3)), 600, setOf("current", "next"),
        )
        assertEquals(listOf("stale"), full.evict)
        assertEquals(1800, full.keptBytes)
    }

    @Test fun theMostRecentItemsAreFoundRegardlessOfOrder() {
        val items = listOf(item("a", 1, 10), item("b", 1, 30), item("c", 1, 20))
        assertEquals(setOf("b", "c"), CachePrune.newest(items, 2))
        assertTrue(CachePrune.newest(items, 0).isEmpty())
    }

    @Test fun aSweepOfACacheWithNoBudgetDropsNothing() {
        val plan = CachePrune.plan(listOf(item("a", 10_000, 1)), 0, emptySet())
        assertTrue(plan.evict.isEmpty())
    }

    // ── The restore path ──

    @Test fun anEntryWhoseFileIsGoneIsNoLongerDownloaded() {
        val result = OfflineRestore.reconcile(listOf(track("a"), track("b")), mapOf("a.flac" to 2_000_000))
        assertEquals(listOf("a"), result.downloaded.map { it.trackId })
        assertEquals(listOf("b"), result.dropped.map { it.trackId })
    }

    @Test fun aFileOfAnotherLengthIsNotCountedAsDownloaded() {
        val result = OfflineRestore.reconcile(listOf(track("a", bytes = 2_000_000)), mapOf("a.flac" to 900_000))
        assertTrue(result.downloaded.isEmpty())
        assertEquals(listOf("a"), result.dropped.map { it.trackId })
    }

    @Test fun aFileTheIndexDoesNotListIsKeptAsideNeverDeleted() {
        val result = OfflineRestore.reconcile(emptyList(), mapOf("abc123.flac" to 12_000_000, "notes.txt" to 10))
        assertTrue(result.downloaded.isEmpty())
        assertEquals(listOf("abc123.flac", "notes.txt"), result.strays)
    }

    @Test fun aRestoredIndexWhoseFilesStayedAwayHasNothingDownloaded() {
        val root = root()
        OfflineStore.load(root)
        File(root, "audio/a.flac").writeBytes(ByteArray(2_000_000))
        OfflineStore.add(track("a"))
        assertTrue(OfflineStore.isDownloaded("a"))
        // A restore brought the index back without the audio.
        File(root, "audio/a.flac").delete()
        OfflineStore.load(root)
        assertFalse(OfflineStore.isDownloaded("a"))
        assertTrue(OfflineStore.tracks.isEmpty())
        // Availability is not the durable index. Keep the metadata so a healthy scan can recover.
        assertTrue(File(root, "index.json").readText().contains("\"a\""))
        File(root, "audio/a.flac").writeBytes(ByteArray(2_000_000))
        OfflineStore.load(root)
        assertTrue(OfflineStore.isDownloaded("a"))
    }

    @Test fun anIndexThatLostASongKeepsItsFileAsideAndAsksAgain() {
        val root = root()
        OfflineStore.load(root)
        File(root, "audio/a.flac").writeBytes(ByteArray(2_000_000))
        File(root, "audio/b.flac").writeBytes(ByteArray(2_000_000))
        OfflineStore.add(track("a"))
        OfflineStore.add(track("b"))
        // The index is lost, the files are not: b is not downloaded again by the index's word,
        // and its file is kept instead of swept.
        File(root, "index.json").delete(); File(root, "index.json.bak").delete()
        OfflineStore.load(root)
        assertTrue(OfflineStore.tracks.isEmpty())
        assertTrue(File(root, "recovered/audio/a.flac").exists())
        assertTrue(File(root, "recovered/audio/b.flac").exists())
    }

    @Test fun theFolderAnswersForTheIndexBeforeItIsRead() {
        // The songs on the phone, by the file of each: a tap right after launch sees them.
        val names = setOf("xyz.m4a", "abc.flac", "notes.txt")
        assertEquals(setOf("xyz", "abc"), OfflineStore.presentIn(listOf("xyz", "abc", "gone"), names))
        assertTrue(OfflineStore.presentIn(listOf("xy"), names).isEmpty())
    }

    @Test fun aBatchIsCheckedAgainstTheLibrary() {
        val root = root()
        OfflineStore.load(root)
        File(root, "audio/a.flac").writeBytes(ByteArray(2_000_000))
        File(root, "audio/b.m4a").writeBytes(ByteArray(2_000_000))
        OfflineStore.add(track("a"))
        OfflineStore.add(track("b", file = "b.m4a"))
        assertEquals(setOf("a", "b"), OfflineStore.present(listOf("a", "b", "c")))
    }

    @Test fun batchRemovalKeepsOneWholePreEditBackupAndIgnoresDuplicates() {
        val root = root()
        OfflineStore.load(root)
        for (id in listOf("a", "b", "c")) {
            file(root, "$id.flac")
            OfflineStore.add(track(id))
        }
        val before = File(root, "index.json").readText()
        OfflineStore.removeBatch(listOf("b", "a", "b", "missing"))
        assertEquals(before, File(root, "index.json.bak").readText())
        assertEquals(setOf("c"), OfflineStore.tracks.keys.toSet())
        assertTrue(File(root, "audio/c.flac").exists())
        assertFalse(File(root, "audio/a.flac").exists())
        assertFalse(File(root, "audio/b.flac").exists())
        OfflineStore.load(root)
        assertEquals(setOf("c"), OfflineStore.tracks.keys.toSet())
    }

    // ── Integrity and repair ──

    @Test fun aMissingFileIsMissing() {
        assertEquals(FileVerdict.Missing, OfflineIntegrity.verdict(1000, null))
    }

    @Test fun aFileCutShortIsDamaged() {
        val v = OfflineIntegrity.verdict(2_000_000, 1_200_000)
        assertTrue(v is FileVerdict.Damaged)
    }

    @Test fun aFileTooSmallToBeASongIsDamaged() {
        assertTrue(OfflineIntegrity.verdict(OfflineIntegrity.MIN_BYTES - 1, OfflineIntegrity.MIN_BYTES - 1) is FileVerdict.Damaged)
    }

    @Test fun aFileThatFailsItsFingerprintIsDamaged() {
        assertEquals(FileVerdict.Intact, OfflineIntegrity.verdict(2_000_000, 2_000_000, "abc") { "abc" })
        assertTrue(OfflineIntegrity.verdict(2_000_000, 2_000_000, "abc") { "def" } is FileVerdict.Damaged)
    }

    @Test fun theFingerprintOfAFileIsItsOwnBytes() {
        val f = Files.createTempFile("digest", ".bin").toFile()
        f.writeText("hello")
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", OfflineIntegrity.sha256(f))
    }

    @Test fun aRepairDropsWhatIsGoneAndDeletesWhatIsNotTheSong() {
        val root = root()
        OfflineStore.load(root)
        val good = track("good")
        val cut = track("cut")
        val gone = track("gone")
        File(root, "audio/good.flac").writeBytes(ByteArray(2_000_000))
        File(root, "audio/cut.flac").writeBytes(ByteArray(900_000))
        listOf(good, cut, gone).forEach { OfflineStore.add(it) }
        val report = OfflineStore.repair(redownload = false)
        assertEquals(3, report.checked)
        assertEquals(1, report.intact)
        assertEquals(1, report.missing)
        assertEquals(1, report.damaged)
        assertEquals(setOf("good"), OfflineStore.tracks.keys.toSet())
        assertFalse(File(root, "audio/cut.flac").exists())
    }

    @Test fun theLibraryIsSizedByTheFilesOnThePhone() {
        val root = root()
        OfflineStore.load(root)
        File(root, "audio/a.flac").writeBytes(ByteArray(2_000_000))
        File(root, "audio/b.m4a").writeBytes(ByteArray(1_500_000))
        OfflineStore.add(track("a"))
        OfflineStore.add(track("b", bytes = 1_500_000, file = "b.m4a"))
        val onDisk = File(root, "audio").listFiles()!!.sumOf { it.length() }
        assertEquals(onDisk, OfflineStore.totalBytes())
        assertEquals(3_500_000, OfflineStore.totalBytes())
    }

    // ── The lyrics kept with a download ──

    @Test fun theLyricsOfADownloadedSongAreKeptBesideIt() {
        val root = root()
        OfflineStore.load(root)
        assertTrue(OfflineLyrics.write("abc", "{\"lines\":[]}"))
        assertTrue(OfflineLyrics.isKept("abc"))
        assertEquals("{\"lines\":[]}", OfflineLyrics.read("abc"))
        assertEquals(1, OfflineLyrics.count())
        OfflineLyrics.drop("abc")
        assertFalse(OfflineLyrics.isKept("abc"))
        assertNull(OfflineLyrics.read("abc"))
        assertEquals(0, OfflineLyrics.count())
    }

    @Test fun deletingADownloadDeletesItsLyricsWithIt() {
        val root = root()
        OfflineStore.load(root)
        File(root, "audio/a.flac").writeBytes(ByteArray(2_000_000))
        OfflineStore.add(track("a"))
        OfflineLyrics.write("a", "{\"lines\":[]}")
        OfflineStore.remove("a")
        assertFalse(OfflineLyrics.isKept("a"))
    }

    @Test fun anIdUnfitForAFileNameKeepsNoLyrics() {
        val root = root()
        OfflineStore.load(root)
        assertNull(OfflineStore.lyricsFile("../escape"))
        assertNull(OfflineLyrics.read("../escape"))
        assertFalse(OfflineLyrics.write("../escape", "{}"))
    }

    @Test fun anEntryWrittenBeforeFingerprintsExistedStillReads() {
        val o = JSONObject().put("id", "a").put("file", "a.flac")
        assertNull(OfflineTrack.fromJson(o).sha256)
        val kept = OfflineTrack.fromJson(o.put("sha256", "ab12"))
        assertEquals("ab12", kept.sha256)
    }
}
