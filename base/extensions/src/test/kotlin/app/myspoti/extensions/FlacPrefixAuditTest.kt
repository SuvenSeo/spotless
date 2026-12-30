package app.myspoti.extensions

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class FlacPrefixAuditTest {
    private val payload = ByteArray(BasicHttp.MAX_BODY + 1) { 65 }.also { "fLaC".toByteArray().copyInto(it) }
    private fun fake(code: Int) = OkHttpClient.Builder().addInterceptor { c ->
        Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1)
            .code(code).message("fixture").body(payload.toResponseBody()).build()
    }.build()
    private val request = HttpRequest("https://fixture.example.org/owned.flac",
        headers = mapOf("Range" to "bytes=0-41"), responsePrefixBytes = 42)

    @Test fun initialAudioProbeDoesNotFailWhenServerIgnoresRange() {
        for (code in listOf(200, 206)) {
            val result = BasicHttp.send(request, "test", fake(code))
            assertEquals(code, result.status)
            assertEquals(42, result.body.length)
            assertTrue(result.body.startsWith("fLaC"))
        }
    }

    @Test fun ordinaryRequestsAndErrorResponsesKeepTheirOriginalLimit() {
        for ((input, code) in listOf(request to 403, request.copy(responsePrefixBytes = null) to 200,
            request.copy(headers = emptyMap()) to 200, request.copy(responsePrefixBytes = 5000000) to 200)) {
            try { BasicHttp.send(input, "test", fake(code)); fail("expected original size cap") }
            catch (e: IllegalStateException) { assertTrue(e.message.orEmpty().contains("response larger")) }
        }
    }
}
