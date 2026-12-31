package com.music.spotui.data.local

import com.music.spotui.data.history.ImportedPlays
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Imported plays in the listening record: joined, taken out again, and moved with their account. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ListenHistoryImportTest {
    private val key = "0123456789abcdef01234567"
    private val other = "fedcba9876543210fedcba98"
    private val song = "spotify:track:4uLU6hMCjMI75M1A2tKUQC"
    private lateinit var dir: File
    private lateinit var record: String

    @Before fun start() {
        val app = RuntimeEnvironment.getApplication()
        dir = app.filesDir
        clean()
        record = """{"v":2,"at":10000000,"key":"$song","title":"Song","artist":"A","album":"Album","cover":"c","ms":200000,"src":"SPOTIFY","artists":["A"],"ctx":""}""" + "\n"
        File(dir, "listen_history.jsonl").writeText(record)
        File(dir, "listen_history.owner").writeText(key)
        ListenHistory.init(app)
        ListenHistory.coversChanged()
    }

    @After fun clean() {
        listOf("listen_history.jsonl", "listen_history.owner", "listen_history.imported.tsv").forEach { File(dir, it).delete() }
        File(dir, "listen-history").deleteRecursively()
        ListenHistory.coversChanged()
    }

    private fun play(at: Long) = ImportedPlays.listen(at, 200_000, song, "Song", "A", "Album")

    @Test fun importedPlaysJoinTheRecordOnceAndLeaveItAsItWas() {
        val done = ListenHistory.addImported(key, listOf(play(1_000_000), play(5_000_000), play(10_000_000)))!!
        assertEquals(2, done.added)
        assertEquals(1, done.alreadyHere)
        assertEquals(listOf(1_000_000L, 5_000_000L, 10_000_000L), ListenHistory.all().map { it.atMs })
        val again = ListenHistory.addImported(key, listOf(play(1_000_000), play(20_000_000)))!!
        assertEquals(1, again.added)
        assertEquals(3, ListenHistory.importedCount())
        assertTrue(ListenHistory.removeImported(key))
        assertEquals(listOf(10_000_000L), ListenHistory.everything().map { it.atMs })
        assertEquals(record, File(dir, "listen_history.jsonl").readText())
        assertFalse(File(dir, "listen_history.imported.tsv").exists())
    }

    @Test fun anImportNeverLandsInAnotherAccount() {
        assertNull(ListenHistory.addImported(other, listOf(play(1_000_000))))
        assertFalse(ListenHistory.removeImported(other))
        assertEquals(1, ListenHistory.everything().size)
    }

    @Test fun importedPlaysFollowTheirAccount() {
        ListenHistory.addImported(key, listOf(play(1_000_000)))
        ListenHistory.park(key)
        assertTrue(ListenHistory.everything().isEmpty())
        ListenHistory.claim(other)
        assertTrue(ListenHistory.everything().isEmpty())
        ListenHistory.claim(key)
        assertEquals(2, ListenHistory.everything().size)
        assertEquals(1, ListenHistory.importedCount())
        ListenHistory.park(key)
        assertTrue(ListenHistory.forget(key))
        assertTrue(File(dir, "listen-history").listFiles().orEmpty().none { it.name.startsWith(key) })
    }

    @Test fun clearingTheHistoryTakesTheImportToo() {
        ListenHistory.addImported(key, listOf(play(1_000_000)))
        assertTrue(ListenHistory.clear(keepOwner = true, expectedOwner = key))
        assertTrue(ListenHistory.everything().isEmpty())
        assertFalse(File(dir, "listen_history.imported.tsv").exists())
    }
}
