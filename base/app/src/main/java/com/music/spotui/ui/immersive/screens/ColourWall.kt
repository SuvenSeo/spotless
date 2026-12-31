/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.screens

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.os.MessageQueue
import androidx.compose.ui.graphics.toArgb
import com.music.spotui.data.Connection
import com.music.spotui.data.DataSaver
import com.music.spotui.data.ask.AskText
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.writeTextSafely
import com.music.spotui.di.Palette
import com.music.spotui.ui.components.spotifyImageUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** A cover as the wall sorts it: the colour its page would open in ([argb]) and how bright it is, 0 to 1. */
internal data class WallColour(val argb: Int, val brightness: Float)

/** The order of the colour wall, and of the wall of neglected albums. Nothing here touches Android. */
internal object WallOrder {
    /** Twelve families of hue around the wheel, red split across its two ends put back together. */
    private const val FAMILIES = 12
    private const val GREY = FAMILIES

    /** The hue family of [argb], or [GREY] for a cover with no colour to speak of. */
    fun family(argb: Int): Int {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val most = maxOf(r, g, b)
        val spread = most - minOf(r, g, b)
        if (most <= 0f || spread / most < .12f) return GREY
        val sixth = when (most) {
            r -> (g - b) / spread
            g -> 2f + (b - r) / spread
            else -> 4f + (r - g) / spread
        }
        val hue = (sixth * 60f + 360f) % 360f
        return ((hue + 180f / FAMILIES) % 360f / (360f / FAMILIES)).toInt().coerceIn(0, FAMILIES - 1)
    }

    /**
     * [albums] from red round to pink, then the greys. Each family runs the other way from the one
     * before it, dark to light and then light to dark, so the wall has no hard edge between them.
     * Covers not read yet wait at the end, in the order they came.
     */
    fun <T> byColour(albums: List<T>, colourOf: (T) -> WallColour?): List<T> {
        val (known, waiting) = albums.map { it to colourOf(it) }.partition { it.second != null }
        return known.map { (album, colour) -> Triple(album, family(colour!!.argb), colour.brightness) }
            .sortedWith(compareBy({ it.second }, { if (it.second % 2 == 0) it.third else -it.third }))
            .map { it.first } + waiting.map { it.first }
    }

    /** Never heard first, the longest saved of those leading; then the ones left alone longest. */
    fun <T> neglectedFirst(albums: List<T>, lastHeard: (T) -> Long, savedAt: (T) -> String): List<T> =
        albums.sortedWith(compareBy({ lastHeard(it) }, { savedAt(it).isBlank() }, { savedAt(it) }))

    /** Which album stands for the part of the wall on screen, first to last as it is scrolled end to end. */
    fun focus(first: Int, visible: Int, total: Int): Int {
        val room = total - visible
        return if (room <= 0) 0 else (first.toFloat() / room * (total - 1)).roundToInt().coerceIn(0, total - 1)
    }

    /** The first album to show for the wall to stand at [fraction] of its length. */
    fun firstAt(fraction: Float, visible: Int, total: Int): Int =
        ((total - visible).coerceAtLeast(0) * fraction.coerceIn(0f, 1f)).roundToInt()

    /**
     * When each of [albums] was last heard on this phone, by its id; an album not in the answer never
     * was. A listen names the album page it was started from, or else the song's album and artists.
     */
    fun lastHeard(albums: List<LibraryEntry>, listens: List<ListenHistory.Listen>): Map<String, Long> {
        val byName = albums.groupBy { AskText.fold(it.name) }
        val artists = albums.associate { it.spotifyId to artistsOf(it) }
        val saved = albums.mapTo(HashSet()) { it.spotifyId }
        val out = HashMap<String, Long>()
        fun heard(id: String, at: Long) { if (at > (out[id] ?: 0L)) out[id] = at }
        for (listen in listens) {
            if (listen.episode == true) continue
            val from = listen.context.takeIf { it.startsWith("spotify:album:") }?.substringAfterLast(':')
            if (from != null && from in saved) { heard(from, listen.atMs); continue }
            val sameName = byName[AskText.fold(listen.album)].orEmpty()
            if (listen.album.isBlank() || sameName.isEmpty()) continue
            val by = listen.artists.map(AskText::fold)
            for (album in sameName) {
                val credited = artists[album.spotifyId].orEmpty()
                if (credited.isEmpty() || by.any { it in credited }) heard(album.spotifyId, listen.atMs)
            }
        }
        return out
    }

    private fun artistsOf(album: LibraryEntry): Set<String> =
        album.artists.ifBlank { album.subtitle.substringBefore(" • ") }.let { line -> line.split(", ") + line }
            .map(AskText::fold).filterTo(HashSet()) { it.isNotEmpty() }
}

/** The saved albums of a library: no playlists, folders or shows, and each album once. */
internal fun wallAlbums(entries: List<LibraryEntry>): List<LibraryEntry> =
    entries.filter { !it.isPlaylist && !it.isFolder && it.uri.startsWith("spotify:album:") && it.coverUri.isNotBlank() }
        .distinctBy { it.spotifyId }

