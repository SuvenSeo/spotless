/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response

/** The continuation owns the call through body consumption, not only through the headers. */
internal suspend fun Call.readLyricsResponse(): Pair<Int, String?> = suspendCancellableCoroutine { waiter ->
    waiter.invokeOnCancellation { cancel() }
    if (!waiter.isActive) return@suspendCancellableCoroutine
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (waiter.isActive) waiter.resumeWith(Result.failure(e))
        }

        override fun onResponse(call: Call, response: Response) {
            val result = runCatching {
                response.use {
                    val body = if (it.code == 200 && waiter.isActive) {
                        // Bound even a compressed or lengthless response, not just Content-Length.
                        val source = it.body.source()
                        if (source.request(8L * 1024 * 1024 + 1)) throw IOException("Lyrics response too large")
                        it.body.string()
                    } else null
                    it.code to body
                }
            }
            if (waiter.isActive) waiter.resumeWith(result)
        }
    })
}
