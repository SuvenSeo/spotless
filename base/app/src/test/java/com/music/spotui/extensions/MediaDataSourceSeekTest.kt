/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.extensions

import android.app.Application
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import app.myspoti.extensions.ExtensionMediaHttp
import java.io.IOException
import java.io.InterruptedIOException
import okhttp3.MediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MediaDataSourceSeekTest {
    /** In-memory, deterministic body; the request adapter never opens a network socket. */
    private class Fixture(val size: Long, val code: Int = 200, val headers: Map<String, String> = emptyMap(),
                          val onRead: () -> Unit = {}) {
        var consumed = 0L
        var closed = false
        var range: String? = null
        val remote = ExtensionMediaHttp(transport = ExtensionMediaHttp.Transport { request, _ ->
            range = request.header("Range")
            val bodySource = object : Source {
                override fun timeout() = Timeout.NONE
                override fun close() { closed = true }
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (consumed == size) return -1
                    val n = minOf(size - consumed, byteCount).toInt()
                    sink.write(ByteArray(n) { ((consumed + it) % 251).toByte() })
                    consumed += n
                    onRead()
                    return n.toLong()
                }
            }.buffer()
            val body = object : ResponseBody() {
                override fun contentType(): MediaType? = null
                override fun contentLength() = headers["Content-Length"]?.toLong() ?: -1L
                override fun source() = bodySource
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
                .message("fixture").apply { headers.forEach { (k, v) -> header(k, v) } }.body(body).build()
        })
        val source = MediaDataSource(remote)
        fun open(pos: Long, length: Long = C.LENGTH_UNSET.toLong()): Long =
            source.open(DataSpec.Builder().setUri(Uri.parse("https://audio.example/fixture"))
                .setPosition(pos).setLength(length).build())
    }

    @Test fun unsatisfiableIgnoredRangeAndExactEofDoNotDrainTheBody() {
        val len = 4 * 1024 * 1024L
        val f = Fixture(len, headers = mapOf("Content-Length" to len.toString()))
        try {
            val ex = assertThrows(IOException::class.java) { f.open(len + 1) }
            assertTrue(DataSourceException.isCausedByPositionOutOfRange(ex))
            assertEquals("bytes=${len + 1}-", f.range)
            assertEquals(0, f.consumed)
            assertTrue(f.closed)
        } finally { f.source.close() }

        val end = Fixture(len, headers = mapOf("Content-Length" to len.toString()))
        try {
            assertEquals(0, end.open(len))
            assertEquals(C.RESULT_END_OF_INPUT, end.source.read(ByteArray(1), 0, 1))
            assertEquals(0, end.consumed)
        } finally { end.source.close() }
        assertTrue(end.closed)
    }

    @Test fun interruptedIgnoredRangeStopsAtTheFirstBufferedChunk() {
        val len = 4 * 1024 * 1024L
        val f = Fixture(len, headers = mapOf("Content-Length" to len.toString())) { Thread.currentThread().interrupt() }
        try {
            val ex = assertThrows(IOException::class.java) { f.open(len - 1) }
            assertTrue(generateSequence<Throwable>(ex) { it.cause }.any { it is InterruptedIOException })
            assertTrue(Thread.currentThread().isInterrupted)
            assertTrue(f.consumed in 1L..8192L)
            assertTrue(f.closed)
        } finally {
            Thread.interrupted()
            f.source.close()
        }
    }

    @Test fun legitimateRangesAndUnknownLengthBodiesStillReadTheRequestedBytes() {
        val partial = Fixture(10, code = 206, headers = mapOf("Content-Length" to "10", "Content-Range" to "bytes 400-409/500"))
        try {
            assertEquals(10, partial.open(400, 10))
            assertEquals(0, partial.consumed)
            val out = ByteArray(10)
            assertEquals(10, partial.source.read(out, 0, 10))
            assertArrayEquals(ByteArray(10) { it.toByte() }, out)
        } finally { partial.source.close() }

        for (headers in listOf(mapOf("Content-Length" to "12000"), emptyMap())) {
            val all = Fixture(12000, headers = headers)
            try {
                assertEquals(3, all.open(9200, 3))
                val out = ByteArray(3)
                assertEquals(3, all.source.read(out, 0, 3))
                assertArrayEquals(ByteArray(3) { ((9200 + it) % 251).toByte() }, out)
                assertEquals(C.RESULT_END_OF_INPUT, all.source.read(out, 0, 3))
            } finally { all.source.close() }
        }
    }
}
