package app.myspoti.extensions

import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * What the app gives the sandbox. Every call arrives here already checked against the rights the
 * user granted (see [ExtensionRuntime]): an implementation only does the work.
 */
interface Host {
    /** A request to one of the extension's hosts, without cookies or any account. */
    fun http(extensionId: String, request: HttpRequest): HttpResponse = BasicHttp.send(request, userAgent(extensionId))

    fun log(extensionId: String, message: String)

    /** Waits on the extension's own thread; the runtime bounds the duration and its deadline. */
    fun sleep(millis: Long) = Thread.sleep(millis)

    /** The extension's own small store (key → JSON text). */
    fun storage(extensionId: String): Storage

    /** The user's value for one of the extension's settings, as JSON text, or null when unset. */
    fun setting(extensionId: String, key: String): String?

    /** The phone is on mobile data (a metered network), as the app's own streaming quality reads it: a per-network setting then gives its mobile value. */
    fun metered(): Boolean = false

    /** The song playing now, as the hooks receive a track (JSON), or null. */
    fun nowPlaying(): String? = null

    /**
     * `myspoti.locale`: the language the app shows, as a BCP 47 tag ("fr", "pt-BR"), read again at
     * each use. The phone's when the app follows it; never empty. This one is the JVM's.
     */
    fun locale(): String = java.util.Locale.getDefault().toLanguageTag()

    /**
     * play, pause, next, previous, seek (argument: milliseconds), asked by [extensionId]. False when
     * it could not be done, or the app's [PlaybackArbiter] dropped it.
     */
    fun control(extensionId: String, action: String, argument: Long?): Boolean = false

    fun notify(extensionId: String, text: String) = log(extensionId, "notify: $text")

    /** The extension's blocks on [surface] (home, search, menu, player, trackinfo) changed: ask it again when shown. */
    fun refresh(extensionId: String, surface: String) {}

    /** A message from the extension to its own web page, if it is open (JSON text). */
    fun postToPage(extensionId: String, json: String) {}

    /**
     * Runs one `myspoti.spotify` call as the signed-in account and answers its result as JSON.
     * The method is known and the right granted already; [SpotifyDispatcher] does the work over a
     * [app.myspoti.api.MyspotiApi]. Suspends: the script's thread waits, within its time limit.
     */
    suspend fun spotify(extensionId: String, call: SpotifyCall): String = throw UnsupportedOperationException("this app has no Spotify account for extensions")

    /** Whether the raw GraphQL operation [name] changes something. Unknown to the host: it does. */
    fun spotifyMutation(name: String): Boolean = true

    /**
     * Asks the user to allow a destructive change an extension is about to make ([text] says what,
     * in plain words). False refuses it, which is also what a host without a screen answers.
     */
    suspend fun confirm(extensionId: String, text: String): Boolean = false

    /** The writes the user allowed [extensionId] for good on `raw.request` ([RawGrant]). */
    fun rawGrants(extensionId: String): List<RawGrant> = emptyList()

    /**
     * Like [confirm], for a `raw.request` write, with a third answer: always allow [offer] to this
     * extension. On [Consent.ALWAYS] the host keeps [offer] and lists it in the extension's rights,
     * where the user revokes it. A host that cannot keep grants asks a plain [confirm].
     */
    suspend fun confirmWrite(extensionId: String, text: String, offer: RawGrant): Consent =
        if (confirm(extensionId, text)) Consent.ONCE else Consent.REFUSE

    /**
     * Opens a sign-in page for [extensionId] ([Action.WEBVIEW_AUTH], [AuthRequest] checked) and
     * returns at once with its id; the outcome comes later as the `auth` event ([AuthResult]).
     * The page runs in a web view of its own: its cookies are never the app's, never Spotify's,
     * never given to the extension. Throws when it cannot be opened now.
     */
    fun openAuth(extensionId: String, request: AuthRequest): String = throw UnsupportedOperationException("this app has no sign-in pages for extensions")

    /**
     * Asks for the `online` event once the device has a network ([Action.NETWORK]): at once when
     * it has one, else when it comes back, also after the app was restarted. Asking again before
     * it fires changes nothing.
     */
    fun whenOnline(extensionId: String) {}

    /** The keys behind `myspoti.attest` ([Action.ATTEST]); null: this host cannot make any, and the script gets an error. */
    fun attestation(): Attestation? = null

    fun userAgent(extensionId: String) = "Myspoti-Extension/$API_VERSION ($extensionId)"
}

interface Storage {
    fun get(key: String): String?
    fun set(key: String, json: String)
    fun remove(key: String)
    /** Characters stored, to keep the store small. */
    fun size(): Int
}

