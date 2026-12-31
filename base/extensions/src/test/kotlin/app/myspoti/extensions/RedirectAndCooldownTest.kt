package app.myspoti.extensions

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RedirectAndCooldownTest {

    @Test fun basicHttpFollowsBoundedHttpsRedirectsAndStripsAuthCrossOrigin() {
        val seenAuth = mutableListOf<String?>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            seenAuth += req.header("Authorization")
            when (req.url.toString()) {
                "https://start.example.com/a" -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                    .header("Location", "https://cdn.example.com/b")
                    .body("".toResponseBody()).build()
                else -> Response.Builder()
                    .request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("ok".toResponseBody()).build()
            }
        }.build()

        val resp = BasicHttp.send(
            HttpRequest(
                url = "https://start.example.com/a",
                headers = mapOf("Authorization" to "Bearer secret"),
                maxRedirects = 3,
            ),
            userAgent = "Test",
            client = client,
            allowRedirect = { true },
        )
        assertEquals(200, resp.status)
        assertEquals("https://cdn.example.com/b", resp.finalUrl)
        assertEquals(listOf("Bearer secret", null), seenAuth)
    }

    @Test fun basicHttpRefusesHttpsDowngradeAndDisallowedRedirectHost() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val loc = if (req.url.host == "down.example.com") "http://cdn.example.com/x" else "https://blocked.example.com/x"
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                .header("Location", loc).body("".toResponseBody()).build()
        }.build()

        val downgraded = BasicHttp.send(
            HttpRequest(url = "https://down.example.com/a", maxRedirects = 3),
            userAgent = "Test",
            client = client,
            allowRedirect = { true },
        )
        assertEquals(302, downgraded.status)
        assertNull(downgraded.finalUrl)

        val blocked = BasicHttp.send(
            HttpRequest(url = "https://other.example.com/a", maxRedirects = 3),
            userAgent = "Test",
            client = client,
            allowRedirect = { !it.contains("blocked.example.com") },
        )
        assertEquals(302, blocked.status)
        assertNull(blocked.finalUrl)
    }

    @Test fun sourceCooldownRequiresFiveNetworkStrikesAndStartsAt15Seconds() {
        var now = 1_000_000L
        val cd = SourceCooldown { now }
        repeat(4) { assertNull(cd.note("ext", Outcome.Network("timeout"))) }
        val delay = cd.note("ext", Outcome.Network("timeout"))
        assertEquals(15_000L, delay)
        assertNotNull(cd.reason("ext"))
        now += 16_000L
        assertNull(cd.reason("ext"))
    }
}
