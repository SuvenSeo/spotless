/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import com.music.spotui.ui.components.safeTopPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import app.myspoti.handoff.HandoffPeer
import com.music.spotui.data.preferences.HandoffPref
import com.music.spotui.handoff.HandoffClient
import com.music.spotui.handoff.HandoffHost
import com.music.spotui.handoff.HandoffNsd
import com.music.spotui.handoff.HandoffRuntime
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppBackground
import com.music.spotui.ui.theme.AppDestructive
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Continue on my laptop": this phone can publish where playback is (with a six-digit code the
 * other device types) and can take over a device found on the same network. Nothing here
 * reaches the account beyond the handoff: pause/play/seek/queue of the song being moved.
 */
@Composable
fun HandoffScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<HandoffPeer?>(null) }
    var entered by remember { mutableStateOf("") }
    var busyPeer by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    // The listener stays on while the feature is on; discovery is only for this screen.
    LaunchedEffect(Unit) { HandoffHost.sync(context) }
    LaunchedEffect(HandoffPref.on) {
        while (true) {
            kotlinx.coroutines.delay(3_000L)
            HandoffHost.tick()
        }
    }
    DisposableEffect(Unit) {
        HandoffNsd.startDiscovering(context, HandoffPref.deviceId)
        onDispose { HandoffNsd.stopDiscovering() }
    }

    val immersive = com.music.spotui.ui.navigation.isImmersive()
    if (immersive) ImmersiveHandoffPage(
        busyPeer = busyPeer, status = status, onBack = { navController.popBackStack() },
        onChanged = { status = null }, onPick = { entered = ""; pending = it },
    ) else Column(Modifier.fillMaxSize().background(AppBackground).safeTopPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.accessibility_navigate_back), tint = AppText)
            }
            Text(
                stringResource(R.string.handoff_title), color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.handoff_allow), color = AppText, fontSize = 16.sp)
                    Text(stringResource(R.string.handoff_allow_detail), color = AppMuted, fontSize = 12.sp)
                }
                Switch(
                    checked = HandoffPref.on,
                    onCheckedChange = { HandoffHost.setEnabled(context, it); status = null },
                    colors = SwitchDefaults.colors(checkedThumbColor = AppBackground, checkedTrackColor = AppAccent),
                )
            }

            if (HandoffPref.on) {
                when {
                    HandoffHost.error == "no-network" -> Text(stringResource(R.string.handoff_no_network), color = AppDestructive, fontSize = 13.sp)
                    HandoffHost.remoteOwner.isNotBlank() -> RemoteCard(
                        owner = HandoffHost.remoteOwner,
                        onTakeBack = { HandoffHost.takeBack(); status = null },
                    )
                    else -> PublisherCard()
                }
            } else {
                Text(stringResource(R.string.handoff_off_detail), color = AppMuted, fontSize = 13.sp)
            }

            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.handoff_devices), color = AppText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.handoff_devices_detail), color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))

            val devices = HandoffNsd.devices
            if (devices.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.width(16.dp).height(16.dp), color = AppAccent, strokeWidth = 2.dp)
                    Text(stringResource(R.string.handoff_looking), color = AppMuted, fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
                }
            } else {
                devices.forEach { peer ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(peer.deviceName, color = AppText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (busyPeer == peer.deviceName) {
                                Text(stringResource(R.string.handoff_connecting), color = AppMuted, fontSize = 12.sp)
                            }
                        }
                        Button(
                            onClick = { entered = ""; pending = peer },
                            enabled = busyPeer == null,
                            colors = ButtonDefaults.buttonColors(containerColor = AppAccent, contentColor = tone(0xFF101010)),
                        ) { Text(stringResource(R.string.handoff_take_over), fontSize = 13.sp) }
                    }
                    HorizontalDivider(color = tone(0xFF222222))
                }
            }
            status?.let { Text(it, color = AppMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp)) }
            Spacer(Modifier.height(32.dp).navigationBarsPadding())
        }
    }

    val ink = if (immersive) com.music.spotui.ui.immersive.Immersive.Text else AppText
    val quiet = if (immersive) com.music.spotui.ui.immersive.Immersive.TextSecondary else AppMuted
    val accent = if (immersive) com.music.spotui.ui.immersive.Immersive.AccentInk else AppAccent
    pending?.let { peer ->
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = if (immersive) com.music.spotui.ui.immersive.Immersive.Raised else tone(0xFF1C1C1C),
            title = { Text(stringResource(R.string.handoff_enter_code), color = ink) },
            text = {
                Column {
                    Text(stringResource(R.string.handoff_enter_code_detail, peer.deviceName), color = quiet, fontSize = 13.sp)
                    OutlinedTextField(
                        value = entered,
                        onValueChange = { text -> entered = text.filter { it in '0'..'9' }.take(6) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = ink, unfocusedTextColor = ink,
                            focusedBorderColor = accent, unfocusedBorderColor = quiet.takeIf { immersive } ?: tone(0xFF444444),
                            cursorColor = accent,
                        ),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = entered.length == 6 && busyPeer == null,
                    onClick = {
                        pending = null
                        busyPeer = peer.deviceName
                        status = null
                        scope.launch {
                            val paired = withContext(Dispatchers.IO) {
                                HandoffClient.pair(peer, entered, HandoffPref.deviceId, HandoffPref.deviceName)
                            }
                            if (paired?.ok != true) {
                                status = context.getString(
                                    if (paired?.error == "wrong_code") R.string.handoff_wrong_code else R.string.handoff_failed,
                                )
                                busyPeer = null
                                return@launch
                            }
                            val taken = withContext(Dispatchers.IO) { HandoffClient.takeOver(peer, paired.token) }
                            val resume = taken?.resume
                            if (taken?.ok == true && resume != null) {
                                val played = HandoffRuntime.applyTakeOver(resume)
                                status = context.getString(if (played) R.string.handoff_took_over else R.string.handoff_nothing_playing)
                            } else {
                                status = context.getString(R.string.handoff_failed)
                            }
                            busyPeer = null
                        }
                    },
                ) { Text(stringResource(R.string.handoff_connect), color = accent) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(stringResource(R.string.handoff_cancel), color = quiet) }
            },
        )
    }
}

@Composable
private fun PublisherCard() {
    Column(Modifier.fillMaxWidth().background(tone(0xFF1B1B1B), RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text(HandoffPref.deviceName, color = AppMuted, fontSize = 12.sp)
        Text(
            HandoffHost.code.chunked(3).joinToString(" "),
            color = AppText,
            fontFamily = FontFamily.Monospace,
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        Text(stringResource(R.string.handoff_code_detail), color = AppMuted, fontSize = 12.sp)
        if (HandoffHost.nowTitle.isNotBlank()) {
            Text(
                stringResource(R.string.handoff_now, HandoffHost.nowTitle, HandoffHost.nowArtist),
                color = AppText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        TextButton(onClick = { HandoffHost.refreshCode() }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text(stringResource(R.string.handoff_new_code), color = AppAccent, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RemoteCard(owner: String, onTakeBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(tone(0xFF1B1B1B), RoundedCornerShape(16.dp)).padding(16.dp)) {
        Text(stringResource(R.string.handoff_playing_on, owner), color = AppText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.handoff_playing_on_detail), color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        Button(
            onClick = onTakeBack,
            colors = ButtonDefaults.buttonColors(containerColor = AppAccent, contentColor = tone(0xFF101010)),
            modifier = Modifier.padding(top = 12.dp),
        ) { Text(stringResource(R.string.handoff_take_back), fontSize = 13.sp) }
    }
}
