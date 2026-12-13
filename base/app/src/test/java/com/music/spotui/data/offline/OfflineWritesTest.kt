/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.offline

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OfflineWritesTest {
    @Test fun blockedDiskDoesNotBlockEditsOrCommitOlderSnapshotsLast() = runBlocking {
        val writer = OfflineWrites("disk-test")
        val committed = mutableListOf<Int>()
        val began = CountDownLatch(1)
        val release = CountDownLatch(1)
        writer.save {
            began.countDown()
            release.await(5, TimeUnit.SECONDS)
            committed.add(1)
        }
        try {
            assertTrue(began.await(5, TimeUnit.SECONDS))
            for (n in 2..5000) writer.save { committed.add(n) }
            assertTrue(committed.isEmpty())
        } finally { release.countDown() }
        writer.awaitSaved()
        assertEquals(listOf(1, 5000), committed)
        writer.save { committed.add(5001) }
        writer.drain()
        assertEquals(listOf(1, 5000, 5001), committed)
    }

    @Test fun cancelledQueueCanPersistEmptyBeforeSwitchingAccounts() {
        val writer = OfflineWrites("disk-test")
        var disk: List<Int>? = null
        val queue = mutableListOf(1, 2)
        val added = queue.toList()
        writer.save { disk = added }
        queue.clear()
        val empty = queue.toList()
        writer.save { disk = empty }
        writer.drain()
        assertEquals(emptyList<Int>(), disk)
    }

    @Test fun filenameLookupKeepsExactIdBoundaries() {
        val names = listOf("abc.flac", "abcd.mp3", "episode:xyz.m4a", "prefix.id.ext", "no-extension")
        val ids = listOf("ab", "abc", "abcd", "abc.", "episode:xyz", "prefix", "prefix.id", "no-extension")
        val set = downloadedFileIds(names)
        assertEquals(ids.filter { id -> names.any { it.startsWith("$id.") } }, ids.filter { it in set })
    }

    @Test fun reverseLookupIndexesOncePerVersionAndRejectsCollisions() {
        var calls = 0
        val index = LocalDownloadIndex<String> { calls++; it.hashCode().toLong() }
        val source = (1..5000).associate { it.toString() to "song$it" }
        repeat(100) { assertEquals("song1", index.find(source, "1".hashCode().toLong())) }
        assertEquals(5000, calls)
        assertNull(index.find(source - "1", "1".hashCode().toLong()))
        assertNull(index.find(mapOf("Aa" to "A", "BB" to "B"), "Aa".hashCode().toLong()))
    }
}
