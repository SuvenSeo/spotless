/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A partial file belongs to exactly one release asset; its full digest is always rechecked. */
internal class UpdateDownload(
    private val http: OkHttpClient,
    private val maxBytes: Long = UpdatePayloads.MAX_BYTES,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val contentRange = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)")

    fun fileFor(dir: File, release: UpdateChecker.Release): File {
        val key = hashString(listOf(release.version, release.apkUrl, release.apkSha256).joinToString("\n"))
        return File(dir, "$key.part.apk")
    }

    fun forget(file: File) {
        file.delete()
        etagFile(file).delete()
    }

    fun usablePartial(file: File): Boolean =
        file.isFile && file.length() in 1..maxBytes && now() - file.lastModified() in 0..PARTIAL_TTL_MS

    fun download(
        release: UpdateChecker.Release,
        file: File,
        connecting: () -> Unit,
        downloading: (Long, Long) -> Unit,
        verifying: () -> Unit,
        onCall: (Call) -> Unit = {},
        check: () -> Unit = {},
        exactBytes: Boolean = false,
    ) {
        val expected = release.apkSha256
        val canResume = resumable(release)
        if (expected.isNotEmpty() && !canResume) throw InvalidDownload("Invalid update checksum")
        if (exactBytes && (!canResume || release.apkBytes !in 1..maxBytes)) throw InvalidDownload("Invalid transfer size")
        val limit = if (exactBytes) release.apkBytes else maxBytes
        check()
        val dir = checkNotNull(file.parentFile).apply { mkdirs() }
        val metadata = etagFile(file)
        // Keep only the active release's partial, and do not revive old or implausible data.
        dir.listFiles()?.filter {
            it.isFile && it != file && it != metadata &&
                (it.name.endsWith(".part.apk") || it.name.endsWith(".part.apk.etag") || it.name.matches(Regex("myspoti-[0-9].*\\.apk")))
        }?.forEach { it.delete() }
        if (!canResume || !usablePartial(file) || file.length() > limit) forget(file)
        try {
            // A hidden download may already be complete. Never trust the size alone.
            // The caller re-checks package, version and signers even on this path.
            if (canResume && file.length() > 0 && (release.apkBytes == 0L || release.apkBytes == file.length())) {
                if (UpdateReconstruction.sha256(file, check) == expected) {
                    verifying()
                    return
                }
            }
            var mayRestart = file.length() > 0
            while (true) {
                val offset = if (canResume) file.length() else 0
                val validator = if (offset > 0 && metadata.length() in 1..512)
                    metadata.readText().takeIf(::strongEtag) else null
                val req = Request.Builder().url(release.apkUrl)
                    .header("Accept-Encoding", "identity")
                    .apply {
                        if (offset > 0) {
                            header("Range", "bytes=$offset-")
                            validator?.let { header("If-Range", it) }
                        }
                    }.build()
                connecting()
                val complete = http.newCall(req).also(onCall).execute().use { response ->
                    val resumed = response.code == 206
                    val body = response.body
                    val length = body.contentLength()
                    val tag = response.header("ETag")?.takeIf(::strongEtag)
                    val encoding = response.header("Content-Encoding")
                    if (encoding != null && !encoding.equals("identity", ignoreCase = true))
                        throw InvalidDownload("Unexpected update encoding")
                    val total = when {
                        resumed -> {
                            val m = response.header("Content-Range")?.let(contentRange::matchEntire)
                            val start = m?.groupValues?.get(1)?.toLongOrNull()
                            val end = m?.groupValues?.get(2)?.toLongOrNull()
                            val all = m?.groupValues?.get(3)?.toLongOrNull()
                            // A resume must be contiguous and cover the entire remaining archive.
                            if (offset == 0L || start != offset || all == null || all <= offset ||
                                all > limit || end != all - 1 || (length >= 0 && length != all - offset) ||
                                (validator != null && validator != tag)) return@use false
                            all
                        }
                        response.code == 200 -> length
                        response.code == 416 && offset > 0 -> return@use false
                        else -> throw IOException("HTTP ${response.code}")
                    }
                    if (total > limit || exactBytes && total >= 0 && total != limit)
                        throw InvalidDownload("Unexpected transfer size")
                    val progressTotal = if (exactBytes) limit else total
                    file.outputStreamForUpdate(append = resumed).buffered(64 * 1024).use { out ->
                        if (!resumed) {
                            // Only write the new validator after truncating the old data.
                            metadata.delete()
                            if (canResume && tag != null) metadata.writeText(tag)
                        }
                        var done = if (resumed) offset else 0
                        var shown = -1L
                        downloading(done, progressTotal)
                        body.byteStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                check()
                                val n = input.read(buffer)
                                if (n < 0) break
                                done += n
                                if (done > limit || (total >= 0 && done > total))
                                    throw InvalidDownload("Update is too large")
                                out.write(buffer, 0, n)
                                val tick = if (progressTotal > 0) done * 100 / progressTotal else done / 262144
                                if (tick != shown) {
                                    shown = tick
                                    downloading(done, progressTotal)
                                }
                            }
                        }
                        if (progressTotal >= 0 && done != progressTotal) throw java.io.EOFException("Update download was interrupted")
                    }
                    true
                }
                if (!complete) {
                    forget(file)
                    if (mayRestart) { mayRestart = false; continue }
                    throw InvalidDownload("Invalid update download range")
                }
                verifying()
                if (canResume && UpdateReconstruction.sha256(file, check) != expected) {
                    // A stale or damaged partial gets one clean attempt before failing.
                    forget(file)
                    if (offset > 0 && mayRestart) { mayRestart = false; continue }
                    throw InvalidDownload("Update checksum did not match")
                }
                return
            }
        } catch (failure: Exception) {
            if (!canResume || failure is InvalidDownload || file.length() == 0L) forget(file)
            throw failure
        }
    }

    private fun etagFile(file: File) = File(file.parentFile, "${file.name}.etag")
    private fun strongEtag(s: String) = s.length in 2..512 && s.first() == '"' && s.last() == '"' &&
        s.all { it.code in 32..126 }
    private fun File.outputStreamForUpdate(append: Boolean) = java.io.FileOutputStream(this, append)
    internal class InvalidDownload(description: String) : IOException(description)

    companion object {
        private val digestPattern = Regex("[a-f0-9]{64}")
        fun resumable(release: UpdateChecker.Release) = digestPattern.matches(release.apkSha256)
        private const val PARTIAL_TTL_MS = 48L * 60 * 60 * 1000
        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
        private fun hashString(value: String) = hex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))
    }
}
