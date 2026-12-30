/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.offline

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import com.music.spotui.di.SongPlayer
import com.music.spotui.extensions.ExtensionAudio

/** The byte cache uses one namespace for each resolved stream representation. */
@OptIn(UnstableApi::class)
object ExtStreamCache {
    internal fun key(uri: Uri): String {
        val id = uri.lastPathSegment.orEmpty()
        val token = ExtensionAudio.cacheRepresentation(id)?.token
        // A valid cache prefix is only supplied with a resolved response.
        return token?.let { ExtensionCacheNamespace.key(id, it) }.orEmpty()
    }

    private fun cached(context: Context, answer: ExtensionAudio.CacheRepresentation): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(SongPlayer.mediaCache(context.applicationContext))
            .setUpstreamDataSourceFactory(OfflineCrypto.Factory(context, answer.stream))
            .setCacheKeyFactory { ExtensionCacheNamespace.key(answer.trackId, answer.token) }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    class Factory(private val context: Context) : DataSource.Factory {
        private val plain = OfflineCrypto.Factory(context)
        override fun createDataSource(): DataSource = Routing(context, plain.createDataSource())
    }

    private class Routing(private val context: Context, private val plain: DataSource) : DataSource {
        private var cache: DataSource? = null
        private var pinnedTrack: String? = null
        private var active: DataSource = plain
        private val listeners = mutableListOf<TransferListener>()

        override fun addTransferListener(transferListener: TransferListener) {
            listeners += transferListener
            plain.addTransferListener(transferListener)
            cache?.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val uri = dataSpec.uri
            active = if (uri.scheme == ExtensionAudio.SCHEME) {
                val id = uri.lastPathSegment.orEmpty()
                // Subsequent Media3 range opens on this data source must use the same bytes.
                cache?.takeIf { pinnedTrack == id } ?: run {
                    val stream = ExtensionAudio.resolveForPlayback(uri)
                    val resolved = ExtensionAudio.cacheRepresentation(id)?.takeIf { it.stream === stream }
                        ?: ExtensionAudio.CacheRepresentation(id, java.util.UUID.randomUUID().toString(), stream)
                    cached(context, resolved).createDataSource().also {
                        listeners.forEach(it::addTransferListener)
                        cache = it
                        pinnedTrack = id
                    }
                }
            } else plain
            return active.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active.read(buffer, offset, length)
        override fun getUri(): Uri? = active.uri
        override fun getResponseHeaders(): Map<String, List<String>> = active.responseHeaders
        override fun close() = active.close()
    }

    /** Size-bounded read ahead. The producer stays pinned even if the selected source changes. */
    fun cacheAhead(context: Context, uri: Uri, keepGoing: () -> Boolean, capBytes: Long? = null) {
        if (uri.scheme != ExtensionAudio.SCHEME || !keepGoing()) return
        val answer = ExtensionAudio.cacheRepresentation(uri.lastPathSegment.orEmpty()) ?: return
        val cap = (com.music.spotui.data.AppStorage.mediaCacheLimit() / 2).let { limit ->
            capBytes?.coerceAtMost(limit) ?: limit
        }
        if (cap <= 0) return
        val spec = DataSpec.Builder().setUri(uri).setLength(cap).build()
        val writer = CacheWriter(cached(context, answer).createDataSource(), spec, null) { _, _, _ -> }
        val watch = Thread {
            while (keepGoing()) runCatching { Thread.sleep(250) }.onFailure { return@Thread }
            writer.cancel()
        }.apply { isDaemon = true; name = "ext-cache-watch"; start() }
        try { writer.cache() } finally { watch.interrupt() }
    }
}
