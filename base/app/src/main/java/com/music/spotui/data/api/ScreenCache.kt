package com.music.spotui.data.api

import android.util.AtomicFile
import android.util.Log
import com.music.spotui.data.entity.HomeFeedModel
import com.music.spotui.data.entity.LibraryEntry
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.Graph
import com.music.spotui.data.index.LibraryIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The last home feed, library and Liked Songs (and a few playlist and album pages), kept on disk: after a restart the screens
 * show them at once, while the hidden Web Player is still starting, then refresh.
 * Private app storage by confirmed owner; removed on explicit sign-out ([forget]).
 */
object ScreenCache {
    private const val TAG = "ScreenCache"
    // Bumped when a cached model changes shape.
    private const val DIR = "screen_cache2"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    // One thread: writes and forget() run in call order, so a write already in
    // flight at logout cannot land after the clear and restore the old account.
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    /** Missing ownership is a cache miss, never a reason to adopt another account's files. */
    fun currentDirectory(): File? = LibraryIndex.ownerKey?.let { File(File(Graph.app.filesDir, DIR), it) }

    private fun enqueue(action: (File) -> Unit) {
        val generation = LibraryIndex.generation
        val folder = currentDirectory() ?: return
        io.launch {
            if (generation != LibraryIndex.generation || currentDirectory() != folder) return@launch
            folder.mkdirs()
            action(folder)
        }
    }

    val home = Entry("home", HomeFeedModel.serializer())
    val libraryRoot = Entry("library_root", ListSerializer(LibraryEntry.serializer()))
    val liked = Entry("liked", ListSerializer(SongsModel.serializer()))
    /** Search's "Browse all" tiles, each as uri, title, colour and image. */
    val browse = Entry("browse", ListSerializer(ListSerializer(String.serializer())))

    /**
     * When Liked Songs were last read in full from Spotify (not just their newest page): the list
     * on storage is trusted for a day after that, see Api.getLikedPage. Null when never.
     */
    fun likedFullAt(): Long? = currentDirectory()?.let { dir -> runCatching { File(dir, "liked_full.stamp").takeIf { it.exists() }?.readText()?.trim()?.toLong() }.getOrNull() }

    fun markLikedFull() { enqueue { dir -> runCatching { File(dir, "liked_full.stamp").writeText(System.currentTimeMillis().toString()) } } }

    /** An album page opened before, one file per album: it opens whole at once, the network refreshing it behind. */
    fun albumPage(id: String) = Entry("album_page_$id", com.music.spotui.data.entity.ContextPageModel.serializer())

    /** Keeps the [keep] most recent album pages on storage and deletes the others. */
    fun pruneAlbumPages(keep: Int) {
        enqueue { dir ->
            dir.listFiles { f -> f.name.startsWith("album_page_") && f.name.endsWith(".json") }
                ?.sortedByDescending { it.lastModified() }?.drop(keep)?.forEach { it.delete() }
        }
    }

    /** A playlist page fetched ahead (see PagePrefetch), one file per playlist. */
    fun page(id: String) = Entry("page_$id", com.music.spotui.data.entity.ContextPageModel.serializer())

    /**
     * The page of a list downloaded as a whole (see OfflineCollections): cover, details and songs
     * in order, so it opens offline. Never pruned; gone with the list or at logout.
     */
    fun offlinePage(id: String) = Entry("offline_page_$id", com.music.spotui.data.entity.ContextPageModel.serializer())

    fun dropOfflinePage(id: String) { enqueue { dir -> File(dir, "offline_page_$id.json").delete() } }

    /** When the page of [id] was last saved; null when there is none. */
    fun pageSavedAt(id: String): Long? = currentDirectory()?.let { dir -> File(dir, "page_$id.json").takeIf { it.exists() }?.lastModified() }

    /** A page kept on storage: which list, when it was saved, and whether it is the offline copy. */
    data class SavedPage(val id: String, val savedAt: Long, val offline: Boolean)

    /** Every playlist page on storage (opened, prefetched or kept for offline), newest first. */
    fun savedPages(): List<SavedPage> = currentDirectory()?.let { savedPages(it, "page_", "offline_page_") }.orEmpty()

    /** Every album page on storage (opened before), newest first. */
    fun savedAlbumPages(): List<SavedPage> =
        runCatching { currentDirectory()?.listFiles { f -> f.name.startsWith("album_page_") && f.name.endsWith(".json") } }
            .getOrNull().orEmpty()
            .mapNotNull { f ->
                f.name.removePrefix("album_page_").removeSuffix(".json").takeIf { it.isNotBlank() }
                    ?.let { SavedPage(it, f.lastModified(), false) }
            }
            .sortedByDescending { it.savedAt }

    private fun savedPages(root: File, plain: String, offline: String): List<SavedPage> =
        runCatching { root.listFiles { f -> f.name.endsWith(".json") } }.getOrNull().orEmpty()
            .mapNotNull { f ->
                val name = f.name.removeSuffix(".json")
                when {
                    name.startsWith(offline) -> name.removePrefix(offline).takeIf { it.isNotBlank() }?.let { SavedPage(it, f.lastModified(), true) }
                    name.startsWith(plain) -> name.removePrefix(plain).takeIf { it.isNotBlank() }?.let { SavedPage(it, f.lastModified(), false) }
                    else -> null
                }
            }
            .sortedByDescending { it.savedAt }

    /** Keeps the [keep] most recent pages on storage and deletes the others. */
    fun prunePages(keep: Int) {
        enqueue { dir ->
            dir.listFiles { f -> f.name.startsWith("page_") && f.name.endsWith(".json") }
                ?.sortedByDescending { it.lastModified() }?.drop(keep)?.forEach { it.delete() }
        }
    }

    class Entry<T>(private val name: String, private val serializer: KSerializer<T>) {
        /** Hold one file handle across the whole read, including error recovery. */
        fun read(): T? {
            val generation = LibraryIndex.generation
            val folder = currentDirectory() ?: return null
            val file = AtomicFile(File(folder, "$name.json"))
            return runCatching {
                if (!file.baseFile.exists()) return null
                json.decodeFromString(serializer, file.readFully().decodeToString())
            }.onFailure { Log.w(TAG, "drop unreadable $name: ${it.javaClass.simpleName}"); runCatching { file.delete() } }
                .getOrNull()?.takeIf { generation == LibraryIndex.generation && folder == currentDirectory() }
        }

        fun write(value: T) {
            enqueue { dir ->
                runCatching {
                    val f = AtomicFile(File(dir, "$name.json"))
                    val out = f.startWrite()
                    try {
                        out.write(json.encodeToString(serializer, value).encodeToByteArray())
                        f.finishWrite(out)
                    } catch (t: Throwable) { f.failWrite(out); throw t }
                }.onFailure { Log.w(TAG, "could not save $name: ${it.javaClass.simpleName}") }
            }
        }
    }

    /** Explicit sign-out or account removal only. A temporary detach leaves every
     * account's offline pages intact. Never resolve the path from a future session. */
    internal fun forget(key: String?) {
        if (key == null || !com.music.spotui.data.index.ProfileIndexStore.validKey(key)) return
        val folder = File(File(Graph.app.filesDir, DIR), key)
        io.launch {
            // A rapid re-login to the same identity must not erase its new pages.
            if (LibraryIndex.ownerKey != key) folder.deleteRecursively()
        }
    }
}
