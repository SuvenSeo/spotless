/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.nfc

import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.TagTechnology
import kotlinx.coroutines.flow.MutableStateFlow

/** The album or playlist a sticker is being written for. */
data class StickerTarget(val uri: String, val name: String)

/**
 * An album or a playlist on an NFC sticker: its plain open.spotify.com link and nothing else, so the
 * sticker works with any app that opens those links, on any phone.
 */
object NfcSticker {
    enum class Outcome { WRITTEN, READ_ONLY, TOO_SMALL, NOT_SUPPORTED, LOST }

    /** The sheet asked for from an option menu; drawn by the app over whatever is on screen. */
    val request = MutableStateFlow<StickerTarget?>(null)

    private val collection = Regex("spotify:(album|playlist):([A-Za-z0-9]{22})")

    /** The link written for [uri], or null for what has no page of its own (Liked Songs, a phone playlist). */
    fun link(uri: String): String? =
        collection.matchEntire(uri)?.let { "https://open.spotify.com/${it.groupValues[1]}/${it.groupValues[2]}" }

    /** This phone has NFC, on or off. */
    fun available(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC) &&
        NfcAdapter.getDefaultAdapter(context.applicationContext) != null

    /** Writes [link] to [tag], replacing what it held. Slow: only from the reader's own thread. */
    fun write(tag: Tag, link: String): Outcome {
        val message = NdefMessage(arrayOf(NdefRecord.createUri(link)))
        val ndef = Ndef.get(tag)
        if (ndef != null) return attempt(ndef) {
            when {
                !ndef.isWritable -> Outcome.READ_ONLY
                ndef.maxSize < message.toByteArray().size -> Outcome.TOO_SMALL
                else -> { ndef.writeNdefMessage(message); Outcome.WRITTEN }
            }
        }
        val blank = NdefFormatable.get(tag) ?: return Outcome.NOT_SUPPORTED
        return attempt(blank) { blank.format(message); Outcome.WRITTEN }
    }

    /** A failure to close the tag after a good write is no failure: it was only taken away. */
    private fun attempt(tech: TagTechnology, work: () -> Outcome): Outcome {
        val outcome = runCatching { tech.connect(); work() }.getOrDefault(Outcome.LOST)
        runCatching { tech.close() }
        return outcome
    }
}
