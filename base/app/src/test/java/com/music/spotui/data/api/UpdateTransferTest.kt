/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.Random

class UpdateTransferTest {
    @get:Rule val temp = TemporaryFolder()
    private val directory by lazy { temp.newFolder("updates") }
    private val target = ByteArray(256 * 1024).apply {
        val random = ByteArray(152 * 1024).also { Random(56).nextBytes(it) }
        random.copyInto(this)
    }
    private val apkUrl = "https://github.com/SuvenSeo/spotless/releases/download/v15.0.14/Spotless-15.0.14-ARMv8.apk"
    private val original = UpdateChecker.Release("15.0.14", "", apkUrl = apkUrl, apkBytes = target.size.toLong(), apkSha256 = sha(target))
    private val packed by lazy { pack(target) }
    private val baseBytes = target.copyOf().apply { this[0] = (this[0] + 1).toByte() }
    private val base by lazy { temp.newFile("base.apk").apply { writeBytes(baseBytes) } }
    private val delta by lazy { pack(records {
        writeByte(2); writeInt(1); writeByte(target[0].toInt())
        writeByte(1); writeInt(1); writeInt(target.size - 1)
        writeByte(0)
    }) }
    private val requests = mutableListOf<Request>()

    @Test fun previewAndTransferUseTheSameExactBasePlan() {
        val route = transport { request -> reply(request, delta) }
        val available = original.copy(transports = listOf(full(), patch()))
        val plan = route.plan(directory, available, base)
        assertEquals(UpdateTransfer.Route.PATCH, plan.route)
        assertEquals(delta.size.toLong(), plan.bytes)
        assertEquals(target.size.toLong() + delta.size, plan.neededSpace)
        assertEquals(UpdateTransfer.Route.COMPRESSED, route.plan(directory, available, null).route)
        assertEquals(UpdateTransfer.Route.FULL, route.plan(directory, available, base, forceFull = true).route)
        assertTrue(requests.isEmpty())
        assertArrayEquals(target, run(route, available, base).readBytes())
        assertEquals(listOf(patch().url), requests.map { it.url.toString() })
    }

    @Test fun refusalStopsBeforeAFullTransferAndApprovalUsesTheRawApkExactlyOnce() {
        val bad = full(packed + 42)
        val release = original.copy(transports = listOf(bad))
        val route = transport { request ->
            if (request.url.toString() == bad.url) reply(request, packed + 42) else reply(request, target)
        }
        val denied = runCatching {
            route.prepare(directory, release, null, {}, { _, _ -> }, {}, {},
                beforeFallback = { reason -> throw UpdateTransfer.FullDownloadApproval(reason) })
        }.exceptionOrNull()
        assertTrue(denied is UpdateTransfer.FullDownloadApproval)
        assertEquals(listOf(bad.url), requests.map { it.url.toString() })
        val file = route.prepare(directory, release, null, {}, { _, _ -> }, {}, {}, forceFull = true)
        assertArrayEquals(target, file.readBytes())
        assertEquals(listOf(bad.url, original.apkUrl), requests.map { it.url.toString() })
        assertNoAuxFiles()
    }

    @Test fun prefersExactBasePatchAndUsesVerifiedApkOnReopenWithoutNetwork() {
        val release = original.copy(transports = listOf(full(), patch()))
        val route = transport { request ->
            assertEquals(patch().url, request.url.toString())
            reply(request, delta)
        }
        assertArrayEquals(target, run(route, release, base).readBytes())
        assertArrayEquals(target, run(route, release, base).readBytes())
        assertEquals(1, requests.size)
        assertArrayEquals(baseBytes, base.readBytes())
        assertNoAuxFiles()
    }

    @Test fun changedOrMissingBaseSelectsFullCompressedFileWithoutTryingThePatch() {
        val route = transport { request ->
            assertEquals(full().url, request.url.toString())
            reply(request, packed)
        }
        val wrongBase = temp.newFile("re-signed.apk").apply { writeBytes(target) }
        assertArrayEquals(target, run(route, original.copy(transports = listOf(patch(), full())), wrongBase).readBytes())
        assertEquals(1, requests.size)
        assertNoAuxFiles()
    }

    @Test fun corruptAlternateAndHttpErrorFallBackToOneRawApkTransfer() {
        val corrupt = packed.copyOf().apply { this[lastIndex / 2] = (this[lastIndex / 2].toInt() xor 1).toByte() }
        val route = transport { request ->
            if (request.url.toString() != apkUrl) reply(request, corrupt) else reply(request, target)
        }
        assertArrayEquals(target, run(route, original.copy(transports = listOf(full())), null).readBytes())
        assertEquals(listOf(full().url, apkUrl), urls())
        assertNoAuxFiles()
        directory.listFiles().orEmpty().forEach { it.delete() }
        requests.clear()
        val unavailable = transport { request ->
            if (request.url.toString() != apkUrl) reply(request, byteArrayOf(), code = 404) else reply(request, target)
        }
        assertArrayEquals(target, run(unavailable, original.copy(transports = listOf(full())), null).readBytes())
        assertEquals(listOf(full().url, apkUrl), urls())
        assertNoAuxFiles()
    }

    @Test fun matchingWireDigestDoesNotAllowWrongRebuiltTarget() {
        val wrong = pack(target.copyOf().apply { this[0] = 1 })
        val alternate = full(wrong)
        val route = transport { request ->
            if (request.url.toString() == apkUrl) reply(request, target) else reply(request, wrong)
        }
        assertArrayEquals(target, run(route, original.copy(transports = listOf(alternate)), null).readBytes())
        assertEquals(listOf(alternate.url, apkUrl), urls())
        assertNoAuxFiles()
    }

