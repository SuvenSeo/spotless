/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class UpdateDownloadTest {
    @get:Rule val temp = TemporaryFolder()
    private val apk = "fixture-apk-with-more-bytes-to-resume".toByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private val downloader = UpdateDownload(
        OkHttpClient.Builder().retryOnConnectionFailure(false).callTimeout(5, TimeUnit.SECONDS).build(),
    )
    private val cut = 12

    @Test fun interruptedDownloadResumesWithRangeAndIfRange() {
        withServer(
            Response("200 OK", apk.copyOf(cut), apk.size, etag = "\"same\""),
            Response("206 Partial Content", apk.copyOfRange(cut, apk.size), range = "bytes $cut-${apk.lastIndex}/${apk.size}", etag = "\"same\""),
        ) { release, seen ->
            val file = downloader.fileFor(temp.root, release)
            assertTrue(runCatching { downloader.download(release, file, {}, { _, _ -> }, {}) }.exceptionOrNull() is IOException)
            assertEquals(cut.toLong(), file.length())
            val stages = mutableListOf<String>()
            downloader.download(release, file, { stages.add("connect") },
                { bytes, total -> stages.add("$bytes/$total") }, { stages.add("verify") })
            assertTrue(seen[1].contains("range: bytes=$cut-"))
            assertTrue(seen[1].contains("if-range: \"same\""))
            assertEquals(listOf("connect", "$cut/${apk.size}", "${apk.size}/${apk.size}", "verify"), stages)
            assertArrayEquals(apk, file.readBytes())
        }
    }

    @Test fun invalidRangeRestartsOnceWithoutAppending() {
        withServer(
            Response("200 OK", apk.copyOf(cut), apk.size, etag = "\"same\""),
            Response("206 Partial Content", apk.copyOfRange(cut, apk.size), range = "bytes 1-${apk.lastIndex}/${apk.size}"),
            Response("200 OK", apk),
        ) { release, seen ->
            val file = downloader.fileFor(temp.root, release)
            assertTrue(runCatching { downloader.download(release, file, {}, { _, _ -> }, {}) }.isFailure)
            downloader.download(release, file, {}, { _, _ -> }, {})
            assertEquals(3, seen.size)
            assertFalse(seen.last().contains("range:"))
            assertArrayEquals(apk, file.readBytes())
        }
    }

    @Test fun fullReplyToRangeOverwritesPartialAndVerifies() {
        withServer(
            Response("200 OK", apk.copyOf(cut), apk.size, etag = "\"old\""),
            Response("200 OK", apk, etag = "\"new\""),
        ) { release, seen ->
            val file = downloader.fileFor(temp.root, release)
            assertTrue(runCatching { downloader.download(release, file, {}, { _, _ -> }, {}) }.isFailure)
            downloader.download(release, file, {}, { _, _ -> }, {})
            assertTrue(seen[1].contains("if-range: \"old\""))
            assertArrayEquals(apk, file.readBytes())
        }
    }

    @Test fun digestMismatchIsRejectedAndNeverReusedByAnotherRelease() {
        withServer(Response("200 OK", apk.copyOf(apk.size).apply { this[0] = 0 })) { release, _ ->
            val file = downloader.fileFor(temp.root, release)
            assertNotEquals(file, downloader.fileFor(temp.root, release.copy(version = "14.0.4")))
            assertNotEquals(file, downloader.fileFor(temp.root, release.copy(apkUrl = release.apkUrl + "?other")))
            assertNotEquals(file, downloader.fileFor(temp.root, release.copy(apkSha256 = "0".repeat(64))))
            assertTrue(runCatching { downloader.download(release, file, {}, { _, _ -> }, {}) }.isFailure)
            assertFalse(file.exists())
        }
    }

    @Test fun checkedArchiveReopensWithoutAnotherDownloadAndRechecksSha() {
        withServer(Response("200 OK", apk)) { release, seen ->
            val file = downloader.fileFor(temp.root, release)
            val asset = release.copy(apkBytes = apk.size.toLong())
            var checks = 0
            repeat(2) {
                downloader.download(asset, file, {}, { _, _ -> }, { checks++ })
            }
            assertEquals(2, checks)
            assertEquals(1, seen.size)
            assertArrayEquals(apk, file.readBytes())
            assertTrue(UpdateDownload.resumable(release))
            assertFalse(UpdateDownload.resumable(release.copy(apkSha256 = "")))
            assertFalse(UpdateDownload.resumable(release.copy(apkSha256 = "z".repeat(64))))
        }
    }

    @Test fun sameSizeCorruptCachedApkCannotSkipVerification() {
        withServer(Response("416 Range Not Satisfiable", byteArrayOf()), Response("200 OK", apk)) { release, seen ->
            val file = downloader.fileFor(temp.root, release)
            file.writeBytes(apk.copyOf().apply { this[0] = 0 })
            downloader.download(release.copy(apkBytes = apk.size.toLong()), file, {}, { _, _ -> }, {})
            assertEquals(2, seen.size)
            assertTrue(seen.first().contains("range: bytes=${apk.size}-"))
            assertFalse(seen.last().contains("range:"))
            assertArrayEquals(apk, file.readBytes())
        }
    }

    @Test fun cancellingBeforeConnectDoesNotDisturbValidPartialOrVerifyAnything() {
        withServer(Response("206 Partial Content", apk.copyOfRange(cut, apk.size),
            range = "bytes $cut-${apk.lastIndex}/${apk.size}")) { release, seen ->
            val file = downloader.fileFor(temp.root, release)
            file.writeBytes(apk.copyOf(cut))
            var verified = false
            val paused = runCatching {
                downloader.download(release, file, {}, { _, _ -> }, { verified = true }, onCall = { it.cancel() })
            }
            assertTrue(paused.exceptionOrNull() is IOException)
            assertFalse(verified)
            assertArrayEquals(apk.copyOf(cut), file.readBytes())
            downloader.download(release, file, {}, { _, _ -> }, { verified = true })
            assertTrue(verified)
            assertEquals(1, seen.size)
            assertArrayEquals(apk, file.readBytes())
        }
    }

    private data class Response(
        val status: String, val bytes: ByteArray, val length: Int = bytes.size,
        val range: String? = null, val etag: String? = null,
    )

    private fun withServer(vararg replies: Response, action: (UpdateChecker.Release, List<String>) -> Unit) {
        ServerSocket(0, 8, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val seen = CopyOnWriteArrayList<String>()
            val serving = thread(isDaemon = true) {
                try {
                    replies.forEach { reply ->
                        server.accept().use { socket ->
                            socket.soTimeout = 5000
                            val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                            val request = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                            seen.add(request.joinToString("\n").lowercase())
                            val headers = buildString {
                                append("HTTP/1.1 ${reply.status}\r\nConnection: close\r\nContent-Length: ${reply.length}\r\n")
                                reply.range?.let { append("Content-Range: $it\r\n") }
                                reply.etag?.let { append("ETag: $it\r\n") }
                                append("\r\n")
                            }
                            socket.getOutputStream().apply {
                                write(headers.toByteArray(Charsets.US_ASCII))
                                write(reply.bytes)
                                flush()
                            }
                        }
                    }
                } catch (_: java.net.SocketException) {
                    // The test closes the listener when its assertions complete.
                }
            }
            try {
                action(UpdateChecker.Release("14.0.3", "", apkUrl = "http://localhost:${server.localPort}/apk", apkSha256 = sha), seen)
            } finally {
                server.close()
                serving.join(1000)
            }
        }
    }
}
