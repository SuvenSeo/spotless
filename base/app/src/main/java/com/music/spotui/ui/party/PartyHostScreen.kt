/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.party

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.bumptech.glide.integration.compose.CrossFade
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.music.spotui.data.preferences.PartyPref
import com.music.spotui.di.Graph
import com.music.spotui.party.PartyHost
import com.music.spotui.party.PartyJoin
import com.music.spotui.party.PartyQueueRow
import com.music.spotui.ui.components.wideClickable
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppDestructive
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone

/**
 * The party on this phone: the QR and the six digits guests scan or type, the room's queue with
 * its authors and votes, and the host's controls — lock, skip, clear the votes, let the votes
 * order the queue. The server runs only while this screen is open, so leaving it closes the room.
 */
@Composable
fun PartyHostScreen(navController: NavController) {
    val context = LocalContext.current
    val on = PartyPref.on
    DisposableEffect(on, PartyPref.port) {
        if (on) PartyHost.start(PartyPref.port) else PartyHost.stop()
        onDispose { PartyHost.stop() }
    }

    if (com.music.spotui.ui.navigation.isImmersive()) {
        ImmersivePartyScreen(navController)
        return
    }
    Column(Modifier.fillMaxSize().background(AppBackground).safeTopPadding()) {
        PartyHeader(onBack = { navController.popBackStack() }, onEnd = { PartyPref.set(context, false) }, on = on)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
            if (!on) {
                item("off") { PartyOffCard(onStart = { PartyPref.set(context, true) }) }
                item("join") { Spacer(Modifier.height(22.dp)); JoinByScan() }
                return@LazyColumn
            }
            if (PartyHost.error != null) item("error") { PartyErrorCard() }
            item("code") { PartyCodeCard() }
            item("now") { PartyNowPlaying() }
            item("controls") { HostControls() }
            val rows = PartyHost.rows(99)
            item("queue-title") { PartySectionTitle(stringResource(R.string.party_up_next), trail = rows.size.toString()) }
            if (rows.isEmpty()) {
                item("queue-empty") {
                    Text(stringResource(R.string.party_empty_queue), color = AppMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp))
                }
            }
            itemsIndexed(rows, key = { i, r -> "$i:${r.uri}" }) { _, row -> PartyQueueLine(row) }
            item("guests-title") {
                Spacer(Modifier.height(14.dp))
                PartySectionTitle(stringResource(R.string.party_room_title), trail = PartyHost.guests.size.toString())
            }
            if (PartyHost.guests.isEmpty()) {
                item("guests-empty") {
                    Text(stringResource(R.string.party_room_empty), color = AppMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 10.dp))
                }
            }
            items(PartyHost.guests, key = { it.id }) { guest ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(guest.name, color = AppText, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Chip(stringResource(R.string.party_kick), filled = false, icon = Icons.Default.Close) { PartyHost.kick(guest.id) }
                }
            }
            item("join") {
                Spacer(Modifier.height(22.dp))
                JoinByScan()
            }
        }
    }
}

@Composable
private fun PartyHeader(onBack: () -> Unit, onEnd: () -> Unit, on: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.accessibility_navigate_back),
            tint = AppText,
            modifier = Modifier.wideClickable(horizontal = 8.dp, vertical = 10.dp, onClick = onBack).size(40.dp).padding(8.dp),
        )
        Text(stringResource(R.string.party_title), color = AppText, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp).weight(1f))
        if (on) Chip(stringResource(R.string.party_screen_end), filled = false, icon = Icons.Default.Close, onClick = onEnd)
    }
}

/** The room off: what it is, and the one way to open it. */
@Composable
private fun PartyOffCard(onStart: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(18.dp)).background(tone(0xFF181818)).padding(18.dp)) {
        Text(stringResource(R.string.party_screen_off), color = AppText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.party_screen_hint), color = AppMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(14.dp))
        Chip(stringResource(R.string.party_screen_start), filled = true, icon = Icons.Default.PlayArrow, onClick = onStart)
    }
}

@Composable
private fun PartyErrorCard() {
    Text(stringResource(R.string.party_no_network), color = AppDestructive, fontSize = 13.sp,
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(14.dp)).background(tone(0xFF241417)).padding(14.dp))
}

