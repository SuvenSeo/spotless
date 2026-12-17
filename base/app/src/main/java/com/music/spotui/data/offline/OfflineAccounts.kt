package com.music.spotui.data.offline

import android.content.Context
import app.myspoti.host.android.Logbook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Downloads belong to the Spotify account that made them. The downloads folder (`offline/`: songs,
 * episodes, lists, queues) is stamped with its account; on sign-out it is put aside under that
 * account (`offline-accounts/<key>/`) and the next account starts with none. Signing in again
 * brings that account's own folder back. Nothing is deleted: a phone shared by two accounts keeps
 * both sets, each seen only by its own account. Downloads made before the stamp existed go to the
 * first account seen signed in.
 */
object OfflineAccounts {
    private const val OWNER = "owner"
    private val lock = Mutex()

    private fun live(context: Context) = File(context.filesDir, "offline")
    private fun parked(context: Context, key: String) = File(context.filesDir, "offline-accounts/$key")
    private fun ownerOf(dir: File): String? = File(dir, OWNER).takeIf { it.isFile }?.readText()?.trim()?.ifBlank { null }

    /** Blocking stamp check for background tasks that combine download and profile data. */
    internal fun ownedBy(context: Context, key: String): Boolean =
        runCatching { ownerOf(live(context)) == key }.getOrDefault(false)

