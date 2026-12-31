/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.party

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.preferences.PartyPref
import com.music.spotui.di.Graph
import com.music.spotui.party.PartyHost
import com.music.spotui.party.PartyQueueRow
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.pages.ImmersiveGroupRow
import com.music.spotui.ui.immersive.pages.ImmersivePage
import com.music.spotui.ui.immersive.pages.ImmersiveSwitchRow
import com.music.spotui.ui.immersive.pages.immersiveBlock
import com.music.spotui.ui.immersive.pages.immersiveGroup
import com.music.spotui.ui.immersive.sheets.ImmersiveAlertDialog

/** What a confirmation on this page is about. */
private enum class PartyAsk { LEAVE, END, CLEAR_QUEUE }

/**
 * The party on the shared Immersive page: the way in, what plays, the host's controls, the queue and
 * the guests. [PartyHostScreen] starts and stops the room; this only draws it, and asks before a room
 * with people in it is closed.
 */
@Composable
internal fun ImmersivePartyScreen(navController: NavController) {
    val context = LocalContext.current
    val on = PartyPref.on
    val guests = PartyHost.guests
    var ask by remember { mutableStateOf<PartyAsk?>(null) }
    val occupied = on && guests.isNotEmpty()
    val leave: () -> Unit = { if (occupied) ask = PartyAsk.LEAVE else navController.popBackStack() }
    // Leaving closes the room, so it is asked while anyone is in it.
    BackHandler(enabled = occupied && ask == null) { ask = PartyAsk.LEAVE }

    ImmersivePage(title = stringResource(R.string.party_title), onBack = leave) {
        if (!on) {
            immersiveBlock("off") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.party_screen_hint), style = Immersive.Subhead)
                    ImmersiveButton(stringResource(R.string.party_screen_start), onClick = { PartyPref.set(context, true) },
                        modifier = Modifier.fillMaxWidth(), filled = true)
                }
            }
            joinGroup(context)
            return@ImmersivePage
        }
        if (PartyHost.error != null) immersiveBlock("error") {
            Text(stringResource(R.string.party_no_network), style = Immersive.Subhead, color = Immersive.Destructive)
        }
        immersiveGroup("code") { row { PartyWayIn() } }
        immersiveGroup("now", headerRes = R.string.party_now_header) {
            row {
                val state = Graph.currentSongState
                PartySongRow(
                    state.coverUri.value, state.title.value.ifBlank { stringResource(R.string.party_nothing) }, state.singer.value,
                )
            }
            row { ImmersiveGroupRow(stringResource(R.string.party_skip_song), onClick = { PartyHost.skipNow() }) }
        }
        immersiveGroup("controls", headerRes = R.string.party_controls) {
            row {
                ImmersiveSwitchRow(stringResource(R.string.party_lock), checked = PartyHost.locked,
                    onChecked = { PartyHost.lockQueue(it) }, detail = stringResource(R.string.party_lock_detail))
            }
            row {
                ImmersiveSwitchRow(stringResource(R.string.party_order_on), checked = PartyHost.autoOrder,
                    onChecked = { PartyHost.orderByVotes(it) }, detail = stringResource(R.string.party_order_detail))
            }
            row { ImmersiveGroupRow(stringResource(R.string.party_clear_votes), onClick = { PartyHost.clearVotes() }) }
        }
        val rows = PartyHost.rows(99)
        immersiveGroup("queue", headerRes = R.string.party_queue_header) {
            if (rows.isEmpty()) row { Quiet(stringResource(R.string.party_empty_queue)) }
            rows.forEach { song -> row { PartyQueueSong(song) } }
            if (rows.isNotEmpty()) row {
                ImmersiveGroupRow(stringResource(R.string.party_clear_queue), destructive = true, onClick = { ask = PartyAsk.CLEAR_QUEUE })
            }
        }
        immersiveGroup("guests", headerRes = R.string.party_room_title) {
            if (guests.isEmpty()) row { Quiet(stringResource(R.string.party_room_empty)) }
            guests.forEach { guest ->
                row {
                    ImmersiveGroupRow(guest.name, trailing = {
                        TextButton(onClick = { PartyHost.kick(guest.id) }) {
                            Text(stringResource(R.string.party_kick), style = Immersive.BodyStrong, color = Immersive.AccentInk)
                        }
                    })
                }
            }
        }
        immersiveGroup("end") {
            row {
                ImmersiveGroupRow(stringResource(R.string.party_screen_end), destructive = true,
                    onClick = { if (occupied) ask = PartyAsk.END else PartyPref.set(context, false) })
            }
        }
        joinGroup(context)
    }

    ask?.let { about ->
        val queue = about == PartyAsk.CLEAR_QUEUE
        ImmersiveAlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(stringResource(if (queue) R.string.party_clear_queue_ask else R.string.party_end_ask), style = Immersive.Headline) },
            text = {
                Text(
                    if (queue) stringResource(R.string.party_clear_queue_ask_detail)
                    else pluralStringResource(R.plurals.party_end_ask_detail, guests.size, guests.size),
                    style = Immersive.Subhead,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ask = null
                    when (about) {
                        PartyAsk.CLEAR_QUEUE -> PartyHost.clearQueue()
                        PartyAsk.END -> PartyPref.set(context, false)
                        PartyAsk.LEAVE -> navController.popBackStack()
                    }
                }) {
                    Text(stringResource(if (queue) R.string.party_clear_queue else R.string.party_screen_end), color = Immersive.Destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { ask = null }) {
                    Text(stringResource(if (queue) R.string.party_keep_queue else R.string.party_keep_going), color = Immersive.AccentInk)
                }
            },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.joinGroup(context: android.content.Context) = immersiveGroup("join") {
    row { ImmersiveGroupRow(stringResource(R.string.party_scan_join), onClick = { scanToJoinParty(context) }) }
}

@Composable
private fun Quiet(text: String) {
    Text(text, style = Immersive.Subhead, modifier = Modifier.fillMaxWidth().padding(16.dp))
}

/** The QR and the six digits: what a guest needs to get in. The code stays black on white, to scan in the dark. */
@Composable
private fun PartyWayIn() {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        PartyQr(PartyHost.joinUrl, Modifier.size(136.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.party_code_header), style = Immersive.Subhead)
            Text(PartyHost.code.chunked(3).joinToString(" "),
                style = Immersive.Title.copy(fontFamily = FontFamily.Monospace, letterSpacing = 1.sp))
            Text(pluralStringResource(R.plurals.party_people_here, PartyHost.guests.size, PartyHost.guests.size), style = Immersive.Body)
            Text(stringResource(R.string.party_scan_hint), style = Immersive.Caption)
            PartyHost.joinUrl?.let { Text(it, style = Immersive.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun PartySongRow(cover: String, title: String, line: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ImmersiveCover(cover, Modifier.size(44.dp), Immersive.CoverSmall)
        Column(Modifier.weight(1f)) {
            Text(title, style = Immersive.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line.isNotBlank()) Text(line, style = Immersive.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) Text(trailing, style = Immersive.Caption, color = Immersive.AccentInk)
    }
}

/** One song a guest asked for, with who added it and how many votes it has. */
@Composable
private fun PartyQueueSong(song: PartyQueueRow) = PartySongRow(
    song.cover, song.title,
    if (song.guestName != null) stringResource(R.string.party_added_by, song.guestName) else song.artist,
    trailing = if (song.votes > 0) pluralStringResource(R.plurals.party_votes_n, song.votes, song.votes) else null,
)
