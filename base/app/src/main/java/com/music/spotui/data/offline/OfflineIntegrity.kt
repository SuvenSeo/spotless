package com.music.spotui.data.offline

import java.io.File
import java.security.MessageDigest

/** What the file behind a download is worth. */
sealed interface FileVerdict {
    /** There, and the size and digest the index recorded. */
    data object Intact : FileVerdict

    /** The index lists it, the file is not there. */
    data object Missing : FileVerdict

    /** The storage did not tell us whether this is the original audio. Never delete on this result. */
    data object Unreadable : FileVerdict

    /** There, but not what was downloaded: cut short, written over, or another file. */
    data class Damaged(val reason: String) : FileVerdict
}

/**
 * Whether a downloaded file is still the one that was written: its length against the index, and
 * its SHA-256 when the index kept one (a length alone misses a file that was overwritten with one
 * of the same size). An unreadable file is not proven damaged; repair can quarantine it only after definite evidence.
 */
object OfflineIntegrity {
    /** Below this, a file cannot hold a song: the same floor a fresh download is held to. */
    const val MIN_BYTES = 10_000L

    /** The verdict for a file of [actualBytes] (null: not there) under an index entry of [expectedBytes] and [digest]. */
    fun verdict(expectedBytes: Long, actualBytes: Long?, digest: String? = null, actualDigest: () -> String? = { null }): FileVerdict {
        if (actualBytes == null) return FileVerdict.Missing
        if (actualBytes < MIN_BYTES) return FileVerdict.Damaged("$actualBytes bytes is not a song")
        if (expectedBytes > 0 && actualBytes != expectedBytes)
            return FileVerdict.Damaged("$actualBytes bytes, the index says $expectedBytes")
        if (!digest.isNullOrBlank()) {
            val actual = actualDigest() ?: return FileVerdict.Unreadable
            if (!actual.equals(digest, ignoreCase = true)) return FileVerdict.Damaged("the file changed since it was downloaded")
        }
        return FileVerdict.Intact
    }

    /** [verdict] for [file], reading it only when the index kept a digest. */
    fun verdict(entry: OfflineTrack, file: File): FileVerdict = try {
        val attrs = java.nio.file.Files.readAttributes(file.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java,
            java.nio.file.LinkOption.NOFOLLOW_LINKS)
        if (!attrs.isRegularFile) FileVerdict.Unreadable
        else verdict(entry.bytes, attrs.size(), entry.sha256) { sha256(file) }
    } catch (_: java.nio.file.NoSuchFileException) {
        FileVerdict.Missing
    } catch (_: java.io.IOException) {
        FileVerdict.Unreadable
    } catch (_: SecurityException) {
        FileVerdict.Unreadable
    }

    /** The file's SHA-256 in lower-case hex, or null when it cannot be read. */
    fun sha256(file: File): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}
