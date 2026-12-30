/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import okhttp3.Call
import java.io.File
import java.io.IOException

/** The normal entry point for both old full-APK updates and the optional smaller transports. */
internal class UpdateTransfer(private val downloads: UpdateDownload) {
    enum class Route { FULL, COMPRESSED, PATCH }
    enum class Fallback { STORAGE, TRANSFER }
    data class Plan(
        val route: Route,
        val bytes: Long,
        val fullBytes: Long,
        val neededSpace: Long,
        val available: Long?,
        val resumed: Boolean,
        internal val alternative: UpdatePayload? = null,
    )
    class NotEnoughStorage : IOException("Not enough storage for the APK")
    class FullDownloadApproval(val reason: Fallback) : IOException("Full APK approval required")

    /** The displayed estimate and the actual transfer use the same digest-based decision. */
    fun plan(dir: File, release: UpdateChecker.Release, installedBase: File?, forceFull: Boolean = false,
        check: () -> Unit = {}): Plan {
        val apk = downloads.fileFor(dir, release)
        val resumed = !forceFull && downloads.usablePartial(apk)
        val eligible = if (forceFull || resumed) emptyList() else UpdatePayloads.usable(release, expectedRepo = app.myspoti.engine.BuildConfig.UPDATE_REPO)
        val baseSha = if (installedBase != null && installedBase.length() in 1..UpdatePayloads.MAX_BYTES &&
            eligible.any { it.baseSha256 != null }) try {
            UpdateReconstruction.sha256(installedBase, check)
        } catch (_: IOException) {
            check()
            null
        } else null

        val alternative = eligible.filter { it.baseSha256 == null || it.baseSha256 == baseSha }.minByOrNull { it.bytes }
        val bytes = alternative?.bytes ?: release.apkBytes
        val file = alternative?.let { wireFile(dir, spec(release, it)) } ?: apk
        val part = if (downloads.usablePartial(file) && bytes > 0) file.length().coerceAtMost(bytes) else 0L
        val available = (if (dir.isDirectory) dir else dir.parentFile)?.usableSpace?.takeIf { it > 0 }
        val needed = if (alternative != null) release.apkBytes + bytes - part else (bytes - part).coerceAtLeast(0)
        return Plan(
            when { alternative == null -> Route.FULL; alternative.baseSha256 == null -> Route.COMPRESSED; else -> Route.PATCH },
            bytes, release.apkBytes, needed, available, part > 0, alternative,
        )
    }

    private fun spec(release: UpdateChecker.Release, option: UpdatePayload): UpdateChecker.Release =
        release.copy(apkUrl = option.url, apkSha256 = option.sha256, apkBytes = option.bytes, transports = emptyList())

    private fun wireFile(dir: File, spec: UpdateChecker.Release): File =
        File(dir, downloads.fileFor(dir, spec).name.removeSuffix(".apk") + ".wire")

    fun prepare(
        dir: File, release: UpdateChecker.Release, installedBase: File?,
        connecting: () -> Unit, downloading: (Long, Long) -> Unit, verifying: () -> Unit,
        onCall: (Call) -> Unit, check: () -> Unit = {}, forceFull: Boolean = false,
        beforeFallback: (Fallback) -> Unit = {},
    ): File {
        val apk = downloads.fileFor(dir, release)
        val selected = plan(dir, release, installedBase, forceFull, check)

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

        fun full() {
            val full = plan(dir, release, installedBase = null, forceFull = true, check = check)
            if (full.available != null && full.neededSpace > full.available) throw NotEnoughStorage()
            cleanAuxiliary(dir)
            fetch(release, apk)
        }

        val alternative = selected.alternative
        if (alternative == null) {
            full()
            return apk
        }
        val spec = spec(release, alternative)
        val wire = wireFile(dir, spec)
        cleanAuxiliary(dir, wire)
        var stage: File? = null
        val fallback = try {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Update cache directory is unavailable")
            if (selected.available != null && selected.available < selected.neededSpace) throw NotEnoughStorage()
            fetch(spec, wire, exactBytes = true)
            check()
            stage = File.createTempFile("rebuild-", ".apk-stage", dir)
            UpdateReconstruction.unpack(wire, stage, release.apkBytes, release.apkSha256,
                installedBase.takeIf { alternative.baseSha256 != null }, alternative.baseSha256, check)
            check()
            if (!stage.renameTo(apk)) throw IOException("Could not stage the verified update")
            downloads.forget(wire)
            return apk
        } catch (e: IOException) {
            // Pausing/cancelling must never silently start another transfer. Free the staging space
            // before asking about the larger download, and never chain through multiple alternates.
            check()
            downloads.forget(wire)
            if (e is NotEnoughStorage) Fallback.STORAGE else Fallback.TRANSFER
        } finally {
            stage?.delete()
        }
        check()
        beforeFallback(fallback)
        check()
        full()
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
