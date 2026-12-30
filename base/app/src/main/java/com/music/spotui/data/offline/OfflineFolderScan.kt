package com.music.spotui.data.offline

import java.io.File
import java.io.IOException
import java.nio.file.DirectoryIteratorException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/**
 * Captures only regular files owned by the download directory. An unreadable folder or entry is
 * unknown, not empty. A concurrently replaced directory is likewise not a trustworthy inventory.
 */
internal data class OfflineFolderScan(
    val audio: Map<String, Long>,
    val covers: Map<String, Long>,
    val lyrics: Map<String, Long>,
) {
    companion object {
        fun capture(root: File): OfflineFolderScan? = try {
            val before = attributes(root.toPath())
            if (before == null || !before.isDirectory) null else {
                val audio = files(root.resolve("audio").toPath())
                val covers = files(root.resolve("covers").toPath())
                val lyrics = files(root.resolve("lyrics").toPath())
                if (sameDirectory(before, attributes(root.toPath()))) OfflineFolderScan(audio, covers, lyrics) else null
            }
        } catch (_: IOException) {
            null
        } catch (_: DirectoryIteratorException) {
            null
        } catch (_: SecurityException) {
            null
        }

        private fun attributes(path: Path): BasicFileAttributes? = try {
            Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        } catch (_: NoSuchFileException) {
            null
        }

        private fun sameDirectory(before: BasicFileAttributes, after: BasicFileAttributes?): Boolean =
            after?.isDirectory == true && before.fileKey() == after.fileKey() &&
                before.lastModifiedTime() == after.lastModifiedTime()

        private fun files(dir: Path): Map<String, Long> {
            val before = attributes(dir) ?: return emptyMap()
            if (!before.isDirectory) throw IOException("download location is no longer a folder")
            val result = LinkedHashMap<String, Long>()
            Files.newDirectoryStream(dir).use { listing ->
                for (path in listing) {
                    val attrs = attributes(path) ?: throw IOException("download inventory changed during scan")
                    if (attrs.isRegularFile) result[path.fileName.toString()] = attrs.size()
                }
            }
            if (!sameDirectory(before, attributes(dir))) throw IOException("download folder changed during scan")
            return result
        }
    }
}
