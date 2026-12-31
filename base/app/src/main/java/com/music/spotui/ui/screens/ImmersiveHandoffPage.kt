/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import app.myspoti.handoff.HandoffPeer
import com.music.spotui.data.preferences.HandoffPref
import com.music.spotui.handoff.HandoffHost
import com.music.spotui.handoff.HandoffNsd
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveButton
import com.music.spotui.ui.immersive.pages.ImmersiveGroupRow
import com.music.spotui.ui.immersive.pages.ImmersivePage
import com.music.spotui.ui.immersive.pages.ImmersiveSwitchRow
import com.music.spotui.ui.immersive.pages.immersiveGroup

/** "Continue from another device" on the shared Immersive page; [HandoffScreen] holds the pairing itself. */
@Composable
internal fun ImmersiveHandoffPage(
    busyPeer: String?,
    status: String?,
    onBack: () -> Unit,
    onChanged: () -> Unit,
    onPick: (HandoffPeer) -> Unit,
) {
    val context = LocalContext.current
    ImmersivePage(title = stringResource(R.string.immersive_continue_title), onBack = onBack) {
        immersiveGroup("devices", headerRes = R.string.handoff_devices, footerRes = R.string.handoff_devices_detail) {
            val devices = HandoffNsd.devices
            if (devices.isEmpty()) row {
                Text(stringResource(R.string.handoff_looking), style = Immersive.Subhead, modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
            devices.forEach { peer ->
                row {
                    ImmersiveGroupRow(
                        peer.deviceName,
                        detail = if (busyPeer == peer.deviceName) stringResource(R.string.handoff_connecting) else null,
                        value = if (busyPeer == null) stringResource(R.string.handoff_take_over) else null,
                        enabled = busyPeer == null, chevron = true, onClick = { onPick(peer) },
                    )
                }
            }
            if (status != null) row {
                Text(status, style = Immersive.Subhead, color = Immersive.Text, modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
        }
        immersiveGroup("allow", footerRes = if (HandoffPref.on) null else R.string.handoff_off_detail) {
            row {
                ImmersiveSwitchRow(stringResource(R.string.handoff_allow), checked = HandoffPref.on,
                    onChecked = { HandoffHost.setEnabled(context, it); onChanged() }, detail = stringResource(R.string.handoff_allow_detail))
            }
            if (HandoffPref.on) row {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        HandoffHost.error == "no-network" ->
                            Text(stringResource(R.string.handoff_no_network), style = Immersive.Subhead, color = Immersive.Destructive)
                        HandoffHost.remoteOwner.isNotBlank() -> {
                            Text(stringResource(R.string.handoff_playing_on, HandoffHost.remoteOwner), style = Immersive.BodyStrong)
                            Text(stringResource(R.string.handoff_playing_on_detail), style = Immersive.Caption)
                            ImmersiveButton(stringResource(R.string.handoff_take_back), filled = true, modifier = Modifier.fillMaxWidth(),
                                onClick = { HandoffHost.takeBack(); onChanged() })
                        }
                        else -> {
                            Text(HandoffPref.deviceName, style = Immersive.Subhead)
                            Text(HandoffHost.code.chunked(3).joinToString(" "),
                                style = Immersive.LargeTitle.copy(fontFamily = FontFamily.Monospace, letterSpacing = 1.sp))
                            Text(stringResource(R.string.handoff_code_detail), style = Immersive.Caption)
                            if (HandoffHost.nowTitle.isNotBlank()) Text(
                                stringResource(R.string.handoff_now, HandoffHost.nowTitle, HandoffHost.nowArtist),
                                style = Immersive.Subhead, color = Immersive.Text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (HandoffPref.on && HandoffHost.error != "no-network" && HandoffHost.remoteOwner.isBlank()) row {
                ImmersiveGroupRow(stringResource(R.string.handoff_new_code), onClick = { HandoffHost.refreshCode() })
            }
        }
    }
}
