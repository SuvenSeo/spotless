package com.music.spotui.data.offline

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OfflineStorageRecoveryTest {
    @get:Rule val temp = TemporaryFolder()

    private fun song(id: String) = OfflineTrack(id, "Fixture $id", "Fixture", "Offline", "", 1000, "",
        "$id.flac", "$id.jpg", "test", true, 1, 1)

    private fun put(root: File, id: String, files: Set<String> = setOf("audio", "covers", "lyrics")) {
        mapOf("audio" to "$id.flac", "covers" to "$id.jpg", "lyrics" to "$id.json").forEach { (where, name) ->
            if (where in files) File(root, "$where/$name").apply { parentFile!!.mkdirs(); writeText("x") }
        }
    }

    private fun root(ids: List<String> = listOf("a", "b")) = temp.newFolder().apply {
        ids.forEach { put(this, it) }
        File(this, "index.json").writeText(JSONArray().apply { ids.forEach { put(song(it).toJson()) } }.toString())
        File(this, "index.json.bak").writeBytes(File(this, "index.json").readBytes())
    }

    private fun file(root: File, path: String) = File(root, path)
    private fun ids(root: File): Set<String> {
        val json = JSONArray(file(root, "index.json").readText())
        return (0 until json.length()).mapTo(mutableSetOf()) { json.getJSONObject(it).getString("id") }
    }

    @Test fun unavailableListingPreservesEverythingUntilTwoHealthyReopens() {
        val root = root()
        val expected = root.walkTopDown().filter(File::isFile).associate { it.relativeTo(root).path to it.readBytes().toList() }
        OfflineStore.load(root)
        OfflineStore.load(root) { null }
        assertEquals(OfflineStore.ScanStatus.StorageUnavailable, OfflineStore.scanStatus)
        assertEquals(setOf("a", "b"), OfflineStore.tracks.keys.toSet())
        assertFalse(OfflineStore.removeAll())
        repeat(2) {
            OfflineStore.load(root)
            assertEquals(setOf("a", "b"), OfflineStore.tracks.keys.toSet())
            assertEquals(OfflineStore.ScanStatus.Ready, OfflineStore.scanStatus)
            assertEquals(expected, root.walkTopDown().filter(File::isFile).associate { it.relativeTo(root).path to it.readBytes().toList() })
        }
    }

    @Test fun partialInventoryDoesNotEraseIndexOrMoveSurvivors() {
        val root = root()
        OfflineStore.load(root)
        val complete = requireNotNull(OfflineFolderScan.capture(root))
        OfflineStore.load(root) { complete.copy(audio = complete.audio - "b.flac") }
        assertEquals(OfflineStore.ScanStatus.StorageUnavailable, OfflineStore.scanStatus)
        assertEquals(setOf("a", "b"), OfflineStore.tracks.keys.toSet())
        assertEquals(setOf("a", "b"), ids(root))
        assertTrue(file(root, "audio/b.flac").isFile)
        assertTrue(file(root, "covers/b.jpg").isFile)
        assertTrue(file(root, "lyrics/b.json").isFile)
        assertFalse(file(root, "recovered").exists())
        repeat(2) { OfflineStore.load(root); assertEquals(setOf("a", "b"), OfflineStore.tracks.keys.toSet()) }
    }

    @Test fun readableEmptyFolderKeepsMetadataAndSleevesForRecovery() {
        val root = root()
        listOf("a", "b").forEach { assertTrue(file(root, "audio/$it.flac").delete()) }
        val inventory = requireNotNull(OfflineFolderScan.capture(root))
        assertTrue(inventory.audio.isEmpty())
        OfflineStore.load(root)
        assertTrue(OfflineStore.tracks.isEmpty())
        assertEquals(setOf("a", "b"), ids(root))
        assertTrue(file(root, "covers/b.jpg").isFile)
        assertTrue(file(root, "lyrics/b.json").isFile)
        put(root, "a", setOf("audio")); put(root, "b", setOf("audio"))
        OfflineStore.load(root)
        assertEquals(setOf("a", "b"), OfflineStore.tracks.keys.toSet())
    }

    @Test fun completeScanQuarantinesOrphansWithoutDeleting() {
        val root = root(listOf("a"))
        put(root, "orphan")
        repeat(2) {
            OfflineStore.load(root)
            assertEquals(setOf("a"), OfflineStore.tracks.keys.toSet())
            assertFalse(file(root, "audio/orphan.flac").isFile)
            assertEquals("x", file(root, "recovered/audio/orphan.flac").readText())
            assertEquals("x", file(root, "recovered/covers/orphan.jpg").readText())
            assertEquals("x", file(root, "recovered/lyrics/orphan.json").readText())
        }
    }

    @Test fun explicitBatchDeletionStillRemovesOnlyRequestedDownloads() {
        val root = root()
        OfflineStore.load(root)
        assertTrue(OfflineStore.removeBatch(listOf("a", "a")))
        repeat(2) {
            OfflineStore.load(root)
            assertEquals(setOf("b"), ids(root))
            assertEquals(setOf("b"), OfflineStore.tracks.keys.toSet())
            assertFalse(file(root, "audio/a.flac").exists())
            assertFalse(file(root, "covers/a.jpg").exists())
            assertFalse(file(root, "lyrics/a.json").exists())
            assertTrue(file(root, "audio/b.flac").isFile)
        }
    }

    @Test fun failedIndexWriteLeavesFilesAndStateIntact() {
        val root = root()
        OfflineStore.load(root)
        assertTrue(file(root, "index.json.bak.tmp").mkdir())
        assertFalse(OfflineStore.remove("a"))
        assertEquals(setOf("a", "b"), OfflineStore.tracks.keys.toSet())
        assertEquals(setOf("a", "b"), ids(root))
        assertTrue(file(root, "audio/a.flac").isFile)
        assertTrue(file(root, "covers/a.jpg").isFile)
        assertTrue(file(root, "lyrics/a.json").isFile)
    }

    @Test fun neverQuarantinesAWriterOwnedFile() {
        val root = root(listOf("a"))
        OfflineStore.load(root)
        val generation = OfflineStore.beginDownloadWrite()
        try {
            put(root, "b")
            repeat(2) { OfflineStore.load(root) }
            assertTrue(file(root, "audio/b.flac").isFile)
            assertFalse(OfflineStore.moving { error("must not move the writer's folder") })
            OfflineStore.add(song("b"))
        } finally {
            OfflineStore.endDownloadWrite(generation)
        }
        OfflineStore.load(root)
        assertEquals(setOf("a", "b"), ids(root))
        assertEquals(setOf("a", "b"), OfflineStore.tracks.keys.toSet())
        assertFalse(file(root, "recovered/audio/b.flac").exists())
    }

    @Test fun unreadablePrimaryDoesNotPromoteItsOlderBackupOrMoveFiles() {
        val root = root()
        OfflineStore.load(root)
        val original = file(root, "index.json")
        val parked = file(root, "held-primary")
        assertTrue(original.renameTo(parked))
        assertTrue(original.mkdir())
        file(root, "index.json.bak").writeText(JSONArray().put(song("a").toJson()).toString())
        OfflineStore.load(root)
        assertEquals(OfflineStore.ScanStatus.StorageUnavailable, OfflineStore.scanStatus)
        assertTrue(original.isDirectory)
        assertTrue(file(root, "audio/b.flac").isFile)
        assertEquals(setOf("a", "b"), OfflineStore.tracks.keys.toSet())
        assertTrue(original.delete())
        assertTrue(parked.renameTo(original))
        repeat(2) { OfflineStore.load(root); assertEquals(setOf("a", "b"), ids(root)) }
    }

    @Test fun explicitRescanRecoversOnlyAnIndexedFileWithMatchingDigest() {
        val root = root(emptyList())
        val bytes = ByteArray(16_384) { (it % 127).toByte() }
        fun recovered(id: String, payload: ByteArray) = file(root, "recovered/audio/$id.flac").apply {
            parentFile!!.mkdirs()
            writeBytes(payload)
        }
        val a = recovered("a", bytes)
        val b = recovered("b", bytes.map { (it + 1).toByte() }.toByteArray())
        val digest = checkNotNull(OfflineIntegrity.sha256(a))
        file(root, "index.json").writeText(JSONArray().apply {
            for (id in listOf("a","b")) put(song(id).copy(bytes = bytes.size.toLong(), sha256 = digest).toJson())
        }.toString())
        OfflineStore.load(root)
        assertTrue(OfflineStore.tracks.isEmpty())
        assertEquals(OfflineStore.ScanStatus.Ready, OfflineStore.retryScan())
        assertEquals(setOf("a"), OfflineStore.tracks.keys.toSet())
        assertArrayEquals(bytes, file(root, "audio/a.flac").readBytes())
        assertFalse(a.exists())
        assertTrue(b.exists())
        assertFalse(file(root, "audio/b.flac").exists())
        assertEquals(setOf("a", "b"), ids(root))
    }

    @Test fun unreadableStructureCannotBeMistakenForEmptyAccountStorage() {
        val root = temp.newFolder()
        assertEquals(OfflineAccounts.LocalContents.Empty, OfflineAccounts.contentsOf(root))
        file(root, "audio").writeText("unexpected storage type")
        assertEquals(OfflineAccounts.LocalContents.Unknown, OfflineAccounts.contentsOf(root))
        assertNull(OfflineFolderScan.capture(root))
    }

    @Test fun aLengthMatchWithoutReadableDigestDoesNotAuthorizeRepair() {
        assertEquals(FileVerdict.Unreadable, OfflineIntegrity.verdict(32_000, 32_000, "expected") { null })
    }
}
