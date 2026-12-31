package com.music.spotui.queue

import com.music.spotui.data.index.LibraryIndex
import com.music.spotui.di.Graph
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * What the queue's tools remember (the commute setup, career walks, the albums being shuffled), one file each
 * and apart for every account, on this phone only.
 */
internal object QueueStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val writes = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "queue-tools").apply { isDaemon = true } }

    /** The account the files belong to: read when something is loaded, and again before it is written. */
    fun owner(): String = LibraryIndex.ownerKey ?: "none"

    private fun file(owner: String, name: String) = File(File(Graph.app.filesDir, "queue_tools"), "$owner-$name.json")

    fun <T> read(owner: String, name: String, kind: KSerializer<T>): T? = runCatching {
        file(owner, name).takeIf { it.isFile }?.let { json.decodeFromString(kind, it.readText()) }
    }.getOrNull()

    /** Written off the calling thread, one after the other; [value] must not change afterwards. */
    fun <T> write(owner: String, name: String, kind: KSerializer<T>, value: T?) {
        writes.execute {
            runCatching {
                val target = file(owner, name)
                if (value == null) { target.delete(); return@runCatching }
                target.parentFile?.mkdirs()
                val next = File(target.parentFile, target.name + ".new")
                next.writeText(json.encodeToString(kind, value))
                if (!next.renameTo(target)) { target.delete(); next.renameTo(target) }
            }
        }
    }

    /** The account [key] is removed from the phone, and what was kept for it. */
    fun forget(key: String?) {
        if (key == null || !com.music.spotui.data.index.ProfileIndexStore.validKey(key)) return
        writes.execute {
            runCatching { File(Graph.app.filesDir, "queue_tools").listFiles()?.filter { it.name.startsWith("$key-") }?.forEach { it.delete() } }
        }
    }
}
