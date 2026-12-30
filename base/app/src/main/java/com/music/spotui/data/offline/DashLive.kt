package com.music.spotui.data.offline

import java.io.IOException
import com.music.spotui.extensions.MediaHttp
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask

/**
 * An MPEG-DASH manifest of FLAC in fragmented MP4 (an `audio-source` answer),
 * played live as one file: the init segment, a `sidx` index written here from the manifest's
 * segment durations and sizes (so the player can seek), then the media segments in order. Only a
 * segment being read is fetched; nothing is kept on disk.
 */
internal class DashLive(
    private val head: ByteArray,
    private val segmentUrls: List<String>,
    private val segmentSizes: LongArray,
    /** Each segment fetched: its index, its length and how long it took (the debug log). */
    private val fetched: (index: Int, bytes: Int, ms: Long) -> Unit = { _, _, _ -> },
    private val fetch: (url: String) -> ByteArray,
) {
    /** The whole virtual file's length. */
    val length: Long = head.size + segmentSizes.sum()

    private val starts = LongArray(segmentSizes.size).also { s ->
        var at = head.size.toLong()
        for (i in segmentSizes.indices) { s[i] = at; at += segmentSizes[i] }
    }
    /** Guards [cached] and [loading]; never held during a fetch. */
    private val lock = Any()
    /**
     * The last segments read, for readers at different places: with only one kept, the player and the
     * song's analysis took it from each other and fetched the same segments again and again (seen: 381
     * fetches, 253 of them repeats, 155 MB in the first minute, while the page was trying to load).
     */
    private val cached = object : LinkedHashMap<Int, ByteArray>(KEPT_SEGMENTS + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?) = size > KEPT_SEGMENTS
    }
    /** The segments being fetched: a read of one waits for that fetch instead of starting another. */
    private val loading = HashMap<Int, FutureTask<ByteArray>>()

    /** Fetches the first segment ahead, so the song starts without waiting for it. */
    fun warm() {
        if (segmentUrls.isNotEmpty() && synchronized(lock) { cached.isEmpty() }) segment(0)
    }

    /**
     * Segment [i]'s bytes: from memory, else fetched (outside the lock, so a read is never held
     * behind another segment's fetch, the next song's warm-up included), shared with a
     * concurrent ask for the same segment.
     */
    private fun segment(i: Int): ByteArray {
        val task = synchronized(lock) {
            cached[i]?.let { return it }
            loading.getOrPut(i) { FutureTask { fetchChecked(i) } }
        }
        task.run() // nothing when another thread runs or ran it: then only waits for it below
        val bytes = try {
            task.get()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw java.io.InterruptedIOException("segment ${i + 1} interrupted")
        } catch (e: java.util.concurrent.ExecutionException) {
            synchronized(lock) { loading.remove(i, task) }
            throw (e.cause as? IOException) ?: IOException(e.cause)
        }
        synchronized(lock) {
            loading.remove(i, task)
            cached[i] = bytes
        }
        return bytes
    }

    private fun fetchChecked(i: Int): ByteArray {
        val t0 = System.nanoTime()
        val bytes = fetch(segmentUrls[i])
        fetched(i, bytes.size, (System.nanoTime() - t0) / 1_000_000)
        if (bytes.size.toLong() != segmentSizes[i]) throw IOException("segment ${i + 1} changed size")
        return bytes
    }

    /** Copies up to [length] bytes from [position] into [buffer]; -1 at the end. */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (position >= this.length) return -1
        if (position < head.size) {
            val n = minOf(length.toLong(), head.size - position).toInt()
            System.arraycopy(head, position.toInt(), buffer, offset, n)
            return n
        }
        var i = starts.binarySearch(position).let { if (it >= 0) it else -it - 2 }
        if (i < 0) i = 0
        val seg = segment(i)
        val inSeg = (position - starts[i]).toInt()
        val n = minOf(length, seg.size - inSeg)
        System.arraycopy(seg, inSeg, buffer, offset, n)
        return n
    }

    /** What the manifest says: where the init and the segments are, and each segment's length. */
    data class Plan(val initUrl: String, val segmentUrls: List<String>, val timescale: Long, val durations: LongArray)

    companion object {
        /** Segments kept per song: two readers, each with the one it is on and the one before. */
        private const val KEPT_SEGMENTS = 4
        // Segment sizes are asked all at once (same CDN host, kept-alive connections): ~4 rounds for a song.
        private const val PARALLEL = 16
        private const val KEEP_MS = 10 * 60_000L
        private val opens = DashOpenCache<DashLive>(limit = 4, ttlMs = KEEP_MS) { System.nanoTime() / 1_000_000 }
        private const val LOG = app.myspoti.host.android.WebPlayerHost.LOG

        /** The live file of [manifestB64] (kept a few minutes: the player opens it again on every seek). */
        fun open(manifestB64: String, headers: Map<String, String>, userAgent: String): DashLive =
            opens.open(manifestB64, headers, userAgent) { stableHeaders ->
                build(manifestB64, stableHeaders, userAgent)
            }

        private fun build(manifestB64: String, headers: Map<String, String>, userAgent: String): DashLive {
            val mpd = String(java.util.Base64.getMimeDecoder().decode(manifestB64))
            val plan = parse(mpd) ?: throw IOException("not a segmented DASH manifest")
            val get = { url: String -> httpBytes(url, headers, userAgent) }
            val pool = Executors.newFixedThreadPool(PARALLEL)
            val live = try {
                val init = pool.submit(Callable { get(plan.initUrl) })
                val sizes = plan.segmentUrls.map { u -> pool.submit(Callable { size(u, headers, userAgent) }) }
                val initBytes = init.get()
                val segmentSizes = LongArray(sizes.size) { sizes[it].get() }
                DashLive(initBytes + sidx(plan.timescale, plan.durations, segmentSizes), plan.segmentUrls, segmentSizes, fetched = { i, n, ms ->
                    android.util.Log.d(LOG, "dash: segment ${i + 1}/${plan.segmentUrls.size} fetched, $n bytes in $ms ms")
                }, fetch = get)
            } catch (e: java.util.concurrent.ExecutionException) {
                throw (e.cause as? IOException) ?: IOException(e.cause)
            } finally {
                pool.shutdownNow()
            }
            android.util.Log.d(LOG, "dash: opened, ${live.length} bytes in ${plan.segmentUrls.size} segments")
            return live
        }

        private const val MAX_SEGMENTS = 1000
        private const val MAX_SEGMENT_BYTES = 32 * 1024 * 1024

        private fun xmlUnescape(s: String): String =
            s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")

        /** A SegmentTemplate with a SegmentTimeline (`<S d= r=/>`, r repeats), absolute https addresses. */
        fun parse(mpd: String): Plan? {
            fun attr(name: String): String? {
                val m = Regex("\\b$name=([\"'])([^\"']+)\\1").find(mpd) ?: return null
                return xmlUnescape(m.groupValues[2])
            }
            val init = attr("initialization") ?: return null
            val media = attr("media") ?: return null
            if (!init.startsWith("https://", ignoreCase = true) || !media.startsWith("https://", ignoreCase = true)) return null
            val timescale = attr("timescale")?.toLongOrNull()?.takeIf { it in 1L..0xFFFFFFFFL } ?: 1L
            val start = attr("startNumber")?.toIntOrNull()?.takeIf { it >= 0 } ?: 1
            val durations = ArrayList<Long>()
            for (m in Regex("<S\\b[^>]*/?>").findAll(mpd)) {
                val d = Regex("\\bd=([\"'])(\\d+)\\1").find(m.value)?.groupValues?.get(2)?.toLongOrNull() ?: return null
                val rAttr = Regex("\\br=([\"'])([^\"']+)\\1").find(m.value)?.groupValues?.get(2)
                val r = if (rAttr != null) rAttr.toIntOrNull()?.takeIf { it in 0 until MAX_SEGMENTS } ?: return null else 0
                if (durations.size + r + 1 > MAX_SEGMENTS) return null
                repeat(r + 1) { durations += d }
            }
            if (durations.isEmpty()) return null
            val urls = durations.indices.map { media.replace("\$Number\$", (start + it).toString()) }
            return Plan(init, urls, timescale, durations.toLongArray())
        }

        /** An ISO-BMFF `sidx` (version 0): one reference per segment, each starting with a sync sample. */
        fun sidx(timescale: Long, durations: LongArray, sizes: LongArray): ByteArray {
            val n = sizes.size
            require(n in 1..0xFFFF) { "sidx segment count out of range: $n" }
            require(timescale in 1L..0xFFFFFFFFL) { "sidx timescale out of range: $timescale" }
            val out = java.nio.ByteBuffer.allocate(32 + 12 * n)
            out.putInt(32 + 12 * n).put("sidx".toByteArray()).putInt(0) // size, type, version 0 + flags
            out.putInt(1).putInt(timescale.toInt()).putInt(0).putInt(0) // reference_ID, timescale, earliest time, first offset
            out.putShort(0).putShort(n.toShort())
            for (i in 0 until n) {
                require(sizes[i] in 0L..0x7FFFFFFFL) { "sidx segment size out of range: ${sizes[i]}" }
                require(durations[i] in 0L..0xFFFFFFFFL) { "sidx segment duration out of range: ${durations[i]}" }
                out.putInt(sizes[i].toInt()) // reference_type 0 (media) + size
                out.putInt(durations[i].toInt())
                out.putInt(0x90000000.toInt()) // starts_with_SAP, SAP type 1
            }
            return out.array()
        }

        /** Through the safe client (see [MediaHttp]): the extension's headers go to its own host only, the app's User-Agent and Range anywhere. */
        private fun connect(url: String, method: String, headers: Map<String, String>, userAgent: String, range: String? = null) =
            MediaHttp.open(url, method, headers, buildMap { put("User-Agent", userAgent); range?.let { put("Range", it) } })

        private fun httpBytes(url: String, headers: Map<String, String>, userAgent: String): ByteArray =
            connect(url, "GET", headers, userAgent).use { c ->
                if (c.response.code !in 200..299) throw IOException("segment HTTP ${c.response.code}")
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                c.response.body.byteStream().use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > MAX_SEGMENT_BYTES) throw IOException("segment exceeds $MAX_SEGMENT_BYTES bytes")
                        out.write(buf, 0, n)
                    }
                }
                out.toByteArray()
            }

        /** A segment's length: HEAD, else the total of a one-byte range. */
        private fun size(url: String, headers: Map<String, String>, userAgent: String): Long {
            connect(url, "HEAD", headers, userAgent).use { h ->
                val n = h.response.header("Content-Length")?.toLongOrNull() ?: -1L
                if (h.response.code in 200..299 && n > 0) return n
            }
            connect(url, "GET", headers, userAgent, range = "bytes=0-0").use { r ->
                val total = r.response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                return total ?: throw IOException("segment size unknown (HTTP ${r.response.code})")
            }
        }
    }
}
