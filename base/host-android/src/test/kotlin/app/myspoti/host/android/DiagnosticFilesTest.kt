/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.host.android

import java.nio.file.Files
import java.util.Date
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticFilesTest {
    @Test fun onlyExpiredOwnedReportsAreRemoved() {
        val dir = Files.createTempDirectory("diagnostics-expiry").toFile()
        try {
            val now = Date(100_000_000L)
            val expired = dir.resolve("diagnostic-20261214-040000.txt").also { it.writeText("old"); it.setLastModified(5_000L) }
            val recent = dir.resolve("diagnostic-20261214-050000-612639633.txt").also { it.writeText("shared"); it.setLastModified(now.time - 1_000L) }
            val unrelated = dir.resolve("diagnostic-user-copy.txt").also { it.writeText("user copy"); it.setLastModified(5_000L) }
            DiagnosticFiles.prune(dir, now)
            assertTrue(!expired.exists())
            assertEquals("shared", recent.readText())
            assertEquals("user copy", unrelated.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun simultaneousExportsKeepAllReportsReadable() {
        val dir = Files.createTempDirectory("diagnostics").toFile()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val jobs = (1..16).map { i ->
                pool.submit<java.io.File> { DiagnosticFiles.write(dir.resolve("shared"), "report-$i", Date(5_000L)) }
            }
            val files = jobs.map { it.get() }
            assertEquals(16, files.toSet().size)
            files.forEachIndexed { i, file ->
                assertEquals("report-${i + 1}", file.readText())
                assertTrue(file.name.startsWith("diagnostic-") && file.name.endsWith(".txt"))
            }
        } finally {
            pool.shutdownNow()
            dir.deleteRecursively()
        }
    }
}
