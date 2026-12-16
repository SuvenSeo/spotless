/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import okhttp3.Call
import java.io.File
import java.io.IOException

/** The normal entry point for both old full-APK updates and the optional smaller transports. */
internal class UpdateTransfer(private val downloads: UpdateDownload) {
    fun prepare(
        dir: File, release: UpdateChecker.Release, installedBase: File?,
        connecting: () -> Unit, downloading: (Long, Long) -> Unit, verifying: () -> Unit,
        onCall: (Call) -> Unit, check: () -> Unit = {},
    ): File {
        val apk = downloads.fileFor(dir, release)
        val eligible = UpdatePayloads.usable(release)

        fun fetch(spec: UpdateChecker.Release, file: File, exactBytes: Boolean = false) {
            fun attempt() = downloads.download(spec, file, connecting, downloading, verifying, onCall, check, exactBytes)
            try { attempt() } catch (e: IOException) {
                check()
                // Preserve the existing, single automatic resume for an interrupted stream.
                if (file.length() <= 0 || e !is java.net.SocketException && e !is java.net.SocketTimeoutException &&
                    e !is java.net.ProtocolException && e !is java.io.EOFException) throw e
                attempt()
            }
        }

        // A completed, hidden update and a previously started full download take priority.
        // Also skip hashing the installed APK if there are no delta candidates.
        val baseSha = if (!downloads.usablePartial(apk) && installedBase != null &&
            installedBase.length() in 1..UpdatePayloads.MAX_BYTES && eligible.any { it.baseSha256 != null }
        ) try {
            UpdateReconstruction.sha256(installedBase, check)
        } catch (_: IOException) {
            check()
            null
        } else null

        val alternative = eligible.filter { it.baseSha256 == null || it.baseSha256 == baseSha }.minByOrNull { it.bytes }
            .takeUnless { downloads.usablePartial(apk) }
        if (alternative == null) {
            cleanAuxiliary(dir)
            fetch(release, apk)
            return apk
        }
        val spec = release.copy(apkUrl = alternative.url, apkSha256 = alternative.sha256, apkBytes = alternative.bytes,
            transports = emptyList())
        val wire = File(dir, downloads.fileFor(dir, spec).name.removeSuffix(".apk") + ".wire")
        cleanAuxiliary(dir, wire)
        var stage: File? = null
        try {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Update cache directory is unavailable")
            val available = dir.usableSpace
            val remaining = alternative.bytes - (wire.length().takeIf { downloads.usablePartial(wire) } ?: 0L)
            if (available > 0 && available < release.apkBytes + remaining)
                throw IOException("Not enough room for the alternate transfer")
            fetch(spec, wire, exactBytes = true)
            check()
            stage = File.createTempFile("rebuild-", ".apk-stage", dir)
            UpdateReconstruction.unpack(wire, stage, release.apkBytes, release.apkSha256,
                installedBase.takeIf { alternative.baseSha256 != null }, alternative.baseSha256, check)
            check()
            if (!stage.renameTo(apk)) throw IOException("Could not stage the verified update")
            downloads.forget(wire)
            return apk
        } catch (_: IOException) {
            // A requested pause or cancellation must not silently start another download.
            check()
            downloads.forget(wire)
        } finally {
            stage?.delete()
        }
        // One verified alternative, then the known full-APK route. Never chain retries.
        fetch(release, apk)
        return apk
    }

    private fun cleanAuxiliary(dir: File, keep: File? = null) {
        dir.listFiles()?.filter { file ->
            file.isFile && file != keep && file.name != keep?.let { "${it.name}.etag" } &&
                (file.name.endsWith(".part.wire") || file.name.endsWith(".part.wire.etag") ||
                    (file.name.startsWith("rebuild-") && file.name.endsWith(".apk-stage")))
        }?.forEach { it.delete() }
    }
}