/**
 * The colours of the saved albums' covers, read once each and kept in a file beside the account's
 * library index. The Library asks for them while the phone is idle; the wall itself asks at once.
 */
internal object WallColours {
    private const val FILE = "wall_colours.txt"
    private const val KEPT_MAX = 6_000
    /** The wall is put in order again after this many covers, not after each one. */
    private const val SHOW_EVERY = 24

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _known = MutableStateFlow<Map<String, WallColour>>(emptyMap())
    /** By [editorialArtworkKey]. */
    val known: StateFlow<Map<String, WallColour>> = _known

    private val _reading = MutableStateFlow<Pair<Int, Int>?>(null)
    /** How many of how many covers are read, while the wall is being put together. */
    val reading: StateFlow<Pair<Int, Int>?> = _reading

    private var job: Job? = null
    private var owner: Long? = null

    /** Reads the [covers] not known yet. [idle] waits for the phone to have nothing else to do, and never uses the network's data on a saver. */
    @Synchronized
    fun prepare(context: Context, covers: List<String>, idle: Boolean) {
        val session = LibraryIndex.ready.value ?: return
        // The wall is already being read for: the Library coming back must not slow it down.
        if (idle && _reading.value != null) return
        val app = context.applicationContext
        val before = job
        job = scope.launch {
            before?.cancel()
            before?.join()
            try { read(app, session, covers, idle) } finally { _reading.value = null }
        }
    }

    /** The wall is closed: the rest can wait for an idle moment. */
    @Synchronized
    fun pause() { job?.cancel() }

    private suspend fun read(app: Context, session: Long, covers: List<String>, idle: Boolean) {
        val file = File(LibraryIndex.directory(session) ?: return, FILE)
        if (owner != session) {
            _known.value = runCatching { decode(file.readText()) }.getOrDefault(emptyMap())
            owner = session
        }
        val colours = LinkedHashMap(_known.value)
        val missing = covers.distinctBy(::editorialArtworkKey).filter { editorialArtworkKey(it) !in colours }
        if (missing.isEmpty()) return
        val held = colours.size
        var shown = held
        fun show() {
            if (LibraryIndex.session != session) throw CancellationException("another account")
            _known.value = LinkedHashMap(colours)
            shown = colours.size
        }
        try {
            missing.forEachIndexed { i, cover ->
                if (idle) {
                    if (DataSaver.active || Connection.offline) return
                    awaitIdle()
                } else _reading.value = i to missing.size
                val url = spotifyImageUrl(cover) ?: return@forEachIndexed
                val colour = try {
                    Palette.inspectCover(app, url, ::wallColourOf)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null // Not to be had now: asked for again next time.
                }
                if (colour != null) colours[editorialArtworkKey(cover)] = colour
                if (colours.size - shown >= SHOW_EVERY) show()
            }
        } finally {
            // Stopped halfway, what was read is still kept.
            if (colours.size > held && LibraryIndex.session == session) {
                _known.value = LinkedHashMap(colours)
                runCatching { writeTextSafely(file, encode(colours), sync = false) }
            }
        }
    }

    /** Suspends until the main thread has run out of work, two seconds at most. */
    private suspend fun awaitIdle() {
        withTimeoutOrNull(2_000L) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Unit> { waiting ->
                    val queue = Looper.myQueue()
                    val handler = MessageQueue.IdleHandler {
                        if (waiting.isActive) waiting.resume(Unit)
                        false
                    }
                    queue.addIdleHandler(handler)
                    waiting.invokeOnCancellation { queue.removeIdleHandler(handler) }
                }
            }
        }
    }

    internal fun encode(colours: Map<String, WallColour>): String =
        colours.entries.toList().takeLast(KEPT_MAX).joinToString("\n") { (key, c) ->
            "$key ${Integer.toHexString(c.argb)} ${(c.brightness * 1000).toInt()}"
        }

    internal fun decode(text: String): Map<String, WallColour> {
        val out = LinkedHashMap<String, WallColour>()
        for (line in text.lineSequence()) {
            val parts = line.split(' ')
            if (parts.size != 3) continue
            val argb = parts[1].toLongOrNull(16)?.toInt() ?: continue
            val brightness = parts[2].toIntOrNull() ?: continue
            out[parts[0]] = WallColour(argb, (brightness / 1000f).coerceIn(0f, 1f))
        }
        return out
    }
}

/** The colour the app already gives this cover's page, with the brightness of the whole picture. */
private fun wallColourOf(bitmap: Bitmap): WallColour {
    val small = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
    val pixels = IntArray(16 * 16)
    small.getPixels(pixels, 0, 16, 0, 0, 16, 16)
    val light = pixels.sumOf { p ->
        (0.299 * (p shr 16 and 0xFF) + 0.587 * (p shr 8 and 0xFF) + 0.114 * (p and 0xFF)) / 255.0
    } / pixels.size
    return WallColour(editorialArtworkColor(bitmap, preferLight = false).ground.toArgb(), light.toFloat())
}
