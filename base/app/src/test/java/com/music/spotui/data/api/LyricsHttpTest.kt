/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LyricsHttpTest {
    private val request = Request.Builder().url("https://lyrics.invalid/fixture").build()
    // Never sends the underlying Call. Exercise the real continuation and cancellation boundary.
    private inner class Held : Call by OkHttpClient().newCall(request) {
        lateinit var callback: Callback
        var stops = 0
        override fun enqueue(responseCallback: Callback) { callback = responseCallback }
        override fun cancel() { stops++ }
    }

    @Test fun cancellingTheLastReaderClosesTheRequestAndIgnoresALateFailure() = runTest {
        val call = Held()
        val read = async { call.readLyricsResponse() }
        runCurrent()
        read.cancelAndJoin()
        assertEquals(1, call.stops)
        call.callback.onFailure(call, IOException("late callback"))
        assertTrue(read.isCancelled)
    }

    @Test fun completedBodyReturnedWithStatusAndNoCancellation() = runTest {
        val call = Held()
        val read = async { call.readLyricsResponse() }
        runCurrent()
        val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(200).message("OK").body("lyric body".toResponseBody()).build()
        call.callback.onResponse(call, response)
        assertEquals(200 to "lyric body", read.await())
        assertEquals(0, call.stops)
    }
}