/** The QR, the code, and how many are in the room: what a guest needs to get in. */
@Composable
private fun PartyCodeCard() {
    val url = PartyHost.joinUrl
    val code = PartyHost.code
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(18.dp)).background(tone(0xFF181818)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PartyQr(url, Modifier.size(136.dp))
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(stringResource(R.string.party_code_label), color = AppMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Text(code.chunked(3).joinToString(" "), color = AppText, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp, fontFamily = FontFamily.Monospace)
            Text(stringResource(R.string.party_room_count, PartyHost.guests.size), color = AppText, fontSize = 14.sp,
                modifier = Modifier.padding(top = 6.dp))
            Text(stringResource(R.string.party_scan_hint), color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            if (url != null) Text(url, color = AppMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** The QR itself: black modules on white, the quiet zone a phone's camera needs to find it. */
@Composable
internal fun PartyQr(url: String?, modifier: Modifier = Modifier) {
    val matrix = remember(url) {
        url?.let {
            runCatching {
                QRCodeWriter().encode(it, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
            }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color.White), contentAlignment = Alignment.Center) {
        if (matrix != null) {
            Canvas(Modifier.fillMaxSize().padding(10.dp)) {
                val cell = size.minDimension / matrix.width
                val side = cell * matrix.width
                val origin = Offset((size.width - side) / 2f, (size.height - side) / 2f)
                for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                    if (matrix[x, y]) drawRect(Color.Black, Offset(origin.x + x * cell, origin.y + y * cell), Size(cell, cell))
                }
            }
        } else {
            Text(stringResource(R.string.party_unavailable), color = Color.Black, fontSize = 11.sp,
                textAlign = TextAlign.Center, modifier = Modifier.padding(12.dp))
        }
    }
}

/** What plays now. It has no vote: the room cannot vote the current song away. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun PartyNowPlaying() {
    val title = Graph.currentSongState.title.value
    val artist = Graph.currentSongState.singer.value
    val cover = Graph.currentSongState.coverUri.value
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(18.dp)).background(tone(0xFF141414)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cover.isNotBlank()) {
            GlideImage(transition = CrossFade, model = cover, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(9.dp)).background(tone(0xFF282828)))
        } else {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(9.dp)).background(tone(0xFF282828)))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(stringResource(R.string.party_now_playing_short), color = AppAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Text(title.ifBlank { stringResource(R.string.party_nothing) }, color = AppText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (artist.isNotBlank()) Text(artist, color = AppMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The host's own controls: the queue's state, and the three things a host does in a hurry. */
@Composable
private fun HostControls() {
    val locked = PartyHost.locked
    val order = PartyHost.autoOrder
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip(stringResource(if (locked) R.string.party_locked else R.string.party_lock), filled = locked, icon = Icons.Default.Lock) {
                PartyHost.lockQueue(!locked)
            }
            Chip(stringResource(if (order) R.string.party_order_on else R.string.party_order_off), filled = order, icon = Icons.Default.ThumbUp) {
                PartyHost.orderByVotes(!order)
            }
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip(stringResource(R.string.party_skip_song), filled = false, icon = Icons.Default.SkipNext) { PartyHost.skipNow() }
            Chip(stringResource(R.string.party_clear_votes), filled = false, icon = Icons.Default.Refresh) { PartyHost.clearVotes() }
            Chip(stringResource(R.string.party_clear_queue), filled = false, icon = Icons.Default.Delete) { PartyHost.clearQueue() }
        }
        Text(stringResource(if (locked) R.string.party_lock_detail else R.string.party_order_detail),
            color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun PartySectionTitle(text: String, trail: String) {
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), color = AppMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
        Text(trail, color = AppMuted, fontSize = 11.sp)
    }
}

/** One song a guest asked for, with who added it and how many votes it has. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun PartyQueueLine(row: PartyQueueRow) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (row.cover.isNotBlank()) {
            GlideImage(transition = CrossFade, model = row.cover, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(tone(0xFF282828)))
        } else {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(tone(0xFF282828)))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(row.title, color = AppText, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val author = row.guestName ?: row.artist
            Text(
                if (row.guestName != null) stringResource(R.string.party_added_by, author) else author,
                color = if (row.guestName != null) AppAccent else AppMuted,
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (row.votes > 0) {
            Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ThumbUp, contentDescription = null, tint = AppAccent, modifier = Modifier.size(13.dp))
                Text(pluralStringResource(R.plurals.party_votes_n, row.votes, row.votes), color = AppAccent, fontSize = 12.sp,
                    modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

/** The guest's side on the same phone: scan a host's QR and the party page opens in the browser. */
@Composable
private fun JoinByScan() {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth()) {
        Chip(stringResource(R.string.party_scan_join), filled = false) { scanToJoinParty(context) }
    }
}

/** Opens the camera's code scanner, then the party page it read. */
internal fun scanToJoinParty(context: android.content.Context) {
    runCatching {
        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context).startScan()
    }.onSuccess { task ->
        task.addOnSuccessListener { code ->
            val page = PartyJoin.page(code.rawValue)
            if (page == null) {
                com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.party_scan_failed))
            } else {
                val open = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(page))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(open) }
            }
        }.addOnFailureListener {
            com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.party_scan_unavailable), long = true)
        }
    }.onFailure {
        com.music.spotui.ui.feedback.Feedback.show(context, context.getString(R.string.party_scan_unavailable), long = true)
    }
}

/** The app's pill: a control or a state, filled when it is on. */
@Composable
private fun Chip(label: String, filled: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (filled) AppAccent else tone(0xFF2A2A2A))
            .wideClickable(horizontal = 4.dp, vertical = 4.dp, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (filled) Color.Black else AppText, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = if (filled) Color.Black else AppText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
