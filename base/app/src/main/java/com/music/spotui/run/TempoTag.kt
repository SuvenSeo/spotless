/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.run

/** The bytes of a file, read where they are asked for. Fewer than asked at the end of the file. */
interface TagBytes {
    val size: Long
    fun read(at: Long, count: Int): ByteArray
}

/**
 * The tempo a music file says it has: ID3's TBPM (MP3, and FLAC or WAV files that start with an ID3 tag),
 * FLAC's BPM comment and MP4's tempo atom. Only the tag is read, never the sound: a file without one
 * has no known tempo. A broken file gives null, whatever its lengths claim.
 */
object TempoTag {
    private const val MAX_ITEMS = 4_000
    private const val MAX_COMMENTS = 1 shl 18

    fun read(file: TagBytes): Double? = runCatching {
        val head = file.read(0, 12)
        when {
            head.text(0, 3) == "ID3" -> id3(file, head) ?: flac(file, id3End(head))
            head.text(0, 4) == "fLaC" -> flac(file, 0)
            head.text(4, 4) == "ftyp" -> mp4(file)
            else -> null
        }
    }.getOrNull()

    /** "128", "128.00" or "127,9". */
    fun parse(text: String): Double? =
        text.trim { it <= ' ' || it == '\uFEFF' }.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= Tempo.RANGE.first && it <= Tempo.RANGE.last }

    private fun id3End(head: ByteArray): Long = 10L + head.syncsafe(6)

    private fun id3(file: TagBytes, head: ByteArray): Double? {
        val version = head.u8(3)
        val flags = head.u8(5)
        // An older tag written "unsynchronised" shifts every length in it: left alone rather than misread.
        if (version !in 2..4 || (version < 4 && flags and 0x80 != 0)) return null
        val end = minOf(id3End(head), file.size)
        var at = 10L
        if (version >= 3 && flags and 0x40 != 0) {
            val extra = file.read(at, 4)
            at += if (version == 4) extra.syncsafe(0).toLong() else extra.u32(0) + 4
        }
        val header = if (version == 2) 6 else 10
        repeat(MAX_ITEMS) {
            if (at + header > end) return null
            val frame = file.read(at, header)
            if (frame.u8(0) == 0) return null
            val length = when (version) {
                2 -> (frame.u8(3) shl 16 or (frame.u8(4) shl 8) or frame.u8(5)).toLong()
                3 -> frame.u32(4)
                else -> frame.syncsafe(4).toLong()
            }
            val name = if (version == 2) frame.text(0, 3) else frame.text(0, 4)
            if (name == "TBPM" || name == "TBP") {
                if (version > 2 && frame.u8(9) != 0) return null
                return parse(id3Text(file.read(at + header, minOf(length, 64L).toInt())))
            }
            at += header + length
        }
        return null
    }

    private fun id3Text(body: ByteArray): String {
        if (body.isEmpty()) return ""
        val charset = when (body[0].toInt()) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return String(body, 1, body.size - 1, charset).substringBefore('\u0000')
    }

    private fun flac(file: TagBytes, start: Long): Double? {
        if (file.read(start, 4).text(0, 4) != "fLaC") return null
        var at = start + 4
        repeat(128) {
            val head = file.read(at, 4)
            val length = head.u8(1) shl 16 or (head.u8(2) shl 8) or head.u8(3)
            if (head.u8(0) and 0x7F == 4) return comments(file.read(at + 4, minOf(length, MAX_COMMENTS)))
            if (head.u8(0) and 0x80 != 0) return null
            at += 4 + length
        }
        return null
    }

    /** Vorbis comments: little-endian lengths, "NAME=value" each. */
    private fun comments(body: ByteArray): Double? {
        var at = 4L + body.u32le(0)
        val count = body.u32le(at.toInt())
        at += 4
        repeat(minOf(count, MAX_ITEMS.toLong()).toInt()) {
            val length = body.u32le(at.toInt())
            at += 4
            if (at + length > body.size) return null
            if (length < 64) {
                val entry = String(body, at.toInt(), length.toInt(), Charsets.UTF_8)
                val name = entry.substringBefore('=').uppercase(java.util.Locale.ROOT)
                if (name == "BPM" || name == "TBPM" || name == "TEMPO") parse(entry.substringAfter('=', ""))?.let { return it }
            }
            at += length
        }
        return null
    }

    private fun mp4(file: TagBytes): Double? {
        var from = 0L
        var to = file.size
        for (name in listOf("moov", "udta", "meta", "ilst", "tmpo", "data")) {
            val atom = atom(file, from, to, name) ?: return null
            // "meta" has a version before what it holds.
            from = atom.first + if (name == "meta") 4 else 0
            to = atom.second
        }
        // "data": its type and its language, then the tempo as a whole number.
        val value = file.read(from + 8, 2)
        return parse((value.u8(0) shl 8 or value.u8(1)).toString())
    }

    /** Where the content of the first [name] atom between [from] and [to] starts and ends. */
    private fun atom(file: TagBytes, from: Long, to: Long, name: String): Pair<Long, Long>? {
        var at = from
        repeat(MAX_ITEMS) {
            if (at + 8 > to) return null
            val head = file.read(at, 8)
            var header = 8L
            var length = head.u32(0)
            if (length == 1L) {
                val wide = file.read(at + 8, 8)
                length = wide.u32(0) shl 32 or wide.u32(4)
                header = 16L
            } else if (length == 0L) length = to - at
            if (length < header || at + length > to) return null
            if (head.text(4, 4) == name) return at + header to at + length
            at += length
        }
        return null
    }

    // Reading past what is there throws, and [read] turns that into "no tempo".
    private fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF
    private fun ByteArray.u32(at: Int): Long = (u8(at).toLong() shl 24) or (u8(at + 1).toLong() shl 16) or (u8(at + 2).toLong() shl 8) or u8(at + 3).toLong()
    private fun ByteArray.u32le(at: Int): Long = (u8(at + 3).toLong() shl 24) or (u8(at + 2).toLong() shl 16) or (u8(at + 1).toLong() shl 8) or u8(at).toLong()
    private fun ByteArray.syncsafe(at: Int): Int =
        ((u8(at) and 0x7F) shl 21) or ((u8(at + 1) and 0x7F) shl 14) or ((u8(at + 2) and 0x7F) shl 7) or (u8(at + 3) and 0x7F)
    private fun ByteArray.text(at: Int, count: Int): String =
        if (at + count > size) "" else String(this, at, count, Charsets.ISO_8859_1)
}
