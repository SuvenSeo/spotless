package app.myspoti.extensions

import okhttp3.Protocol
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class FlacHandoffAuditTest {
    private val checkout = generateSequence(File(".").canonicalFile) { it.parentFile }
        .first { File(it, "extensions/lossless-flac/lossless-flac.zip").isFile }
    private val zip = File(checkout, "extensions/lossless-flac/lossless-flac.zip")
    private val media = "https://fixture.monochrome.st/track/123"
    private val bytes = File(checkout, "base/app/src/androidTest/assets/tone16.flac").readBytes()

    private fun lookup(code: Int, parallel: Boolean): Pair<String, List<String>> {
        val calls = java.util.Collections.synchronizedList(mutableListOf<String>())
        val memory = MemoryStorage()
        val config = mapOf("audio_priority" to "tidal", "netease_enabled" to "false",
            "pool_enabled" to "false", "monochrome_url" to "https://fixture.monochrome.st", "preferred_quality" to "HIGH")
        val host = object : Host {
            override fun storage(extensionId: String) = memory
            override fun setting(extensionId: String, key: String): String? = config[key]?.let { if (it == "true" || it == "false") it else "\"$it\"" }
            override fun log(extensionId: String, message: String) {}
            override fun http(extensionId: String, request: HttpRequest): HttpResponse {
                calls.add(request.url.substringBefore('?'))
                check(request.url.startsWith("https://fixture.monochrome.st/"))
                return if (request.url.contains("/search/tracks")) {
                    HttpResponse(200, emptyMap(), """{"tracks":[{"trackId":"123","title":"Fixture Tone","artistNames":["Test Artist"],"duration":200000,"isrc":"USXX10000001"}]}""")
                } else if (code == 206) {
                    check(request.responsePrefixBytes == 42) { "JS bridge did not preserve the bounded prefix" }
                    val padded = ByteArray(BasicHttp.MAX_BODY + 1).also { bytes.copyInto(it) }
                    val fakeClient = OkHttpClient.Builder().addInterceptor { c ->
                        Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200)
                            .message("Range deliberately ignored").header("Content-Type", "application/octet-stream")
                            .header("Content-Length", padded.size.toString()).body(padded.toResponseBody()).build()
                    }.build()
                    BasicHttp.send(request, "Spotless test", fakeClient).also {
                        check(it.body.startsWith("fLaC") && it.body.toByteArray().size <= 126)
                    }
                } else HttpResponse(code, emptyMap(), "")
            }
        }
        ZipFile(zip).use { pkg ->
            fun read(name: String) = pkg.getInputStream(pkg.getEntry(name)).bufferedReader().use { it.readText() }
            // Use the shipped script and manifest, with every request intercepted.
            val original = Manifest.parse(read("manifest.json"))
            val m = original
            ExtensionRuntime(m, read("main.js"), host, m.asks().map { it.key }.toSet()).use { rt ->
                rt.start()
                val input = """{"id":"fixture","title":"Fixture Tone","artist":"Test Artist","durationMs":200000,"isrc":"USXX10000001","requireFlac":true,"patientFlac":true,"parallelFlac":$parallel}"""
                val raw = rt.call(Hook.AUDIO_SOURCE, input, 28000)!!
                return raw to calls.toList()
            }
        }
    }

    @Test fun realExtensionProducesAStreamTheHostCanParseAndRead() {
        for (parallel in listOf(false, true)) {
            val (raw, calls) = lookup(206, parallel)
            assertNull(raw, Outcome.parse(Hook.AUDIO_SOURCE, raw))
            val stream = AudioStream.parse(raw)!!
            assertEquals("flac", stream.codec)
            assertEquals(media, stream.url)
            assertTrue(calls.toString(), media in calls)
            val http = ExtensionMediaHttp(ExtensionMediaHttp.Transport { req, _ ->
                assertEquals(media, req.url.toString())
                val partial = req.header("Range") == "bytes=4-"
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                    .code(if (partial) 206 else 200).message("fixture")
                    .body((if (partial) bytes.drop(4).toByteArray() else bytes).toResponseBody()).build()
            })
            http.open(stream.url, headers = stream.headers).use {
                val result = it.response.body.bytes()
                assertArrayEquals(bytes, result)
            }
            http.open(stream.url, headers = stream.headers, fixed = mapOf("Range" to "bytes=4-")).use {
                assertArrayEquals(bytes.drop(4).toByteArray(), it.response.body.bytes())
            }
        }
    }

    @Test fun matchingCatalogButForbiddenAudioNeverReachesPlayer() {
        for (parallel in listOf(false, true)) {
            val (raw, calls) = lookup(403, parallel)
            assertTrue(calls.toString(), media in calls)
            assertTrue(raw, Outcome.parse(Hook.AUDIO_SOURCE, raw) is Outcome.Unverified)
            assertNull(AudioStream.parse(raw))
        }
    }
}
