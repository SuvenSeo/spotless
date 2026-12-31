/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.immersive.sheets

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.nfc.NfcAdapter
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.myspoti.engine.R
import com.music.spotui.nfc.NfcSticker
import com.music.spotui.nfc.StickerTarget
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import java.util.concurrent.atomic.AtomicBoolean

/** The sticker sheet asked for from an album's or a playlist's menu, over whatever is on screen. */
@Composable
internal fun NfcStickerHost() {
    val target by NfcSticker.request.collectAsStateWithLifecycle()
    target?.let { NfcStickerSheet(it) { NfcSticker.request.value = null } }
}

@Composable
private fun NfcStickerSheet(target: StickerTarget, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.activity() }
    val adapter = remember(context) { NfcAdapter.getDefaultAdapter(context.applicationContext) }
    val link = remember(target) { NfcSticker.link(target.uri) }
    var enabled by remember { mutableStateOf(adapter?.isEnabled == true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { enabled = adapter?.isEnabled == true }
    var outcome by remember { mutableStateOf<NfcSticker.Outcome?>(null) }
    // One sticker per ask: held against the phone, a written one is met again and again.
    val armed = remember { AtomicBoolean(true) }

    if (activity != null && adapter != null && link != null && enabled) DisposableEffect(activity, link) {
        val main = Handler(Looper.getMainLooper())
        val reader = NfcAdapter.ReaderCallback { tag ->
            if (armed.getAndSet(false)) {
                val result = NfcSticker.write(tag, link)
                // A sticker that slipped away can simply be held there again.
                if (result != NfcSticker.Outcome.WRITTEN) armed.set(true)
                main.post { outcome = result }
            }
        }
        val kinds = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        runCatching { adapter.enableReaderMode(activity, reader, kinds, null) }
        onDispose { runCatching { adapter.disableReaderMode(activity) } }
    }

    val written = outcome == NfcSticker.Outcome.WRITTEN
    ImmersiveSheet(onDismiss = onDismiss) {
        ImmersiveSheetTitle(stringResource(if (written) R.string.outside_nfc_done_title else R.string.outside_nfc_title), subtitle = target.name)
        val line = when {
            !enabled -> R.string.outside_nfc_off
            else -> when (outcome) {
                null -> R.string.outside_nfc_hold
                NfcSticker.Outcome.WRITTEN -> R.string.outside_nfc_done
                NfcSticker.Outcome.READ_ONLY -> R.string.outside_nfc_read_only
                NfcSticker.Outcome.TOO_SMALL -> R.string.outside_nfc_too_small
                NfcSticker.Outcome.NOT_SUPPORTED -> R.string.outside_nfc_not_supported
                NfcSticker.Outcome.LOST -> R.string.outside_nfc_lost
            }
        }
        Text(stringResource(line), style = Immersive.Body,
            modifier = Modifier.padding(horizontal = 22.dp).semantics { liveRegion = LiveRegionMode.Polite })
        if (!written && enabled) Text(stringResource(R.string.outside_nfc_replaces), style = Immersive.Subhead,
            modifier = Modifier.padding(horizontal = 22.dp).padding(top = 8.dp))
        Column(Modifier.padding(horizontal = 22.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!enabled) ImmersiveButton(stringResource(R.string.outside_nfc_turn_on), modifier = Modifier.fillMaxWidth(), filled = true, onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            })
            if (written) ImmersiveButton(stringResource(R.string.outside_nfc_another), modifier = Modifier.fillMaxWidth(), onClick = {
                outcome = null
                armed.set(true)
            })
            ImmersiveButton(stringResource(if (written) R.string.done else R.string.outside_nfc_cancel), onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(), filled = written)
        }
    }
}

private fun Context.activity(): Activity? {
    var at: Context? = this
    while (at is ContextWrapper) {
        if (at is Activity) return at
        at = at.baseContext
    }
    return null
}
