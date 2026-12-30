/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.host.android

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Independent login, Settings and debug exports must not share a formatter or overwrite one another. */
internal object DiagnosticFiles {
    private const val MAX_AGE = 24 * 60 * 60 * 1_000L
    private val owned = Regex("""diagnostic-[0-9]{8}-[0-9]{6}(?:-[0-9]+)?[.]txt""")

    @Synchronized fun prune(dir: File, now: Date = Date()) {
        for (file in dir.listFiles().orEmpty()) {
            if (file.isFile && owned.matches(file.name) && now.time - file.lastModified() >= MAX_AGE) file.delete()
        }
    }

    @Synchronized fun write(dir: File, report: String, now: Date = Date()): File {
        prune(dir, now)
        check(dir.isDirectory || dir.mkdirs() || dir.isDirectory)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)
        val first = File(dir, "diagnostic-$stamp.txt")
        val file = if (first.createNewFile()) first else File.createTempFile("diagnostic-$stamp-", ".txt", dir)
        try {
            file.writeText(report)
            return file
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }
}
