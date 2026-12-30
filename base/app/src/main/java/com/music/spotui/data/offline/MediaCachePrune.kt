package com.music.spotui.data.offline

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.music.spotui.data.AppStorage
import com.music.spotui.di.SongPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Keeps the media cache (the songs the extensions stream, and the looping Canvas videos) within
 * its budget: the least recently read first ([CachePrune]), never the song playing, the one queued
 * next, or a song read in the last few minutes (a download's prefetch reads the next song ahead).
 * Everything here runs off the main thread.
 */
@OptIn(UnstableApi::class)
object MediaCachePrune {
    /** A cached song read this recently is left alone: it is playing, about to play, or just played. */
    private const val RECENT_MS = 10 * 60_000L

    /** The most recently read items, besides [RECENT_MS]: the song playing and the one queued next. */
    private const val PROTECTED_RECENT = 2

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Sweeps once, a while after launch (the player may be reading the cache by then), never blocking the caller. */
    fun sweepLater(context: Context, afterMs: Long = 30_000) {
        scope.launch {
            delay(afterMs)
            runCatching { sweep(context) }
        }
    }

    /**
     * Drops the least recently read cache entries until the cache fits [budgetBytes] (the Settings
     * choice), sparing the protected ones; returns what it dropped. Blocking: off the main thread.
     */
    fun sweep(context: Context, budgetBytes: Long = AppStorage.mediaCacheMb * 1024L * 1024): PrunePlan {
        // Nothing cached (the cache was never opened): opening it here would only create it.
        val dir = File(context.cacheDir, "media")
        if (!dir.isDirectory || dir.listFiles().isNullOrEmpty()) return PrunePlan(emptyList(), 0, 0)
        val cache = SongPlayer.mediaCache(context.applicationContext)
        val items = cache.keys.mapNotNull { key ->
            val spans = runCatching { cache.getCachedSpans(key) }.getOrDefault(emptySet())
            val bytes = spans.sumOf { it.length }
            if (bytes <= 0) null else CachedItem(key, bytes, spans.maxOf { it.lastTouchTimestamp })
        }
        if (items.isEmpty()) return PrunePlan(emptyList(), 0, 0)
        val now = System.currentTimeMillis()
        val protected = HashSet(CachePrune.newest(items, PROTECTED_RECENT))
        items.filter { now - it.lastUsed < RECENT_MS }.mapTo(protected) { it.key }
        protected += playingKeys()
        val plan = CachePrune.plan(items, budgetBytes, protected)
        plan.evict.forEach { runCatching { cache.removeResource(it) } }
        return plan
    }

    /** The cache keys of the song playing and the one queued next, when the player knows them. */
    private fun playingKeys(): Set<String> = runCatching {
        val np = SongPlayer.nowPlaying.value
        val keys = HashSet<String>()
        val rawUris = listOfNotNull(np.uri.takeIf { it.isNotBlank() }, np.next?.let { "spotify:track:${it.spotifyTrackId}" })
        for (raw in rawUris) {
            val parsed = runCatching { Uri.parse(raw) }.getOrNull() ?: continue
            if (parsed.scheme == com.music.spotui.extensions.ExtensionAudio.SCHEME) {
                keys += ExtStreamCache.key(parsed)
            }
            val trackId = raw.substringAfterLast(':').takeIf { it.isNotBlank() } ?: continue
            val rep = com.music.spotui.extensions.ExtensionAudio.cacheRepresentation(trackId) ?: continue
            keys += ExtStreamCache.key(Uri.parse("${com.music.spotui.extensions.ExtensionAudio.SCHEME}://track/$trackId"))
            keys += "${ExtStreamCache.key(Uri.parse("${com.music.spotui.extensions.ExtensionAudio.SCHEME}://track/$trackId"))}@${rep.token}"
        }
        keys
    }.getOrDefault(emptySet())
}
