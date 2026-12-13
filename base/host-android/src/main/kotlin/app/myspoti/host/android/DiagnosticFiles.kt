/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.host.android

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Independent login, Settings and debug exports must not share a formatter or overwrite one another. */
internal object DiagnosticFiles {
    fun write(dir: File, report: String, now: Date = Date()): File {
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
