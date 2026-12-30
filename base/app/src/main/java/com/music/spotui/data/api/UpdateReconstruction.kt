/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import org.tukaani.xz.SingleXZInputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest

/** The output must be byte-for-byte identical to an independently hashed signed APK. */
internal object UpdateReconstruction {
    private const val BUFFER_BYTES = 64 * 1024
    private const val XZ_MEMORY_KIB = 12 * 1024 // Release preset 6 uses an 8 MiB dictionary.
    internal const val MAX_OPERATIONS = 8192
    private val MAGIC = "SPTDIF1\n".toByteArray(Charsets.US_ASCII)

    fun sha256(file: File, check: () -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                check()
                val length = input.read(buffer)
                if (length < 0) break
                digest.update(buffer, 0, length)
            }
        }
        return digest.hexDigest()
    }

    fun unpack(
        packed: File, out: File, targetBytes: Long, targetSha: String,
        base: File? = null, baseSha: String? = null, check: () -> Unit = {},
    ) {
        if (targetBytes !in 1..UpdatePayloads.MAX_BYTES || packed.length() !in 1 until targetBytes ||
            (base == null) != (baseSha == null)
        ) throw IOException("Invalid update reconstruction inputs")
        // Check the actual installed file again before trusting any references. App updates
        // never mutate this file in place; the incoming patch only reads its byte ranges.
        if (base != null && (base.length() !in 1..UpdatePayloads.MAX_BYTES || sha256(base, check) != baseSha))
            throw IOException("Installed APK did not match the update's base")
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_BYTES)
        var remaining = targetBytes
        packed.inputStream().buffered(BUFFER_BYTES).use { raw ->
            SingleXZInputStream(raw, XZ_MEMORY_KIB).use { xz ->
                out.outputStream().buffered(BUFFER_BYTES).use { target ->
                    fun write(length: Int) {
                        if (length <= 0 || length > remaining) throw IOException("Rebuilt APK exceeds its declared size")
                        target.write(buffer, 0, length)
                        digest.update(buffer, 0, length)
                        remaining -= length
                    }
                    fun copy(input: InputStream, length: Int) {
                        if (length <= 0 || length > remaining) throw IOException("Invalid literal length")
                        var left = length
                        while (left > 0) {
                            check()
                            val n = input.read(buffer, 0, minOf(left, buffer.size))
                            if (n <= 0) throw IOException("Truncated update record")
                            write(n)
                            left -= n
                        }
                    }
                    if (base == null) {
                        while (remaining > 0) copy(xz, minOf(remaining, BUFFER_BYTES.toLong()).toInt())
                    } else {
                        val input = DataInputStream(xz)
                        val magic = ByteArray(MAGIC.size).also { input.readFully(it) }
                        if (!magic.contentEquals(MAGIC)) throw IOException("Unknown update patch format")
                        RandomAccessFile(base, "r").use { previous ->
                            val length = previous.length()
                            var ended = false
                            for (record in 0 until MAX_OPERATIONS) {
                                check()
                                when (input.readUnsignedByte()) {
                                    0 -> { ended = true; break }
                                    1 -> {
                                        val offset = input.readInt().toLong()
                                        var left = input.readInt()
                                        if (offset < 0 || left <= 0 || left > remaining || offset + left > length)
                                            throw IOException("Invalid APK base range")
                                        previous.seek(offset)
                                        while (left > 0) {
                                            check()
                                            val n = minOf(left, buffer.size)
                                            previous.readFully(buffer, 0, n)
                                            write(n)
                                            left -= n
                                        }
                                    }
                                    2 -> copy(input, input.readInt())
                                    else -> throw IOException("Unknown update patch record")
                                }
                            }
                            if (!ended) throw IOException("Too many update patch records")
                        }
                    }
                    check()
                    // Consume the footer/checks and reject additional output or concatenated/trailing input.
                    if (remaining != 0L || xz.read() != -1 || raw.read() != -1)
                        throw IOException("Unexpected rebuilt APK length or trailing data")
                }
            }
        }
        if (digest.hexDigest() != targetSha) throw IOException("Rebuilt APK checksum did not match")
    }

    private fun MessageDigest.hexDigest() = digest().joinToString("") { "%02x".format(it) }
}