    @Test fun pausedWireTransferKeepsPartialAndResumesWithItsOwnRangeAndEtag() {
        val route = transport { request ->
            val range = request.header("Range")
            if (range == null) reply(request, packed, etag = "\"same\"")
            else {
                assertEquals("\"same\"", request.header("If-Range"))
                val offset = range.removePrefix("bytes=").removeSuffix("-").toInt()
                reply(request, packed.copyOfRange(offset, packed.size), 206,
                    "bytes $offset-${packed.lastIndex}/${packed.size}", "\"same\"")
            }
        }
        val release = original.copy(transports = listOf(full()))
        var stop = false
        val paused = runCatching {
            run(route, release, null, check = { if (stop) throw InterruptedIOException("Paused") },
                onDownload = { sent, total ->
                    assertEquals(packed.size.toLong(), total)
                    if (sent > 0) stop = true
                })
        }
        assertTrue(paused.exceptionOrNull() is InterruptedIOException)
        assertEquals(1, requests.size)
        assertTrue(directory.listFiles().orEmpty().any { it.name.endsWith(".part.wire") && it.length() in 1 until packed.size })
        assertArrayEquals(target, run(route, release, null).readBytes())
        assertEquals(2, requests.size)
        assertTrue(requests.last().header("Range")?.startsWith("bytes=") == true)
        assertNoAuxFiles()
    }

    @Test fun rejectsTooBigWrongLengthTrailingOrOversizedDictionaryBeforeRawFallback() {
        val bad = listOf(pack(target + 42), packed + 42, pack(target, oversizedDictionary = true), packed.copyOf(packed.size - 1))
        bad.forEach { frame ->
            val alt = full(frame)
            val route = transport { request ->
                if (request.url.toString() == apkUrl) reply(request, target) else reply(request, frame)
            }
            assertArrayEquals(target, run(route, original.copy(transports = listOf(alt)), null).readBytes())
            assertEquals(listOf(alt.url, apkUrl), urls())
            assertNoAuxFiles()
            directory.listFiles().orEmpty().forEach { it.delete() }
            requests.clear()
        }
    }

    @Test fun rejectsOutOfBoundsAndUnknownDeltaRecordsAndTooManyOperations() {
        val malformed = listOf(records { writeByte(1); writeInt(-1); writeInt(target.size); writeByte(0) },
            records { writeByte(1); writeInt(baseBytes.size - 1); writeInt(2); writeByte(0) },
            records { writeByte(2); writeInt(Int.MAX_VALUE); writeByte(0) },
            records { writeByte(42) },
            records { repeat(UpdateReconstruction.MAX_OPERATIONS) { writeByte(1); writeInt(1); writeInt(1) }; writeByte(0) })
        malformed.forEach { records ->
            val compressed = pack(records)
            val alt = patch(compressed)
            val route = transport { request ->
                if (request.url.toString() == apkUrl) reply(request, target) else reply(request, compressed)
            }
            assertArrayEquals(target, run(route, original.copy(transports = listOf(alt)), base).readBytes())
            assertEquals(listOf(alt.url, apkUrl), urls())
            assertNoAuxFiles()
            directory.listFiles().orEmpty().forEach { it.delete() }
            requests.clear()
        }
    }

    @Test fun exhaustedFallbackNeverStagesAnUnverifiedApk() {
        val route = transport { request -> reply(request, if (request.url.toString() == apkUrl) baseBytes else byteArrayOf()) }
        val failed = runCatching { run(route, original.copy(transports = listOf(full())), null) }
        assertTrue(failed.exceptionOrNull() is IOException)
        assertEquals(listOf(full().url, apkUrl), urls())
        assertNoAuxFiles()
        assertFalse(directory.listFiles().orEmpty().any { it.name.endsWith(".apk") })
    }

    private fun full(wire: ByteArray = packed) = UpdatePayload("$apkUrl.xz", sha(wire), wire.size.toLong(), null)
    private fun patch(wire: ByteArray = delta) =
        UpdatePayload("$apkUrl.from-${sha(baseBytes)}.spdelta.xz", sha(wire), wire.size.toLong(), sha(baseBytes))

    private fun transport(reply: (Request) -> Response) = UpdateTransfer(UpdateDownload(
        OkHttpClient.Builder().addInterceptor { chain -> reply(chain.request().also { requests.add(it) }) }.build(),
    ))

    private fun run(t: UpdateTransfer, release: UpdateChecker.Release, base: File?, check: () -> Unit = {},
                    onDownload: (Long, Long) -> Unit = { _, _ -> }): File =
        t.prepare(directory, release, base, {}, onDownload, {}, {}, check)

    private fun assertNoAuxFiles() {
        assertFalse(directory.listFiles().orEmpty().any { it.name.endsWith(".wire") || it.name.endsWith(".wire.etag") || it.name.endsWith(".apk-stage") })
    }

    private fun urls() = requests.map { it.url.toString() }

    private fun reply(request: Request, data: ByteArray, code: Int = 200, range: String? = null, etag: String? = null) =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test").body(data.toResponseBody())
            .apply { range?.let { header("Content-Range", it) }; etag?.let { header("ETag", it) } }.build()

    private fun sha(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    private fun pack(raw: ByteArray, oversizedDictionary: Boolean = false) = ByteArrayOutputStream().also { bytes ->
        val options = if (oversizedDictionary) LZMA2Options(0).apply { dictSize = 16 * 1024 * 1024 } else LZMA2Options(6)
        XZOutputStream(bytes, options).use { it.write(raw) }
    }.toByteArray()
    private fun records(body: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use { it.write("SPTDIF1\n".toByteArray()); it.body() }
    }.toByteArray()
}