    /** A stable, opaque folder name for a Spotify user id (the id itself is not written down). */
    internal fun keyOf(userId: String): String =
        MessageDigest.getInstance("SHA-256").digest(userId.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

    /** Signing out: this account's downloads go aside; [userId] names them when the folder has no stamp yet. */
    suspend fun park(context: Context, userId: String?) = lock.withLock {
        val dir = live(context)
        val stampedOwner = runCatching { ownerOf(dir) }.getOrNull()
        if (stampedOwner == null && probe(File(dir, OWNER)) != 0L) {
            retainButHide()
            Logbook.log("offline: account marker is unreadable; downloads were not reassigned")
            return@withLock
        }
        val owner = stampedOwner ?: userId?.let(::keyOf)
        if (owner == null && contentsOf(dir) == LocalContents.Empty) return@withLock
        // Whose they are is unknown (never signed in online since): kept aside, never given to anyone.
        val key = owner ?: "unclaimed-${System.currentTimeMillis()}"
        stopDownloads(dir)
        val moved = withContext(Dispatchers.IO) { OfflineStore.moving { putAside(dir, parked(context, key)) } }
        if (!moved) {
            // Still in place and still stamped with their account: the next sign-in puts them aside.
            retainButHide()
            Logbook.log("offline: downloads not put aside for sign-out")
            return@withLock
        }
        reopen(context)
        Logbook.log("offline: downloads put aside for sign-out")
    }

    /** [userId] is signed in: its downloads are the ones shown; downloads with no stamp yet become its own. */
    suspend fun claim(context: Context, userId: String) = lock.withLock {
        val key = keyOf(userId)
        val dir = live(context)
        val owner = runCatching { ownerOf(dir) }.getOrNull()
        if (owner == key) {
            if (OfflineStore.awaitingOwner) reopen(context)
            return@withLock
        }
        if (owner == null && probe(File(dir, OWNER)) != 0L) {
            retainButHide()
            Logbook.log("offline: account marker is unreadable; downloads were not reassigned")
            return@withLock
        }
        if (owner == null) {
            when (contentsOf(dir)) {
                LocalContents.Present -> {
                    stamp(dir, key)
                    if (OfflineStore.awaitingOwner && ownedBy(context, key)) reopen(context)
                    return@withLock
                }
                LocalContents.Unknown -> {
                    retainButHide()
                    Logbook.log("offline: unreadable downloads kept in place; ownership not changed")
                    return@withLock
                }
                LocalContents.Empty -> Unit
            }
        }
        // Another account's downloads are in place (a sign-out that could not put them aside), or none.
        stopDownloads(dir)
        val ready = withContext(Dispatchers.IO) {
            OfflineStore.swapFolder(Claimed.NOT_CLEARED) { swap(context, dir, owner, key) }
        }
        if (ready != Claimed.READY) {
            Logbook.log(
                if (ready == Claimed.NOT_CLEARED) "offline: the other account's downloads could not be put aside"
                else "offline: this account's downloads could not be brought back; they stay put aside, tried again at the next sign-in"
            )
            retainButHide()
            return@withLock
        }
        reopen(context)
        // Its queues came back with its folder: they go on where they stopped.
        OfflineDownloader.resumePending()
        PodcastDownloader.resumePending()
        Logbook.log("offline: this account's downloads in place (${OfflineStore.tracks.size} songs)")
    }

    private enum class Claimed { READY, NOT_CLEARED, NOT_BROUGHT_BACK }

    /** The downloads of [owner] (or none) in [dir] go aside, and those of [key] come back in their place. */
    private fun swap(context: Context, dir: File, owner: String?, key: String): Claimed {
        // This account's stamp only goes on an emptied folder or its own: downloads that could not
        // be moved keep their own account's stamp, never this one.
        val cleared = if (owner != null) putAside(dir, parked(context, owner)) else when {
            probe(dir) == 0L -> true
            contentsOf(dir) != LocalContents.Empty -> false
            else -> putAside(dir, parked(context, "empty-" + java.util.UUID.randomUUID().toString()))
        }
        if (!cleared) return Claimed.NOT_CLEARED
        val back = parked(context, key)
        // Not stamped when its own folder did not come back: an empty folder with its stamp would
        // read as its downloads in place, and the folder put aside would never be tried again.
        if (back.isDirectory && !(back.renameTo(dir) && dir.isDirectory)) return Claimed.NOT_BROUGHT_BACK
        stamp(dir, key)
        return Claimed.READY
    }

    /**
     * Moves [dir] to [to]. A folder already there (left by an earlier sign-out that went wrong) is
     * kept under another name rather than deleted. False when the move failed: [dir] is untouched.
     */
    private fun putAside(dir: File, to: File): Boolean {
        to.parentFile?.mkdirs()
        if (to.exists() && !to.renameTo(File(to.parentFile, "${to.name}-${System.currentTimeMillis()}"))) return false
        return dir.renameTo(to)
    }

    private fun stamp(dir: File, key: String) {
        dir.mkdirs()
        runCatching { com.music.spotui.data.writeTextSafely(File(dir, OWNER), key) }
    }

    internal enum class LocalContents { Empty, Present, Unknown }

    /**
     * No destructive action can use Java File.exists()/list() false as proof of emptiness.
     * Keep unrecognised or inaccessible folders in place until ownership can be checked.
     */
    internal fun contentsOf(dir: File): LocalContents {
        val state = probe(dir)
        if (state == 0L) return LocalContents.Empty
        if (state == null) return LocalContents.Unknown
        val candidates = listOf("index.json", "index.json.bak", "index.json.old", "collections.json",
            "pending.json", "podcasts-pending.json", "recovered").map { name -> probe(File(dir, name)) }
        if (candidates.any { it == null }) return LocalContents.Unknown
        if (candidates.any { it != null && it > 2 }) return LocalContents.Present
        val scan = OfflineFolderScan.capture(dir) ?: return LocalContents.Unknown
        return if (scan.audio.isNotEmpty() || scan.covers.isNotEmpty() || scan.lyrics.isNotEmpty())
            LocalContents.Present else LocalContents.Empty
    }

    private fun probe(file: File): Long? = try {
        val attrs = java.nio.file.Files.readAttributes(file.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java,
            java.nio.file.LinkOption.NOFOLLOW_LINKS)
        when {
            attrs.isDirectory -> 3L
            attrs.isRegularFile -> attrs.size().coerceAtLeast(1L)
            else -> null
        }
    } catch (_: java.nio.file.NoSuchFileException) {
        0L
    } catch (_: java.io.IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    /** Running downloads stop; the queues on disk are kept as they were, so they resume with their account. */
    private suspend fun stopDownloads(dir: File) {
        // A lists write still on its way is this account's, and the folder below is about to move.
        val queues = listOf(File(dir, "pending.json"), File(dir, "podcasts-pending.json"))
        val saved = withContext(Dispatchers.IO) {
            OfflineCollections.flushWrites()
            OfflineDownloader.flushWrites()
            queues.map { f -> f to f.takeIf { it.isFile }?.readText() }
        }
        OfflineDownloader.forgetSession()
        PodcastDownloader.forgetSession()
        withContext(Dispatchers.IO) {
            OfflineDownloader.flushWrites()
            OfflineCollections.flushWrites()
            saved.forEach { (f, text) -> if (text != null) runCatching { com.music.spotui.data.writeTextSafely(f, text) } }
        }
    }

    private suspend fun retainButHide() = withContext(Dispatchers.IO) {
        OfflineStore.hideUnconfirmedDownloads()
        OfflineCollections.hideUnconfirmedShelf()
    }

    private suspend fun reopen(context: Context) = withContext(Dispatchers.IO) {
        OfflineStore.reopen(context)
        OfflineCollections.reopen()
    }
}
