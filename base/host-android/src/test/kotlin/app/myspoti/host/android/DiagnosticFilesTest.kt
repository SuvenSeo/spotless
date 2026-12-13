/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.host.android

import java.nio.file.Files
import java.util.Date
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticFilesTest {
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
