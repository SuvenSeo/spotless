package app.myspoti.host.android

import android.content.Context
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The one HTTP client the app's own requests start from. Each feature takes
 * `SharedHttp.base.newBuilder()` and sets only what it needs (a timeout, an interceptor): the
 * clients it builds share one connection pool and one set of threads, so a host the app already
 * talks to (GitHub, the lyrics and radio services) answers on a warm connection, TLS already done,
 * instead of each feature opening and keeping its own. When the phone changes network the pool is
 * emptied once for all of them ([MyspotiRuntime.resetApiConnections]).
 *
 * Extensions keep their own client (SafeNet), with its own limits, and the media proxy and the
 * control relay keep theirs: long audio streams and the web player's commands don't share a pool
 * with page reads.
 */
object SharedHttp {

    /** Ten seconds to connect, twenty without a byte, a ping on idle HTTP/2 connections, a retry on a dropped one. */
    val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    @Volatile private var cacheDir: File? = null

    /** Where [cached] keeps its answers. Called once as the app starts. */
    fun install(context: Context) {
        cacheDir = File(context.cacheDir, "http")
    }

    /**
     * [base] with a small disk cache, for small reads that a server marks cacheable (release lists,
     * radio directories, lyrics notes): asked again, they come from disk or as a quick "not modified".
     * Never for downloads: a large file would push everything else out.
     */
    val cached: OkHttpClient by lazy {
        val dir = cacheDir ?: return@lazy base
        base.newBuilder().cache(Cache(dir, CACHE_BYTES)).build()
    }

    private const val CACHE_BYTES = 16L * 1024 * 1024
}