/** A store in memory, for tests and the desktop runner. */
class MemoryStorage : Storage {
    private val values = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun get(key: String) = values[key]
    override fun set(key: String, json: String) { values[key] = json }
    override fun remove(key: String) { values.remove(key) }
    override fun size() = values.entries.sumOf { it.key.length + it.value.length }
    fun snapshot(): Map<String, String> = values.toMap()
}

/**
 * `myspoti.auth.open({ url, callback, hidden? })`: where the sign-in starts, and the address it ends
 * on. [hidden]: the page first runs out of sight (a check that passes by itself needs no screen) and
 * is shown only if it has not reached the callback after [Companion.HIDDEN_MS].
 */
@Serializable
data class AuthRequest(val url: String, val callback: String, val hidden: Boolean = false) {
    /** This request, or why it is refused. */
    fun checked(): AuthRequest {
        val start = runCatching { URI(url) }.getOrNull() ?: throw IllegalArgumentException("auth.open: not a URL: $url")
        require(start.scheme == "https" && !start.host.isNullOrEmpty()) { "auth.open: the url must be https" }
        require(!RawRequest.isSpotifyHost(start.host.lowercase())) { "auth.open: not on a Spotify address" }
        val end = runCatching { URI(callback) }.getOrNull() ?: throw IllegalArgumentException("auth.open: not a URL: $callback")
        val scheme = end.scheme?.lowercase() ?: throw IllegalArgumentException("auth.open: the callback needs a scheme")
        require(scheme !in UNSAFE_SCHEMES) { "auth.open: a $scheme: callback is not allowed" }
        if (scheme == "https") require(!end.host.isNullOrEmpty() && !RawRequest.isSpotifyHost(end.host.lowercase())) { "auth.open: the callback must name a host that is not Spotify's" }
        else require(scheme.matches(Regex("[a-z][a-z0-9+.-]{1,40}"))) { "auth.open: the callback is https or a custom scheme (myextension://done)" }
        require(url.length <= 8_192 && callback.length <= 1_024) { "auth.open: address too long" }
        return this
    }

    /** Whether the page reached the callback: [address] starts with it (its query and fragment are the answer). */
    fun reached(address: String): Boolean = address.startsWith(callback, ignoreCase = false) &&
        address.length.let { it == callback.length || address[callback.length] in "?#/&" || callback.last() in "?#/&=" }

    companion object {
        /** How long a hidden sign-in runs out of sight before it is shown. */
        const val HIDDEN_MS = 8_000L
        /** A sign-in that has not reached its callback by then ends with the error "timeout". */
        const val TIMEOUT_MS = 180_000L
        private val UNSAFE_SCHEMES = setOf("http", "javascript", "data", "file", "content", "intent", "about", "blob", "filesystem", "ws", "wss")
    }
}

/** The `auth` event: `{ id, url }` when the callback was reached (with its query), `{ id, error }` otherwise. */
@Serializable
data class AuthResult(val id: String, val url: String? = null, val error: String? = null)

@Serializable
data class HttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    /** Milliseconds; capped by the sandbox. */
    val timeout: Int = 15_000,
    /** Only for a matching initial GET range. Read at most this prefix if the server sends more. */
    val responsePrefixBytes: Int? = null,
    /** Opt-in bounded redirect count (0..3). Defaults to 0 so existing scripts keep raw 3xx handling. */
    val maxRedirects: Int = 0,
)

@Serializable
data class HttpResponse(
    val status: Int,
    val headers: Map<String, String>,
    val body: String,
    val bodyBase64: String? = null,
    val finalUrl: String? = null,
)

/**
 * Plain HTTP for extensions (OkHttp): no cookies, no cache, bounded opt-in redirects (each hop
 * checked with [SafeNet.checkUrlHost], HTTPS-downgrade blocked, cross-origin auth stripped, and
 * caller's [redirectGuard] consulted), a size cap, and never a connection to a local address.
 */
object BasicHttp {
    const val MAX_BODY = 5 * 1024 * 1024
    private val METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD")
    /** Set by the transport itself: an extension cannot pretend to be another client this way. */
    private val FORBIDDEN_HEADERS = setOf("host", "content-length", "connection", "cookie", "transfer-encoding", "proxy-authorization", "upgrade")
    private val CROSS_ORIGIN_DROP = setOf("authorization", "proxy-authorization", "cookie")
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private val activeCalls = java.util.concurrent.ConcurrentHashMap<Long, okhttp3.Call>()
    private val redirectGuard = ThreadLocal<((String) -> Boolean)?>()

    fun <T> withRedirectGuard(guard: (String) -> Boolean, block: () -> T): T {
        val prev = redirectGuard.get()
        redirectGuard.set(guard)
        return try { block() } finally { redirectGuard.set(prev) }
    }

    fun cancelForThread(thread: Thread?) {
        val t = thread ?: return
        activeCalls[t.id]?.cancel()
    }

