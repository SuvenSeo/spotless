/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.run

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TempoTagTest {
    private class Memory(private val bytes: ByteArray) : TagBytes {
        override val size: Long get() = bytes.size.toLong()
        override fun read(at: Long, count: Int): ByteArray {
            val from = at.coerceIn(0, size).toInt()
            return bytes.copyOfRange(from, (from + count).coerceAtMost(bytes.size))
        }
    }

    private fun bytes(vararg parts: Any): ByteArray = ByteArrayOutputStream().apply {
        parts.forEach { if (it is String) write(it.toByteArray(Charsets.ISO_8859_1)) else if (it is ByteArray) write(it) else write(it as Int) }
    }.toByteArray()
    private fun be(n: Int) = byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
    private fun le(n: Int) = be(n).reversedArray()
    private fun safe(n: Int) = byteArrayOf((n shr 21 and 127).toByte(), (n shr 14 and 127).toByte(), (n shr 7 and 127).toByte(), (n and 127).toByte())
    private fun atom(name: String, body: ByteArray) = bytes(be(body.size + 8), name, body)
    private fun tempo(file: ByteArray) = TempoTag.read(Memory(file))

    private fun id3(version: Int, vararg frames: ByteArray): ByteArray {
        val body = bytes(*frames, ByteArray(20))
        return bytes("ID3", version, 0, 0, safe(body.size), body)
    }

    @Test fun mp3TagsOfEveryAge() {
        val picture = ByteArray(300) { 7 }
        assertEquals(172.0, tempo(id3(3, bytes("APIC", be(300), 0, 0, picture), bytes("TBPM", be(4), 0, 0, 0, "172")))!!, 0.0)
        assertEquals(172.5, tempo(id3(4, bytes("APIC", safe(300), 0, 0, picture), bytes("TBPM", safe(6), 0, 0, 3, "172.5")))!!, 0.0)
        assertEquals(98.0, tempo(id3(2, bytes("TBP", 0, 0, 3, 0, "98")))!!, 0.0)
        val wide = "128".toByteArray(Charsets.UTF_16)
        assertEquals(128.0, tempo(id3(3, bytes("TBPM", be(wide.size + 1), 0, 0, 1, wide)))!!, 0.0)
    }

    @Test fun flacComment() {
        val comments = bytes(le(3), "ref", le(2), le(9), "TITLE=Run", le(7), "bpm=160")
        val file = bytes("fLaC", 0, 0, 0, 34, ByteArray(34), 0x84, 0, 0, comments.size, comments)
        assertEquals(160.0, tempo(file)!!, 0.0)
        assertEquals(160.0, tempo(bytes(id3(3, bytes("TIT2", be(2), 0, 0, 0, "x")), file))!!, 0.0)
    }

    @Test fun mp4Tempo() {
        val data = atom("data", bytes(be(21), be(0), 0, 174))
        val moov = atom("moov", bytes(atom("mvhd", ByteArray(100)), atom("udta", atom("meta", bytes(be(0), atom("hdlr", ByteArray(25)),
            atom("ilst", bytes(atom("trkn", ByteArray(24)), atom("tmpo", data))))))))
        assertEquals(174.0, tempo(bytes(atom("ftyp", ByteArray(12)), atom("mdat", ByteArray(500)), moov))!!, 0.0)
    }

    @Test fun noTagIsNoTempo() {
        assertNull(tempo(ByteArray(0)))
        assertNull(tempo(ByteArray(4_000)))
        assertNull(tempo(id3(3, bytes("TIT2", be(2), 0, 0, 0, "x"))))
        assertNull(tempo(id3(3, bytes("TBPM", be(2), 0, 0, 0, "0"))))
        assertNull(tempo(bytes(atom("ftyp", ByteArray(12)), atom("moov", ByteArray(0)))))
    }

    @Test fun aBrokenFileDoesNoHarm() {
        assertNull(tempo(bytes("ID3", 3, 0, 0, safe(100_000_000), "APIC", be(-1), 0, 0)))
        assertNull(tempo(bytes("fLaC", 4, 0, 0, 12, le(-1), le(-1), le(-1))))
        assertNull(tempo(bytes(be(12), "ftyp", be(0), be(1), "moov", be(-1), be(-1))))
        assertNull(tempo(bytes("fLaC", 0, 0, 0, 0)))
    }

    @Test fun whatAPersonTypes() {
        assertEquals(127.9, TempoTag.parse(" 127,9 ")!!, 0.0)
        listOf("", "fast", "0", "39", "241", "NaN", "Infinity", "-120").forEach { assertNull(it, TempoTag.parse(it)) }
    }
}
