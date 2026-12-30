package com.music.spotui.ui.immersive.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.ui.components.AudioRoute
import com.music.spotui.ui.components.rememberAudioRoute
import com.music.spotui.ui.screens.Setup

/**
 * For a setup done through the Ready step, the permissions the old setup asked up front, each
 * asked once when it is first needed: notifications when the first download starts (its progress
 * and its end), Bluetooth when headphones first connect (their name in the player). Phone files
 * are asked where they are opened, and the battery exemption stays in Settings.
 */
@Composable
fun FirstUsePermissions() {
    val ctx = LocalContext.current
    if (!remember { Setup.asksOnFirstUse(ctx) }) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askOnce(permission: String) {
        if (ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return
        if (Setup.askedOnFirstUse(ctx, permission)) return
        Setup.setAskedOnFirstUse(ctx, permission)
        runCatching { launcher.launch(permission) }
    }
    if (Build.VERSION.SDK_INT >= 33) {
        val downloading by remember {
            derivedStateOf { OfflineStore.status.values.any { it is OfflineStatus.Queued || it is OfflineStatus.Downloading } }
        }
        LaunchedEffect(downloading) { if (downloading) askOnce(Manifest.permission.POST_NOTIFICATIONS) }
    }
    if (Build.VERSION.SDK_INT >= 31 && !Setup.askedOnFirstUse(ctx, Manifest.permission.BLUETOOTH_CONNECT)) {
        val route = rememberAudioRoute().kind
        LaunchedEffect(route) { if (route == AudioRoute.Kind.BLUETOOTH) askOnce(Manifest.permission.BLUETOOTH_CONNECT) }
    }
}