    fun send(
        request: HttpRequest,
        userAgent: String,
        client: okhttp3.OkHttpClient = SafeNet.client,
        allowRedirect: ((String) -> Boolean)? = redirectGuard.get(),
    ): HttpResponse {
        var method = request.method.uppercase()
        require(method in METHODS) { "method $method is not allowed" }
        var currentUrl = request.url.toHttpUrlOrNull() ?: throw IllegalArgumentException("not a URL: ${request.url}")
        SafeNet.checkUrlHost(currentUrl.host)
        val timeout = request.timeout.coerceIn(1_000, 20_000).toLong()
        val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout * 2)
        val maxHops = request.maxRedirects.coerceIn(0, 3)

        var headerMap = linkedMapOf<String, String>()
        var contentType: String? = null
        request.headers.forEach { (k, v) ->
            if (k.lowercase() in FORBIDDEN_HEADERS) return@forEach
            if (k.equals("Content-Type", true)) contentType = v
            headerMap[k] = v
        }
        var currentBodyBytes: ByteArray? = when {
            method == "GET" || method == "HEAD" -> null
            request.body != null -> request.body.toByteArray()
            method == "DELETE" -> null
            else -> ByteArray(0)
        }
        val origPrefix = request.responsePrefixBytes?.takeIf {
            it in 1..4096 && method == "GET" && headerMap.entries.any { e -> e.key.equals("Range", true) && e.value == "bytes=0-${it - 1}" }
        }
        val tid = Thread.currentThread().id
        val httpClient = client.newBuilder()
            .connectTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .callTimeout(timeout * 2, TimeUnit.MILLISECONDS)
            .build()

        var hops = 0
        while (true) {
            val headers = okhttp3.Headers.Builder().add("User-Agent", userAgent)
            headerMap.forEach { (k, v) -> headers.set(k, v) }
            val body = currentBodyBytes?.toRequestBody((contentType ?: "application/x-www-form-urlencoded").toMediaTypeOrNull())
            val req = okhttp3.Request.Builder().url(currentUrl).headers(headers.build()).method(method, body).build()
            val call = httpClient.newCall(req)
            activeCalls[tid] = call
            try {
                if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("cancelled")
                call.execute().use { r ->
                    if (r.code in REDIRECT_CODES && hops < maxHops && System.nanoTime() < deadlineNs) {
                        val location = r.header("Location")?.trim()?.takeIf { it.isNotEmpty() }
                        val nextUrl = location?.let { currentUrl.resolve(it) }
                        if (nextUrl != null) {
                            val downgrade = currentUrl.scheme.equals("https", true) && !nextUrl.scheme.equals("https", true)
                            val schemeOk = nextUrl.scheme.equals("https", true) || nextUrl.scheme.equals("http", true)
                            val safe = schemeOk && !downgrade &&
                                runCatching { SafeNet.checkUrlHost(nextUrl.host); true }.getOrDefault(false) &&
                                (allowRedirect?.invoke(nextUrl.toString()) != false)
                            if (safe) {
                                val crossOrigin = !currentUrl.host.equals(nextUrl.host, true) ||
                                    currentUrl.port != nextUrl.port || !currentUrl.scheme.equals(nextUrl.scheme, true)
                                if (crossOrigin) {
                                    headerMap = headerMap.filterKeys { it.lowercase() !in CROSS_ORIGIN_DROP }.toMutableMap() as LinkedHashMap<String, String>
                                }
                                if (r.code == 303 && method != "GET" && method != "HEAD") {
                                    method = "GET"
                                    currentBodyBytes = null
                                }
                                currentUrl = nextUrl
                                hops++
                                return@use
                            }
                        }
                    }
                    val out = ByteArrayOutputStream()
                    val limit = origPrefix.takeIf { method == "GET" && (r.code == 200 || r.code == 206) }
                    r.body.source().let { src ->
                        val buf = ByteArray(16 * 1024)
                        while (limit == null || out.size() < limit) {
                            val wanted = if (limit == null) buf.size else minOf(buf.size, limit - out.size())
                            val n = src.read(buf, 0, wanted)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > MAX_BODY) throw IllegalStateException("response larger than ${MAX_BODY / 1024 / 1024} MB")
                        }
                    }
                    val rawBytes = out.toByteArray()
                    val responseHeaders = r.headers.names().associate { it.lowercase() to r.headers.values(it).joinToString(", ") }
                    val b64 = if (limit != null) java.util.Base64.getEncoder().encodeToString(rawBytes) else null
                    val final = currentUrl.toString().takeIf { hops > 0 }
                    return HttpResponse(r.code, responseHeaders, String(rawBytes, Charsets.UTF_8), bodyBase64 = b64, finalUrl = final)
                }
            } finally {
                activeCalls.remove(tid, call)
            }
        }
    }
}
